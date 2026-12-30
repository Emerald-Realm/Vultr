import AVFoundation
import Observation

struct Bookmark: Codable {
    var track = 0
    var seconds = 0.0
    var duration = 0.0
    var completed = false
    var updated = Date.distantPast
    /// The part of an e-book that was read, from 0 to 1.
    var progress: Double?
}

@MainActor @Observable
final class BookPlayer: NSObject, AVAudioPlayerDelegate {
    private(set) var book: LibraryBook?
    private(set) var track = 0
    private(set) var seconds = 0.0
    private(set) var duration = 0.0
    private(set) var playing = false
    private(set) var listenedMs: Int64 = 0
    private(set) var marks: [String: Bookmark] = [:]
    var errorMessage: String?
    #if os(macOS)
    @ObservationIgnored private var audio: MacAudio?
    @ObservationIgnored private let nowPlaying = MacNowPlaying()
    var seekInterval: Double { Double(defaults.object(forKey: PreferenceKey.seekSeconds) as? Int ?? 30) }
    let info: BookInfoStore
    let log: ListeningLog
    private(set) var speed = 1.0
    private(set) var boost = 0.0
    private(set) var skipSilence = false
    private enum Countdown {
        case paused(TimeInterval)
        case running(until: SuspendingClock.Instant)
    }
    private var countdown: Countdown?
    var sleepRemaining: TimeInterval? {
        switch countdown {
        case .paused(let seconds): seconds
        case .running(let end): max(0, SuspendingClock.now.duration(to: end) / .seconds(1))
        case nil: nil
        }
    }
    private(set) var sleepChapter: AudioChapter?
    @ObservationIgnored private var sleepTask: Task<Void, Never>?
    @ObservationIgnored private var scan: Task<Void, Never>?
    @ObservationIgnored private var scanWindow: Range<Double>?
    @ObservationIgnored private var silence = [Range<Double>]()
    #else
    @ObservationIgnored private var audio: AVAudioPlayer?
    #endif
    @ObservationIgnored private var timer: Timer?
    @ObservationIgnored private var scopedRoot: URL?
    private let defaults: UserDefaults

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        #if os(macOS)
        info = BookInfoStore(defaults)
        log = ListeningLog(defaults: defaults)
        #endif
        super.init()
        #if os(macOS)
        info.didChange = { [weak self] item in
            guard let self, self.book?.url == item.url else { return }
            self.nowPlaying.publish(self)
        }
        #endif
        listenedMs = Int64(defaults.integer(forKey: "raven.listenedMs"))
        if let data = defaults.data(forKey: "raven.positions") {
            marks = (try? JSONDecoder().decode([String: Bookmark].self, from: data)) ?? [:]
        }
    }

    func toggle(_ item: LibraryBook) {
        if item == book, playing {
            pause()
            return
        }
        if item == book, let audio, audio.play() {
            beginTimer()
            record("Resume")
            return
        }
        let mark = marks[item.url.path] ?? Bookmark()
        let rewind = defaults.object(forKey: PreferenceKey.autoRewindSeconds) as? Int ?? 2
        let index = mark.completed || !item.files.indices.contains(mark.track) ? 0 : mark.track
        play(item, track: index, at: mark.completed ? 0 : max(0, mark.seconds - Double(rewind)))
    }

    func play(_ item: LibraryBook, track: Int, at time: Double) {
        guard item.files.indices.contains(track) else { return }
        select(item)
        start(track, at: time)
    }

    private func select(_ item: LibraryBook) {
        if item != book {
            close()
            book = item
            #if os(macOS)
            defaults.set(item.storageID, forKey: "raven.currentAudio")
            log.select(item)
            speed = min(3, max(0.5, defaults.object(forKey: setting("speed")) as? Double ?? 1))
            boost = min(12, max(0, defaults.double(forKey: setting("boost"))))
            skipSilence = defaults.bool(forKey: setting("skipSilence"))
            Task { [weak self] in await self?.info.load(item) }
            #endif
            if item.root.startAccessingSecurityScopedResource() { scopedRoot = item.root }
        }
    }

    func start(_ index: Int, at position: Double = 0, autoplay: Bool = true) {
        guard let book, book.files.indices.contains(index) else { return }
        update()
        stopTimer()
        audio?.stop()
        audio = nil
        do {
            #if os(macOS)
            resetScan()
            let player = try MacAudio(contentsOf: book.files[index])
            player.speed = speed
            player.boost = boost
            player.finished = { [weak self] in self?.finishedTrack() }
            #else
            let player = try AVAudioPlayer(contentsOf: book.files[index])
            player.delegate = self
            #endif
            player.currentTime = min(position, player.duration)
            guard !autoplay || player.play() else { throw CocoaError(.fileReadUnknown) }
            audio = player
            track = index
            seconds = player.currentTime
            duration = player.duration
            if autoplay { beginTimer() }
            #if os(macOS)
            if !autoplay { nowPlaying.publish(self) }
            #endif
            save()
            record(autoplay ? "Play" : "Seek")
        } catch {
            errorMessage = "Couldn’t play this audio file. Check the format and folder access."
            close()
        }
    }

    private func beginTimer() {
        playing = true
        #if os(macOS)
        resumeSleep()
        nowPlaying.publish(self)
        #endif
        timer?.invalidate()
        timer = Timer.scheduledTimer(withTimeInterval: 0.15, repeats: true) { [weak self] _ in
            Task { @MainActor in self?.tick() }
        }
    }

    private func record(_ label: String) {
        #if os(macOS)
        if let point = point(label) { log.record(point) }
        #endif
    }

    func pause() {
        guard playing else { return }
        audio?.pause()
        update()
        stopTimer()
        save()
        record("Pause")
        #if os(macOS)
        nowPlaying.publish(self)
        #endif
    }

    func seek(_ value: Double) {
        update()
        record("Before seek")
        seconds = min(max(0, value), duration)
        audio?.currentTime = seconds
        save()
        #if os(macOS)
        nowPlaying.publish(self)
        #endif
    }

    func markReading(_ item: LibraryBook) {
        guard !item.isAudio, marks[item.url.path]?.completed != true else { return }
        marks[item.url.path] = Bookmark(updated: Date(), progress: marks[item.url.path]?.progress)
        persist()
    }

    func setProgress(_ item: LibraryBook, _ progress: Double) {
        guard !item.isAudio, var mark = marks[item.url.path], !mark.completed, mark.progress != progress else { return }
        mark.progress = progress
        marks[item.url.path] = mark
        persist()
    }

    func setCompleted(_ item: LibraryBook, _ completed: Bool) {
        if item == book { close() }
        marks[item.url.path] = completed ? Bookmark(completed: true, updated: Date()) : nil
        persist()
    }

    func close() {
        #if os(macOS)
        nowPlaying.clear()
        if book != nil { defaults.removeObject(forKey: "raven.currentAudio") }
        cancelSleep()
        resetScan()
        #endif
        if audio != nil {
            update()
            save()
        }
        stopTimer()
        audio?.stop()
        audio = nil
        book = nil
        seconds = 0
        duration = 0
        track = 0
        scopedRoot?.stopAccessingSecurityScopedResource()
        scopedRoot = nil
    }

    private func stopTimer() {
        timer?.invalidate()
        timer = nil
        playing = false
        #if os(macOS)
        if case .running = countdown, let remaining = sleepRemaining {
            sleepTask?.cancel()
            sleepTask = nil
            countdown = .paused(remaining)
        }
        #endif
    }

    private func update() {
        guard let audio else { return }
        let position = audio.currentTime
        guard position >= seconds else { return }
        listenedMs += Int64(min(2, max(0, position - seconds)) * 1000)
        seconds = position
    }

    private func tick() {
        guard playing else { return }
        let previous = Int(seconds / 5)
        update()
        #if os(macOS)
        if let target = sleepChapter, track != target.track || (target.end < duration - 0.05 && seconds >= target.end) {
            cancelSleep()
            pause()
            return
        }
        if skipSilence { skipQuietAudio() }
        nowPlaying.updateChapter(self)
        #endif
        if Int(seconds / 5) != previous { save() }
    }

    private func save() {
        guard let book else { return }
        marks[book.url.path] = Bookmark(track: track, seconds: seconds, duration: duration, updated: Date())
        persist()
    }

    /// Reading time fills the same hours as listening. While audio plays, the player counts it.
    func addReading(seconds: Double) {
        guard !playing, seconds > 0 else { return }
        listenedMs += Int64(seconds * 1000)
        persist()
    }

    private func persist() {
        defaults.set(try? JSONEncoder().encode(marks), forKey: "raven.positions")
        defaults.set(listenedMs, forKey: "raven.listenedMs")
    }

    nonisolated func audioPlayerDidFinishPlaying(_ player: AVAudioPlayer, successfully flag: Bool) {
        let id = ObjectIdentifier(player)
        Task { @MainActor in
            guard let audio, ObjectIdentifier(audio) == id, book != nil else { return }
            guard flag else {
                errorMessage = "Playback stopped unexpectedly."
                close()
                return
            }
            finishedTrack()
        }
    }

    private func finishedTrack() {
        guard let book else { return }
        listenedMs += Int64(max(0, duration - seconds) * 1000)
        seconds = duration
        if track + 1 < book.files.count {
            #if os(macOS)
            if sleepChapter != nil {
                cancelSleep()
                stopTimer()
                audio?.stop()
                audio = nil
                track += 1
                seconds = 0
                duration = 0
                save()
                nowPlaying.publish(self)
                return
            }
            #endif
            start(track + 1)
        } else {
            setCompleted(book, true)
        }
    }
}

