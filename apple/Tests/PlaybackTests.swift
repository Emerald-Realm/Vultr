#if os(macOS)
import AVFoundation
import MediaPlayer
import XCTest
@testable import Raven

final class PlaybackTests: XCTestCase {
    private func fixture() throws -> LibraryBook {
        let root = FileManager.default.temporaryDirectory.appending(path: UUID().uuidString, directoryHint: .isDirectory)
        try FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        addTeardownBlock { try? FileManager.default.removeItem(at: root) }
        let format = try XCTUnwrap(AVAudioFormat(standardFormatWithSampleRate: 24000, channels: 1))
        let buffer = try XCTUnwrap(AVAudioPCMBuffer(pcmFormat: format, frameCapacity: 96000))
        buffer.frameLength = buffer.frameCapacity
        buffer.floatChannelData![0].update(repeating: 0, count: Int(buffer.frameLength))
        let files = [root.appending(path: "one.wav"), root.appending(path: "two.wav")]
        for url in files {
            let file = try AVAudioFile(forWriting: url, settings: format.settings)
            try file.write(from: buffer)
        }
        return LibraryBook(url: root, root: root, files: files, isAudio: true)
    }

    func testChapterBoundaryAndWeightedProgress() {
        let info = BookInfo(chapters: [
            AudioChapter(track: 0, start: 0, end: 18, title: "Opening"),
            AudioChapter(track: 0, start: 18, end: 30, title: "Middle"),
            AudioChapter(track: 1, start: 0, end: 50, title: "End")
        ])
        XCTAssertEqual(info.index(track: 0, seconds: 17.95), 0)
        XCTAssertEqual(info.index(track: 0, seconds: 18), 1)
        XCTAssertEqual(info.index(track: 1, seconds: 0), 2)
        XCTAssertEqual(info.progress(track: 1, seconds: 10), 0.5, accuracy: 0.0001)
    }

    @MainActor func testNowPlayingPublishesTheActiveTrackCoverAndPlaybackState() async throws {
        let book = try fixture()
        let name = UUID().uuidString
        let defaults = try XCTUnwrap(UserDefaults(suiteName: name))
        defer { defaults.removePersistentDomain(forName: name) }
        let cover = try CoverImage(file: XCTUnwrap(BadgeImage.url(index: 0, withHours: false)))
        try cover.png.write(to: book.url.appending(path: "cover.png"))
        let player = BookPlayer(defaults: defaults)
        defer { player.close() }
        player.info.save(BookFields(title: "Test album", author: "Test writer"), for: book)
        await player.info.load(book)
        let center = MPNowPlayingInfoCenter.default()
        player.play(book, track: 0, at: 1)
        XCTAssertEqual(center.playbackState, .playing)
        XCTAssertEqual(center.nowPlayingInfo?[MPMediaItemPropertyTitle] as? String, "one")
        player.pause()
        player.seek(2)
        for _ in 0..<100 where center.nowPlayingInfo?[MPMediaItemPropertyArtwork] == nil {
            try await Task.sleep(for: .milliseconds(20))
        }
        let data = try XCTUnwrap(center.nowPlayingInfo)
        XCTAssertEqual(center.playbackState, .paused)
        XCTAssertEqual(data[MPMediaItemPropertyAlbumTitle] as? String, "Test album")
        XCTAssertEqual(data[MPMediaItemPropertyArtist] as? String, "Test writer")
        XCTAssertEqual(data[MPNowPlayingInfoPropertyElapsedPlaybackTime] as? Double, 2)
        XCTAssertEqual(data[MPMediaItemPropertyPlaybackDuration] as? Double, 4)
        XCTAssertEqual(data[MPNowPlayingInfoPropertyPlaybackRate] as? Double, 0)
        XCTAssertEqual(data[MPNowPlayingInfoPropertyChapterCount] as? Int, 2)
        let artwork = try XCTUnwrap(data[MPMediaItemPropertyArtwork] as? MPMediaItemArtwork)
        XCTAssertGreaterThan(artwork.bounds.width, 0)
        player.jump(1)
        player.setSpeed(1.5)
        player.toggle(book)
        XCTAssertEqual(center.nowPlayingInfo?[MPMediaItemPropertyTitle] as? String, "two")
        XCTAssertEqual(center.nowPlayingInfo?[MPNowPlayingInfoPropertyChapterNumber] as? Int, 1)
        XCTAssertEqual(center.nowPlayingInfo?[MPNowPlayingInfoPropertyPlaybackRate] as? Double, 1.5)
        player.info.save(BookFields(title: "Revised"), for: book)
        XCTAssertEqual(center.nowPlayingInfo?[MPMediaItemPropertyAlbumTitle] as? String, "Revised")
        player.close()
        XCTAssertNil(center.nowPlayingInfo)
        XCTAssertEqual(center.playbackState, .stopped)
    }

