import SwiftUI
import AVFoundation
import QuickLookThumbnailing

enum CoverPlacement {
    case flat, wood, adaptive, folder, focus

    var hasSpine: Bool { self != .flat }

    func aspectRatio(audio: Bool, artwork: CGSize?) -> CGFloat {
        guard self == .wood, let artwork, artwork.width > 0, artwork.height > 0 else { return audio ? 1 : 0.75 }
        return min(1.2, max(0.6, artwork.width / artwork.height))
    }
}

extension LibraryLayout {
    var coverPlacement: CoverPlacement {
        switch self {
        case .wood: .wood
        case .adaptive: .adaptive
        default: .flat
        }
    }
}

struct BookCover: View {
    let book: LibraryBook
    let grid: Bool
    let showTitle: Bool
    var placement: CoverPlacement = .flat
    var highlighted = false
    private var large: Bool { placement == .focus }
    @State private var artwork: CGImage?
    @Environment(AppModel.self) private var model
    #if os(macOS)
    var original = false
    private var overrideURL: URL? { original ? nil : model.player.info.coverURL(for: book) }
    #else
    private var overrideURL: URL? { nil }
    #endif

    private struct Source: Equatable {
        let book: LibraryBook
        let overrideURL: URL?
    }

    var body: some View {
        let radius: CGFloat = large ? 14 : placement == .folder ? 4 : 8
        let hinge: CGFloat = placement.hasSpine ? radius * 0.45 : radius
        let outline = UnevenRoundedRectangle(topLeadingRadius: hinge, bottomLeadingRadius: hinge,
                                             bottomTrailingRadius: radius, topTrailingRadius: radius)
        let size = artwork.map { CGSize(width: $0.width, height: $0.height) }
        outline.fill(RavenColor.primary.opacity(0.12).gradient)
            .aspectRatio(placement.aspectRatio(audio: book.isAudio, artwork: size), contentMode: .fit)
            .overlay {
                if let artwork {
                    Image(decorative: artwork, scale: 1).resizable().scaledToFill()
                } else {
                    FallbackCover(book: book, title: model.title(book), grid: grid, showTitle: showTitle, large: large)
                }
            }
            .overlay { if placement.hasSpine { BookSpine() } }
            .clipShape(outline)
            .overlay {
                outline.strokeBorder(highlighted ? RavenColor.coverHighlight : RavenColor.title.opacity(0.08),
                                     lineWidth: highlighted ? 2 : 1)
            }
            .background {
                if placement.hasSpine {
                    outline.fill(.black.opacity(0.9))
                        .shadow(color: .black.opacity(0.32), radius: large ? 14 : 3, x: 1, y: large ? 7 : 2)
                }
            }
            .frame(width: grid ? nil : 48, height: grid ? nil : 52)
            .task(id: Source(book: book, overrideURL: overrideURL)) {
                artwork = nil
                let image = await BookArtwork.load(book, overrideURL: overrideURL, large: large)
                if !Task.isCancelled { artwork = image }
            }
    }
}

enum BookArtwork {
    static func load(_ book: LibraryBook, overrideURL: URL?, large: Bool, track: Int = 0) async -> CGImage? {
        func thumbnail(_ source: CGImageSource?) -> CGImage? {
            guard let source else { return nil }
            return CGImageSourceCreateThumbnailAtIndex(source, 0, [
                kCGImageSourceCreateThumbnailFromImageAlways: true,
                kCGImageSourceThumbnailMaxPixelSize: large ? 1024 : 440,
                kCGImageSourceCreateThumbnailWithTransform: true
            ] as CFDictionary)
        }
        if let overrideURL, let image = thumbnail(CGImageSourceCreateWithURL(overrideURL as CFURL, nil)) {
            return image
        }
        let scoped = book.root.startAccessingSecurityScopedResource()
        defer { if scoped { book.root.stopAccessingSecurityScopedResource() } }
        if book.isAudio, book.source == nil {
            if book.url.hasDirectoryPath {
                for name in ["cover.jpg", "cover.png", "folder.jpg", "cover.jpeg", "folder.png"] {
                    let url = book.url.appendingPathComponent(name)
                    if let image = thumbnail(CGImageSourceCreateWithURL(url as CFURL, nil)) { return image }
                }
            }
            for index in track == 0 ? [0] : [track, 0] where book.files.indices.contains(index) {
                guard !Task.isCancelled else { return nil }
                let metadata = try? await AVURLAsset(url: book.files[index]).load(.commonMetadata)
                if let item = metadata?.first(where: { $0.commonKey == .commonKeyArtwork }),
                   let data = try? await item.load(.dataValue),
                   let image = thumbnail(CGImageSourceCreateWithData(data as CFData, nil)) {
                    return image
                }
            }
            return nil
        }
        let size = large ? CGSize(width: 440, height: 580) : CGSize(width: 220, height: 300)
        let request = QLThumbnailGenerator.Request(fileAt: book.source ?? book.url, size: size, scale: 2, representationTypes: .thumbnail)
        return try? await QLThumbnailGenerator.shared.generateBestRepresentation(for: request).cgImage
    }

    #if os(macOS)
    @MainActor static func fallback(_ book: LibraryBook, title: String) -> CGImage? {
        let cover = FallbackCover(book: book, title: title, grid: true, showTitle: true, large: true)
            .frame(width: 260, height: 260)
        let renderer = ImageRenderer(content: cover)
        renderer.scale = 3
        return renderer.cgImage
    }
    #endif
}

/// Android's shelf paints an eight-point roll with a two-point highlight at seven.
struct BookSpine: View {
    var body: some View {
        GeometryReader { area in
            let unit = min(2.25, max(0.35, area.size.width / 160))
            ZStack(alignment: .leading) {
                Rectangle().fill(.white.opacity(0.35)).frame(width: 2 * unit).offset(x: 7 * unit)
                LinearGradient(colors: [.black.opacity(0.3), .white.opacity(0.4), .black.opacity(0.15), .clear],
                               startPoint: .leading, endPoint: .trailing)
                    .frame(width: 8 * unit)
            }
        }
        .allowsHitTesting(false)
        .accessibilityHidden(true)
    }
}

private struct FallbackCover: View {
    let book: LibraryBook
    let title: String
    let grid: Bool
    let showTitle: Bool
    let large: Bool

    var body: some View {
        let seed = book.title.utf8.reduce(0) { ($0 * 31 + Int($1)) % 997 }
        let tint = [RavenColor.primary, BadgeImage.accent(0), BadgeImage.accent(1), BadgeImage.accent(2)][seed % 4]
        ZStack {
            LinearGradient(colors: [tint.opacity(0.72), tint.opacity(0.18)], startPoint: .topLeading, endPoint: .bottomTrailing)
                .background(Color.black)
            VStack(spacing: 8) {
                MageIconView(icon: book.isAudio ? .audio : .ebooks, active: true, size: large ? 76 : grid ? (showTitle ? 30 : 44) : 24)
                if showTitle {
                    Text(title).font(RavenFont.font(17, .semibold)).minimumScaleFactor(0.7)
                        .lineLimit(3).multilineTextAlignment(.center)
                }
            }
            .padding(grid ? 10 : 0)
        }
        .foregroundStyle(.white)
        .accessibilityHidden(true)
    }
}