#if os(macOS)
extension BookPlayer {
    func restoreMiniPlayer(from books: [LibraryBook]) {
        guard book == nil, let id = defaults.string(forKey: "raven.currentAudio"),
              let active = books.first(where: { $0.isAudio && $0.storageID == id }),
              let mark = marks[active.url.path], !mark.completed, active.files.indices.contains(mark.track) else { return }
        select(active)
        track = mark.track
        seconds = mark.seconds
        duration = mark.duration
        nowPlaying.publish(self)
    }

    private func setting(_ key: String) -> String {
        "raven.audio.\(book?.storageID ?? "").\(key)"
    }

    func setSpeed(_ value: Double) {
        speed = min(3, max(0.5, value))
        audio?.speed = speed
        defaults.set(speed, forKey: setting("speed"))
        nowPlaying.publish(self)
    }

    func setBoost(_ value: Double) {
        boost = min(12, max(0, value))
        audio?.boost = boost
        defaults.set(boost, forKey: setting("boost"))
    }

    func setSkipSilence(_ value: Bool) {
        skipSilence = value
        defaults.set(value, forKey: setting("skipSilence"))
        resetScan()
    }

    private func resetScan() {
        scan?.cancel()
        scan = nil
        scanWindow = nil
        silence = []
    }

    private func skipQuietAudio() {
        guard let book else { return }
        if scanWindow?.contains(seconds) != true {
            resetScan()
            let start = seconds
            let url = book.files[track]
            scanWindow = start..<(start + 60)
            scan = Task { [weak self] in
                let worker = Task.detached(priority: .utility) {
                    try SilenceScanner.ranges(in: url, from: start)
                }
                let result = await withTaskCancellationHandler { try? await worker.value } onCancel: { worker.cancel() }
                if !Task.isCancelled { self?.silence = result ?? [] }
            }
        }
        if let range = silence.first(where: { $0.contains(seconds) }) {
            seconds = min(range.upperBound, currentChapter?.end ?? duration)
            audio?.currentTime = seconds
            nowPlaying.publish(self)
        }
    }