    @MainActor func testEmbeddedChapterChangesNowPlayingTitleAndTimeWithinOneFile() async throws {
        let paths = (ProcessInfo.processInfo.environment["PATH"] ?? "").split(separator: ":")
        let ffmpeg = paths.map { URL(filePath: String($0)).appending(path: "ffmpeg") }
            .first { FileManager.default.isExecutableFile(atPath: $0.path) }
        guard let ffmpeg else { throw XCTSkip("Install ffmpeg to generate a chaptered audiobook") }
        let fixture = try fixture()
        let tags = fixture.root.appending(path: "chapters.txt")
        let file = fixture.root.appending(path: "sample.m4b")
        let cover = try XCTUnwrap(BadgeImage.url(index: 0, withHours: false))
        try """
        ;FFMETADATA1
        title=Full track
        artist=Test author
        album=Example book
        [CHAPTER]
        TIMEBASE=1/1000
        START=0
        END=1500
        title=First chapter
        [CHAPTER]
        TIMEBASE=1/1000
        START=1500
        END=4000
        title=Second chapter
        """.write(to: tags, atomically: true, encoding: .utf8)
        let process = try Process.run(ffmpeg, arguments: [
            "-loglevel", "error", "-i", fixture.files[0].path, "-i", tags.path, "-i", cover.path,
            "-map", "0:a", "-map", "2:v", "-map_metadata", "1", "-map_chapters", "1",
            "-c:a", "aac", "-c:v", "copy", "-disposition:v:0", "attached_pic", "-f", "mp4", file.path
        ])
        process.waitUntilExit()
        XCTAssertEqual(process.terminationStatus, 0)
        let book = LibraryBook(url: file, root: fixture.root, files: [file], isAudio: true)
        let name = UUID().uuidString
        let defaults = try XCTUnwrap(UserDefaults(suiteName: name))
        defer { defaults.removePersistentDomain(forName: name) }
        let player = BookPlayer(defaults: defaults)
        defer { player.close() }
        await player.info.load(book)
        let center = MPNowPlayingInfoCenter.default()
        player.play(book, track: 0, at: 1.1)
        XCTAssertEqual(center.nowPlayingInfo?[MPMediaItemPropertyTitle] as? String, "First chapter")
        for _ in 0..<100 where player.seconds < 1.6 { try await Task.sleep(for: .milliseconds(20)) }
        XCTAssertEqual(center.nowPlayingInfo?[MPMediaItemPropertyTitle] as? String, "Second chapter")
        player.pause()
        player.seek(2.5)
        let data = try XCTUnwrap(center.nowPlayingInfo)
        XCTAssertEqual(data[MPMediaItemPropertyAlbumTitle] as? String, "Example book")
        XCTAssertEqual(data[MPMediaItemPropertyArtist] as? String, "Test author")
        XCTAssertEqual(try XCTUnwrap(data[MPNowPlayingInfoPropertyElapsedPlaybackTime] as? Double), 1, accuracy: 0.05)
        XCTAssertEqual(try XCTUnwrap(data[MPMediaItemPropertyPlaybackDuration] as? Double), 2.5, accuracy: 0.05)
        XCTAssertNotNil(data[MPMediaItemPropertyArtwork])
        player.seek(0.5)
        XCTAssertEqual(center.nowPlayingInfo?[MPMediaItemPropertyTitle] as? String, "First chapter")
    }

    @MainActor func testPauseSkipRestoreAndSleep() async throws {
        let book = try fixture()
        let name = UUID().uuidString
        let defaults = try XCTUnwrap(UserDefaults(suiteName: name))
        defer { defaults.removePersistentDomain(forName: name) }
        let player = BookPlayer(defaults: defaults)
        defer { player.close() }
        await player.info.load(book)
        XCTAssertEqual(player.info[book].duration, 8, accuracy: 0.01)
        player.play(book, track: 0, at: 1)
        XCTAssertTrue(player.playing)
        player.pause()
        player.seek(3.5)
        player.skip(1)
        XCTAssertEqual(player.track, 1)
        XCTAssertEqual(player.seconds, 0.5, accuracy: 0.02)
        XCTAssertFalse(player.playing)
        let point = try XCTUnwrap(player.point("Note"))
        player.log.save(point)
        player.setSpeed(1.25)
        player.setBoost(2)
        player.jump(-1)
        XCTAssertEqual(player.track, 0)
        player.restore(point)
        XCTAssertEqual(player.track, 1)
        player.sleepAfter(0.25)
        try await Task.sleep(for: .milliseconds(550))
        XCTAssertFalse(player.playing)
        XCTAssertNil(player.sleepRemaining)
        XCTAssertGreaterThan(player.seconds, 0.5)
        player.close()

        let restored = BookPlayer(defaults: defaults)
        defer { restored.close() }
        restored.toggle(book)
        XCTAssertEqual(restored.speed, 1.25)
        XCTAssertEqual(restored.boost, 2)
        XCTAssertEqual(restored.log.bookmarks, [point])
        XCTAssertFalse(restored.log.history.isEmpty)
        restored.log.remove(point)
        XCTAssertTrue(restored.log.bookmarks.isEmpty)
    }

