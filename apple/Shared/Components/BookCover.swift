import SwiftUI
import AVFoundation
import QuickLookThumbnailing

enum CoverPlacement {
    case flat, wood, adaptive, folder, focus

    func aspectRatio(audio: Bool, artwork: CGSize?, style: ArtworkStyle? = nil) -> CGFloat {
        if style?.round == true { return 1 }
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
    /// Editors show the image itself, without a spine or a disc.
    var plain = false
    /// Turns the disc, when the reader wants that.
    var playing = false
    private var large: Bool { placement == .focus }
    private var choice = ArtworkChoice()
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

    init(book: LibraryBook, grid: Bool, showTitle: Bool, placement: CoverPlacement = .flat,
         highlighted: Bool = false, plain: Bool = false, playing: Bool = false, original: Bool = false) {
        self.book = book
        self.grid = grid
        self.showTitle = showTitle
        self.placement = placement
        self.highlighted = highlighted
        self.plain = plain
        self.playing = playing
        #if os(macOS)
        self.original = original
        #endif
    }

    var body: some View {
        let style = plain ? nil : choice.style
        let size = artwork.map { CGSize(width: $0.width, height: $0.height) }
        ArtworkFrame(style: style, radius: large ? 14 : placement == .folder ? 4 : 8,
                     lift: large ? 14 : 3, highlighted: highlighted) {
            if let artwork {
                Image(decorative: artwork, scale: 1).resizable().scaledToFill()
            } else {
                FallbackCover(book: book, title: model.title(book), grid: grid, showTitle: showTitle, large: large, style: style)
            }
        }
            .modifier(DiscSpin(active: playing && style == .disc && choice.rotate, resets: style != .disc))
            .aspectRatio(placement.aspectRatio(audio: book.isAudio, artwork: size, style: style), contentMode: .fit)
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

/// Draws a cover as a plain card, a book or a disc. Matches `BookArtwork` in the Android app.
struct ArtworkFrame<Content: View>: View {
    let style: ArtworkStyle?
    var radius: CGFloat = 8
    var lift: CGFloat = 3
    var highlighted = false
    @ViewBuilder let content: () -> Content

    private var outline: AnyShape {
        switch style {
        case nil, .standard: AnyShape(RoundedRectangle(cornerRadius: radius))
        case .spine:
            AnyShape(UnevenRoundedRectangle(topLeadingRadius: radius * 0.45, bottomLeadingRadius: radius * 0.45,
                                            bottomTrailingRadius: radius, topTrailingRadius: radius))
        case .disc: AnyShape(Circle())
        }
    }

    var body: some View {
        let shape = style == .disc ? AnyShape(DiscShape()) : outline
        Rectangle().fill(RavenColor.primary.opacity(0.12).gradient)
            .overlay {
                content()
            }
            .overlay {
                switch style {
                case nil, .standard: EmptyView()
                case .spine: BookSpine()
                case .disc: DiscFinish()
                }
            }
            .clipShape(shape, style: FillStyle(eoFill: true))
            .overlay {
                outline.stroke(highlighted ? RavenColor.coverHighlight : RavenColor.title.opacity(0.08),
                               lineWidth: highlighted ? 2 : 1)
            }
            .background {
                if style != nil {
                    shape.fill(.black.opacity(0.9), style: FillStyle(eoFill: true))
                        .shadow(color: .black.opacity(0.32), radius: lift, x: 1, y: lift > 3 ? 7 : 2)
                }
            }
    }
}

/// One turn takes eight seconds. The disc stops where it is on pause and goes on from there.
private struct DiscSpin: ViewModifier {
    let active: Bool
    let resets: Bool
    @State private var angle = 0.0
    @State private var since: Date?
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    private static let speed = 45.0

    func body(content: Content) -> some View {
        let turning = active && !reduceMotion
        TimelineView(.animation(minimumInterval: 1 / 30, paused: !turning)) { time in
            content.rotationEffect(.degrees(resets ? 0 : angle + (since.map { max(0, time.date.timeIntervalSince($0)) * Self.speed } ?? 0)))
        }
        .onChange(of: turning, initial: true) { _, on in
            if on { since = Date() } else if let start = since {
                angle = (angle + Date().timeIntervalSince(start) * Self.speed).truncatingRemainder(dividingBy: 360)
                since = nil
            }
        }
    }
}

private enum RecordSize {
    static let hub: CGFloat = 0.24, hole: CGFloat = 0.1
}

/// A circle with a real hole, so the shelf or page shows through it.
private struct DiscShape: Shape {
    func path(in rect: CGRect) -> Path {
        let radius = min(rect.width, rect.height) / 2
        func circle(_ radius: CGFloat) -> CGRect {
            CGRect(x: rect.midX - radius, y: rect.midY - radius, width: radius * 2, height: radius * 2)
        }
        var path = Path(ellipseIn: circle(radius))
        path.addEllipse(in: circle(radius * RecordSize.hole))
        return path
    }
}

private struct DiscFinish: View {
    var body: some View {
        Canvas { context, size in
            let center = CGPoint(x: size.width / 2, y: size.height / 2), radius = min(size.width, size.height) / 2
            let line = max(0.6, radius * 0.012)
            func circle(_ share: CGFloat) -> Path {
                Path(ellipseIn: CGRect(x: center.x - radius * share, y: center.y - radius * share,
                                       width: radius * share * 2, height: radius * share * 2))
            }
            let light = Color.white.opacity(0.38), clear = Color.white.opacity(0)
            context.fill(circle(1), with: .conicGradient(Gradient(colors: [clear, clear, light, clear, clear, clear, light, clear, clear]), center: center))
            context.fill(circle(RecordSize.hub), with: .color(.white.opacity(0.55)))
            context.stroke(circle(RecordSize.hub), with: .color(.black.opacity(0.25)), lineWidth: line)
            context.stroke(circle(RecordSize.hole), with: .color(.black.opacity(0.3)), lineWidth: line * 2)
            context.stroke(circle(0.985), with: .color(.white.opacity(0.5)), lineWidth: line * 2)
        }
        .allowsHitTesting(false).accessibilityHidden(true)
    }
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
    var style: ArtworkStyle?

    var body: some View {
        let seed = book.title.utf8.reduce(0) { ($0 * 31 + Int($1)) % 997 }
        let tint = [RavenColor.primary, BadgeImage.accent(0), BadgeImage.accent(1), BadgeImage.accent(2)][seed % 4]
        ZStack {
            LinearGradient(colors: [tint.opacity(0.72), tint.opacity(0.18)], startPoint: .topLeading, endPoint: .bottomTrailing)
                .background(Color.black)
            if style?.round == true {
                RoundFallback(icon: book.isAudio ? .audio : .ebooks, title: showTitle ? title : nil, disc: style == .disc)
            } else {
                VStack(spacing: 8) {
                    MageIconView(icon: book.isAudio ? .audio : .ebooks, active: true, size: large ? 76 : grid ? (showTitle ? 30 : 44) : 24)
                    if showTitle {
                        Text(title).font(RavenFont.font(17, .semibold)).minimumScaleFactor(0.7)
                            .lineLimit(3).multilineTextAlignment(.center)
                    }
                }
                .padding(grid ? 10 : 0)
            }
        }
        .foregroundStyle(.white)
        .accessibilityHidden(true)
    }
}

/// The icon sits above the middle and the title below it, clear of the hole in a disc.
private struct RoundFallback: View {
    let icon: MageIcon
    let title: String?
    let disc: Bool

    var body: some View {
        GeometryReader { area in
            let side = min(area.size.width, area.size.height)
            let center = CGPoint(x: area.size.width / 2, y: area.size.height / 2)
            MageIconView(icon: icon, active: true, size: side * 0.2)
                .position(x: center.x, y: center.y - side * (disc ? 0.29 : title == nil ? 0 : 0.2))
            if let title {
                Text(title).font(RavenFont.font(max(8, side * 0.09), .semibold)).minimumScaleFactor(0.7)
                    .lineLimit(2).multilineTextAlignment(.center)
                    .frame(width: side * 0.66, height: side * 0.25)
                    .position(x: center.x, y: center.y + side * (disc ? 0.27 : 0.12))
            }
        }
    }
}