    var currentChapter: AudioChapter? {
        guard let book else { return nil }
        let data = info[book]
        if let i = data.index(track: track, seconds: seconds) { return data.chapters[i] }
        return AudioChapter(track: track, start: 0, end: duration, title: book.trackName(track))
    }

    func jump(_ offset: Int) {
        guard let book else { return }
        let data = info[book]
        guard let index = data.index(track: track, seconds: seconds) else { return }
        let target = max(0, index + offset)
        guard data.chapters.indices.contains(target) else { return }
        let chapter = data.chapters[target]
        move(to: chapter.track, at: chapter.start)
    }

    func skip(_ delta: Double) {
        guard let book else { return }
        let chapters = info[book].chapters
        var position = seconds + delta
        var index = track
        while position < 0 && index > 0 {
            guard let end = chapters.last(where: { $0.track == index - 1 })?.end else { break }
            index -= 1
            position += end
        }
        while index + 1 < book.files.count,
              let length = chapters.last(where: { $0.track == index })?.end, length > 0, position >= length {
            index += 1
            position -= length
        }
        move(to: index, at: max(0, position))
    }

    private func move(to index: Int, at position: Double) {
        if track == index, duration > 0 { seek(position) }
        else {
            let resume = playing
            start(index, at: position, autoplay: resume)
        }
    }

    func point(_ label: String = "") -> ListeningPoint? {
        guard let book else { return nil }
        return ListeningPoint(track: track, seconds: seconds, label: label, file: book.files[track].lastPathComponent)
    }

    func restore(_ point: ListeningPoint) {
        guard let book, let index = point.index(in: book) else { return }
        start(index, at: point.seconds)
    }

    func cancelSleep() {
        sleepTask?.cancel()
        sleepTask = nil
        countdown = nil
        sleepChapter = nil
    }

    func sleepAfter(_ interval: TimeInterval) {
        cancelSleep()
        countdown = .paused(interval)
        resumeSleep()
    }

    private func resumeSleep() {
        guard playing, case .paused(let interval) = countdown else { return }
        let deadline = SuspendingClock.now.advanced(by: .seconds(interval))
        countdown = .running(until: deadline)
        sleepTask = Task { [weak self] in
            do { try await Task.sleep(until: deadline, clock: .suspending) } catch { return }
            guard !Task.isCancelled else { return }
            self?.cancelSleep()
            self?.pause()
        }
    }

    func sleepAtChapterEnd() {
        cancelSleep()
        sleepChapter = currentChapter
    }
}
#endif
