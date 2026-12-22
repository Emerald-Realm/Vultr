import SwiftUI
import ImageIO
import UniformTypeIdentifiers

struct BadgeDetails: View {
    @State var position: Int
    @Binding var selected: String
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let time = model.player.listenedMs
        let summary = SharedCore.listeningProgress(listenedMs: time, selectedBadgeId: selected.isEmpty ? nil : selected)
        let badge = summary.badges[position]
        let current = badge.id == summary.displayBadge.id
        let hours = badge.hours == 1 ? "1 hour" : "\(badge.hours) hours"
        VStack(spacing: 16) {
            HStack {
                Text("Badge \(position + 1) of \(summary.badges.count)").foregroundStyle(RavenColor.icon)
                Spacer()
                Button("Done") { dismiss() }.buttonStyle(RavenButton(compact: true)).keyboardShortcut(.cancelAction)
            }
            HStack {
                Button { position -= 1 } label: { Image(systemName: "chevron.left") }
                    .disabled(position == 0).keyboardShortcut(.leftArrow, modifiers: []).accessibilityLabel("Previous badge")
                Spacer()
                BadgeImage(badge: badge, size: 154, fullColor: true)
                Spacer()
                Button { position += 1 } label: { Image(systemName: "chevron.right") }
                    .disabled(position + 1 == summary.badges.count)
                    .keyboardShortcut(.rightArrow, modifiers: []).accessibilityLabel("Next badge")
            }.buttonStyle(RavenButton(compact: true))
            Text(badge.title).font(RavenFont.font(24, .bold))
            if badge.earned {
                Text("Unlocked at \(hours) of listening.").foregroundStyle(RavenColor.subTitle)
                Button(current ? "Current badge" : "Set as my badge") {
                    selected = badge.id
                    dismiss()
                }.buttonStyle(RavenButton(primary: !current)).disabled(current)
                BadgeExport(index: badge.index).id(badge.id)
            } else {
                let target = Int64(badge.hours) * 3_600_000
                let remaining = Duration.seconds(max(1, (target - time + 999) / 1000))
                Label("Unlocks at \(hours) of listening", systemImage: "lock")
                    .foregroundStyle(RavenColor.subTitle)
                ProgressView(value: min(1, Double(time) / Double(target)))
                    .tint(BadgeImage.color(badge)).frame(maxWidth: 300)
                    .accessibilityLabel("Progress to \(badge.title)")
                Text(remaining.formatted(.units(allowed: [.hours, .minutes, .seconds], width: .wide, maximumUnitCount: 2)) + " to go")
                    .foregroundStyle(RavenColor.icon).font(RavenFont.font(14))
            }
        }
        .multilineTextAlignment(.center).padding(24)
        #if os(macOS)
        .frame(width: 410, height: 464, alignment: .top)
        #endif
        .ravenPresentation()
    }
}

struct ListeningImage: Transferable {
    let data: Data

    static var transferRepresentation: some TransferRepresentation {
        DataRepresentation(exportedContentType: .png) { $0.data }
    }

    @MainActor static func render(summary: ListeningSummary, time: Int64, finished: Int) -> ListeningImage? {
        let renderer = ImageRenderer(content: ListeningCard(summary: summary, time: time, finished: finished)
            .environment(\.colorScheme, .light))
        renderer.scale = 3
        let data = NSMutableData()
        guard let image = renderer.cgImage,
              let output = CGImageDestinationCreateWithData(data, UTType.png.identifier as CFString, 1, nil) else { return nil }
        CGImageDestinationAddImage(output, image, nil)
        guard CGImageDestinationFinalize(output) else { return nil }
        return ListeningImage(data: data as Data)
    }

    var preview: Image? {
        guard let source = CGImageSourceCreateWithData(data as CFData, nil),
              let image = CGImageSourceCreateImageAtIndex(source, 0, nil) else { return nil }
        return Image(decorative: image, scale: 1)
    }
}

private struct BadgeExport: View {
    let index: Int
    @State private var file: ListeningImage?

    var body: some View {
        Group {
            if let file { ExportActions(file: file, name: "Raven badge") }
            else { Text("Badge image unavailable").foregroundStyle(RavenColor.icon) }
        }.onAppear {
            if let url = BadgeImage.url(index: index, withHours: true), let bytes = try? Data(contentsOf: url) {
                file = ListeningImage(data: bytes)
            }
        }
    }
}

private struct ExportActions: View {
    let file: ListeningImage
    let name: String
    @State private var exporting = false
    @State private var failed = false

    var body: some View {
        HStack(spacing: 12) {
            ShareLink(item: file, preview: SharePreview(name, image: file.preview ?? Image(systemName: "headphones"))) {
                Label("Share", systemImage: "square.and.arrow.up")
            }
            Button { exporting = true } label: {
                Label("Save image", systemImage: "square.and.arrow.down")
            }
        }
        .buttonStyle(RavenButton(compact: true))
        .fileExporter(isPresented: $exporting, item: file, contentTypes: [.png], defaultFilename: name) { result in
            if case .failure = result { failed = true }
        }
        .alert("Couldn’t save the image.", isPresented: $failed) { Button("OK") {} }
    }
}

struct ListeningShareSheet: View {
    let summary: ListeningSummary
    let time: Int64
    let finished: Int
    @Environment(\.dismiss) private var dismiss
    @State private var file: ListeningImage?

    var body: some View {
        VStack(spacing: 16) {
            HStack {
                Text("Share your listening").font(RavenFont.font(20, .bold))
                Spacer()
                Button("Done") { dismiss() }.buttonStyle(RavenButton(compact: true)).keyboardShortcut(.cancelAction)
            }
            if let file, let preview = file.preview {
                preview.resizable().scaledToFit().frame(height: 296)
                    .clipShape(RoundedRectangle(cornerRadius: 14))
                    .overlay(RoundedRectangle(cornerRadius: 14).strokeBorder(RavenColor.borderStrong))
                    .accessibilityLabel("Listening summary with your badge, level, listening time and books finished")
                ExportActions(file: file, name: "Raven listening")
            } else {
                Text("Couldn’t prepare your listening image.")
            }
        }
        .padding(24)
        #if os(macOS)
        .frame(width: 396, height: 444)
        #endif
        .ravenPresentation()
        .onAppear { file = ListeningImage.render(summary: summary, time: time, finished: finished) }
    }
}

private struct ListeningCard: View {
    let summary: ListeningSummary
    let time: Int64
    let finished: Int

    var body: some View {
        VStack(spacing: 16) {
            Text("Raven").font(RavenFont.font(20, .bold))
            BadgeImage(badge: summary.displayBadge, size: 116)
            Text(summary.displayBadge.earned ? summary.displayBadge.title : "Reader")
                .font(RavenFont.font(25, .bold))
            Text("Level \(summary.level)").font(RavenFont.font(15, .medium)).foregroundStyle(.secondary)
            VStack(spacing: 10) {
                Text(Duration.milliseconds(time).formatted(.units(allowed: [.hours, .minutes, .seconds], width: .abbreviated, maximumUnitCount: 2)))
                    .font(RavenFont.font(34, .bold)).foregroundStyle(RavenColor.primary)
                Text("Listening time").font(RavenFont.font(15, .medium))
                Divider()
                Text("\(finished) \(finished == 1 ? "book" : "books") finished")
                    .font(RavenFont.font(16, .semibold))
            }
            .padding(20).frame(maxWidth: .infinity)
            .background(RavenColor.bgSecondary, in: RoundedRectangle(cornerRadius: 16))
        }
        .padding(26).frame(width: 350, height: 470)
        .foregroundStyle(.black).background(.white)
    }
}
