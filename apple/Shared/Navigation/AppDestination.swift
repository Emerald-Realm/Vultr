import SwiftUI

/// Top-level places in Raven. The order, labels and icons match the Android dock.
enum AppDestination: String, CaseIterable, Identifiable, Hashable {
    case audio
    case ebooks
    case folders
    case profile
    case settings

    var id: String { rawValue }

    /// Library places sit at the top of the sidebar; account places are pinned to its bottom.
    static let library: [AppDestination] = [.audio, .ebooks, .folders]
    static let account: [AppDestination] = [.profile, .settings]

    var label: String {
        switch self {
        case .audio: "Audio"
        case .ebooks: "E-books"
        case .folders: "Book folders"
        case .profile: "Profile"
        case .settings: "Settings"
        }
    }

    var icon: MageIcon {
        switch self {
        case .audio: .audio
        case .ebooks: .ebooks
        case .folders: .folders
        case .profile: .profile
        case .settings: .settings
        }
    }

    var shortcut: KeyEquivalent {
        switch self {
        case .audio: "1"
        case .ebooks: "2"
        case .folders: "3"
        case .profile: "4"
        case .settings: ","
        }
    }
}
