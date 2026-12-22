#if os(macOS)
import AppKit
import MediaPlayer

@MainActor
final class MacNowPlaying {
    private struct ArtworkSource: Equatable {
        let book: URL
        let file: URL
        let overrideURL: URL?
        let title: String
    }

    private var source: ArtworkSource?
    private var artwork: MPMediaItemArtwork?
    private var loading: Task<Void, Never>?
    private var targets = [(MPRemoteCommand, Any)]()
    private var chapterEnd = Double.infinity

    func clear() {
        guard source != nil else { return }
        loading?.cancel()
        loading = nil
        source = nil
        artwork = nil
        chapterEnd = .infinity
        for (command, token) in targets { command.removeTarget(token) }
        targets.removeAll()
        let center = MPNowPlayingInfoCenter.default()
        center.playbackState = .stopped
        center.nowPlayingInfo = nil
    }

    func updateChapter(_ player: BookPlayer) {
        // macOS advances elapsed time itself between changes in position, rate or chapter.
        if player.seconds >= chapterEnd { publish(player) }
    }

    func publish(_ player: BookPlayer) {
        guard let book = player.book, book.files.indices.contains(player.track) else { return }
        let info = player.info[book]
        let index = info.index(track: player.track, seconds: player.seconds)
        let chapter = index.map { info.chapters[$0] }
        let number = index ?? player.track
        let count = index == nil ? book.files.count : info.chapters.count
        let start = chapter?.start ?? 0
        let length = max(0, (chapter?.end ?? player.duration) - start)
        let duration = length > 0 ? length : max(0, player.duration - start)
        let elapsed = min(duration, max(0, player.seconds - start))
        if let index, index + 1 < count, info.chapters[index + 1].track == player.track {
            chapterEnd = info.chapters[index + 1].start
        } else {
            chapterEnd = .infinity
        }

        let title = info.fields.title
        let key = ArtworkSource(book: book.url, file: book.files[player.track],
                                overrideURL: player.info.coverURL(for: book), title: title)
        if key != source {
            source = key
            artwork = nil
            loading?.cancel()
            let track = player.track
            loading = Task { [weak self, weak player] in
                let image = await BookArtwork.load(book, overrideURL: key.overrideURL, large: true, track: track)
                guard !Task.isCancelled, let self, let player, self.source == key,
                      let cover = image ?? BookArtwork.fallback(book, title: title) else { return }
                let size = CGSize(width: cover.width, height: cover.height)
                self.artwork = MPMediaItemArtwork(boundsSize: size) { @Sendable requested in
                    NSImage(cgImage: cover, size: requested == .zero ? size : requested)
                }
                self.publish(player)
            }
        }
        if targets.isEmpty { registerCommands(for: player) }
        let commands = MPRemoteCommandCenter.shared()
        commands.nextTrackCommand.isEnabled = index != nil && number + 1 < count
        commands.previousTrackCommand.isEnabled = index != nil && number > 0
        let skip = NSNumber(value: player.seekInterval)
        commands.skipForwardCommand.preferredIntervals = [skip]
        commands.skipBackwardCommand.preferredIntervals = [skip]

        var data: [String: Any] = [
            MPMediaItemPropertyTitle: chapter?.title ?? book.trackName(player.track),
            MPMediaItemPropertyAlbumTitle: title,
            MPMediaItemPropertyGenre: "Audiobook",
            MPMediaItemPropertyAlbumTrackNumber: number + 1,
            MPMediaItemPropertyAlbumTrackCount: count,
            MPMediaItemPropertyPlaybackDuration: duration,
            MPNowPlayingInfoPropertyMediaType: MPNowPlayingInfoMediaType.audio.rawValue,
            MPNowPlayingInfoPropertyIsLiveStream: false,
            MPNowPlayingInfoPropertyChapterNumber: number,
            MPNowPlayingInfoPropertyChapterCount: count,
            MPNowPlayingInfoPropertyPlaybackQueueIndex: number,
            MPNowPlayingInfoPropertyPlaybackQueueCount: count,
            MPNowPlayingInfoPropertyElapsedPlaybackTime: elapsed,
            MPNowPlayingInfoPropertyPlaybackRate: player.playing ? player.speed : 0.0,
            MPNowPlayingInfoPropertyDefaultPlaybackRate: player.speed,
            MPNowPlayingInfoPropertyExternalContentIdentifier: "\(book.storageID)-\(player.track)-\(start)"
        ]
        if !info.fields.author.isEmpty { data[MPMediaItemPropertyArtist] = info.fields.author }
        data[MPMediaItemPropertyArtwork] = artwork
        let center = MPNowPlayingInfoCenter.default()
        center.nowPlayingInfo = data
        center.playbackState = player.playing ? .playing : .paused
    }

    private func registerCommands(for player: BookPlayer) {
        let commands = MPRemoteCommandCenter.shared()
        func bind(_ command: MPRemoteCommand, _ action: @escaping @MainActor @Sendable (BookPlayer, Double?) -> Void) {
            let token = command.addTarget { @Sendable [weak player] event in
                let value = (event as? MPChangePlaybackPositionCommandEvent)?.positionTime
                    ?? (event as? MPSkipIntervalCommandEvent)?.interval
                Task { @MainActor in
                    guard let player, player.book != nil else { return }
                    action(player, value)
                }
                return .success
            }
            targets.append((command, token))
        }
        bind(commands.playCommand) { player, _ in
            if !player.playing, let book = player.book { player.toggle(book) }
        }
        bind(commands.pauseCommand) { player, _ in player.pause() }
        bind(commands.togglePlayPauseCommand) { player, _ in
            if let book = player.book { player.toggle(book) }
        }
        bind(commands.stopCommand) { player, _ in player.close() }
        bind(commands.nextTrackCommand) { player, _ in player.jump(1) }
        bind(commands.previousTrackCommand) { player, _ in player.jump(-1) }
        bind(commands.skipBackwardCommand) { player, seconds in player.skip(-(seconds ?? player.seekInterval)) }
        bind(commands.skipForwardCommand) { player, seconds in player.skip(seconds ?? player.seekInterval) }
        bind(commands.changePlaybackPositionCommand) { player, position in
            guard let position, position.isFinite, let chapter = player.currentChapter else { return }
            player.seek(chapter.start + min(chapter.length, max(0, position)))
        }
    }
}
#endif
