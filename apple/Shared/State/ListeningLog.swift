#if os(macOS)
import Foundation
import Observation

struct ListeningPoint: Codable, Identifiable, Equatable {
    let id: UUID
    let date: Date
    let track: Int
    let seconds: Double
    var label: String
    var file: String?

    init(track: Int, seconds: Double, label: String, file: String? = nil) {
        id = UUID()
        date = Date()
        self.track = track
        self.seconds = seconds
        self.label = label
        self.file = file
    }

    func index(in book: LibraryBook) -> Int? {
        if let file { return book.files.firstIndex { $0.lastPathComponent == file } }
        return book.files.indices.contains(track) ? track : nil
    }
}

@MainActor @Observable
final class ListeningLog {
    private(set) var bookmarks: [ListeningPoint] = []
    private(set) var history: [ListeningPoint] = []
    private let defaults: UserDefaults
    private var key = ""

    init(defaults: UserDefaults) { self.defaults = defaults }

    func select(_ book: LibraryBook) {
        key = "raven.listening." + book.storageID
        func load(_ suffix: String) -> [ListeningPoint] {
            defaults.data(forKey: key + suffix).flatMap { try? JSONDecoder().decode([ListeningPoint].self, from: $0) } ?? []
        }
        bookmarks = load(".bookmarks")
        history = load(".history")
    }

    func save(_ point: ListeningPoint) {
        bookmarks.removeAll { $0.id == point.id }
        bookmarks.append(point)
        bookmarks.sort { ($0.track, $0.seconds) < ($1.track, $1.seconds) }
        defaults.set(try? JSONEncoder().encode(bookmarks), forKey: key + ".bookmarks")
    }

    func remove(_ point: ListeningPoint) {
        bookmarks.removeAll { $0.id == point.id }
        defaults.set(try? JSONEncoder().encode(bookmarks), forKey: key + ".bookmarks")
    }

    func record(_ point: ListeningPoint) {
        if let first = history.first, first.track == point.track, first.label == point.label,
           abs(first.date.timeIntervalSince(point.date)) < 1 { return }
        history.insert(point, at: 0)
        history = Array(history.prefix(250))
        defaults.set(try? JSONEncoder().encode(history), forKey: key + ".history")
    }
}
#endif