    @MainActor func testSleepCountsOnlyPlayingTime() async throws {
        let book = try fixture()
        let name = UUID().uuidString
        let defaults = try XCTUnwrap(UserDefaults(suiteName: name))
        defer { defaults.removePersistentDomain(forName: name) }
        let player = BookPlayer(defaults: defaults)
        defer { player.close() }
        player.play(book, track: 0, at: 0)
        player.pause()
        player.sleepAfter(0.8)
        try await Task.sleep(for: .milliseconds(150))
        XCTAssertEqual(player.sleepRemaining, 0.8)
        player.toggle(book)
        try await Task.sleep(for: .milliseconds(300))
        player.pause()
        let frozen = try XCTUnwrap(player.sleepRemaining)
        XCTAssertLessThan(frozen, 0.6)
        XCTAssertGreaterThan(frozen, 0)
        player.start(1, autoplay: false)
        try await Task.sleep(for: .milliseconds(900))
        XCTAssertEqual(player.sleepRemaining, frozen)
        player.toggle(book)
        try await Task.sleep(for: .milliseconds(700))
        XCTAssertNil(player.sleepRemaining)
        XCTAssertFalse(player.playing)
    }

    @MainActor func testReplacingOrCancellingAPausedTimerDoesNotInterruptPlayback() async throws {
        let book = try fixture()
        let name = UUID().uuidString
        let defaults = try XCTUnwrap(UserDefaults(suiteName: name))
        defer { defaults.removePersistentDomain(forName: name) }
        let player = BookPlayer(defaults: defaults)
        defer { player.close() }
        player.play(book, track: 0, at: 0)
        player.sleepAfter(0.2)
        player.pause()
        player.sleepAfter(0.4)
        player.toggle(book)
        player.sleepAtChapterEnd()
        XCTAssertNil(player.sleepRemaining)
        XCTAssertNotNil(player.sleepChapter)
        player.pause()
        player.cancelSleep()
        player.toggle(book)
        try await Task.sleep(for: .milliseconds(650))
        XCTAssertTrue(player.playing)
        XCTAssertNil(player.sleepRemaining)
        XCTAssertNil(player.sleepChapter)
    }

    @MainActor func testRestoringMiniPlayerDoesNotAutoplayAndExplicitCloseClearsIt() async throws {
        let book = try fixture()
        let name = UUID().uuidString
        let defaults = try XCTUnwrap(UserDefaults(suiteName: name))
        defer { defaults.removePersistentDomain(forName: name) }
        let original = BookPlayer(defaults: defaults)
        defer { original.close() }
        original.play(book, track: 1, at: 0)
        original.pause()
        original.seek(2.5)
        let restored = BookPlayer(defaults: defaults)
        restored.restoreMiniPlayer(from: [book])
        XCTAssertEqual(restored.book, book)
        XCTAssertEqual(restored.track, 1)
        XCTAssertEqual(restored.seconds, 2.5)
        XCTAssertFalse(restored.playing)
        restored.close()
        restored.restoreMiniPlayer(from: [book])
        XCTAssertNil(restored.book)
    }

    @MainActor func testLocalEditsDoNotRewriteTheAudio() async throws {
        let book = try fixture()
        let name = UUID().uuidString
        let defaults = try XCTUnwrap(UserDefaults(suiteName: name))
        defer { defaults.removePersistentDomain(forName: name) }
        let before = try Data(contentsOf: book.files[0])
        let fields = BookFields(title: "Example", author: "Test", year: "2026", summary: "Preview")
        BookInfoStore(defaults).save(fields, for: book)
        let store = BookInfoStore(defaults)
        await store.load(book)
        XCTAssertEqual(store[book].fields, fields)
        XCTAssertEqual(try Data(contentsOf: book.files[0]), before)
    }

    func testSilenceScannerKeepsEdges() throws {
        let book = try fixture()
        let ranges = try SilenceScanner.ranges(in: book.files[0], from: 0)
        XCTAssertEqual(ranges.count, 1)
        XCTAssertGreaterThan(try XCTUnwrap(ranges.first?.lowerBound), 0)
        XCTAssertLessThan(try XCTUnwrap(ranges.last?.upperBound), 4)
    }

    @MainActor func testSleepAtTrackBoundaryDoesNotPlayNextFile() async throws {
        let book = try fixture()
        let name = UUID().uuidString
        let defaults = try XCTUnwrap(UserDefaults(suiteName: name))
        defer { defaults.removePersistentDomain(forName: name) }
        let player = BookPlayer(defaults: defaults)
        defer { player.close() }
        await player.info.load(book)
        player.play(book, track: 0, at: 3.55)
        player.sleepAtChapterEnd()
        try await Task.sleep(for: .seconds(1))
        XCTAssertFalse(player.playing)
        XCTAssertNil(player.sleepChapter)
        XCTAssertNotNil(player.book)
        XCTAssertFalse(player.marks[book.url.path]?.completed ?? true)
    }
}
#endif
