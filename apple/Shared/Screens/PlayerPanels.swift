#if os(macOS)
import SwiftUI

enum PlayerPanel: String, Identifiable {
    case chapters = "Chapters", speed = "Speed", bookmarks = "Bookmarks", history = "History"
    case sleep = "Sleep", options = "Playback options"
    var id: String { rawValue }
}

struct PlayerPanelView: View {
    let panel: PlayerPanel
    let book: LibraryBook
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var editing: ListeningPoint?
    @State private var customMinutes = "30"
    @FocusState private var editingMinutes: Bool
    private var minutes: Int? {
        guard let value = Int(customMinutes), (1...240).contains(value) else { return nil }
        return value
    }
    private var player: BookPlayer { model.player }
    private var data: BookInfo { player.info[book] }

    var body: some View {
        VStack(alignment: .leading, spacing: 18) {
            HStack {
                Text(panel.rawValue).font(RavenFont.font(22, .bold))
                Spacer()
                Button("Done") { dismiss() }.buttonStyle(RavenButton(primary: true, compact: true))
                    .keyboardShortcut(editingMinutes ? nil : .defaultAction)
            }
            switch panel {
            case .speed: speed
            case .chapters: chapters
            case .sleep: sleep
            case .bookmarks:
                Button { editing = player.point() } label: {
                    Label("Add bookmark at " + playbackTime(player.seconds), systemImage: "bookmark")
                }.buttonStyle(RavenButton(compact: true))
                points(player.log.bookmarks)
            case .history: points(player.log.history)
            case .options:
                Toggle("Skip silence", isOn: Binding(get: { player.skipSilence }, set: player.setSkipSilence))
                    .toggleStyle(.switch)
                Divider()
                HStack {
                    Text("Volume boost")
                    Spacer()
                    Text(player.boost == 0 ? "Off" : "+\(Int(player.boost)) dB").monospacedDigit()
                }
                Slider(value: Binding(get: { player.boost }, set: player.setBoost), in: 0...12, step: 1)
                    .accessibilityLabel("Volume boost")
                Text("Boost quieter recordings. Reduce the boost if the sound distorts.")
                    .font(RavenFont.font(14)).foregroundStyle(RavenColor.icon).fixedSize(horizontal: false, vertical: true)
            }
        }
        .padding(24).frame(width: 474).ravenPresentation()
        .sheet(item: $editing) { BookmarkEditor(point: $0) }
    }

    private var speed: some View {
        VStack(spacing: 18) {
            Text(speedText(player.speed)).font(RavenFont.font(32, .bold)).monospacedDigit()
            HStack(spacing: 14) {
                Button { player.setSpeed(player.speed - 0.05) } label: { Image(systemName: "minus") }
                    .accessibilityLabel("Slower")
                Slider(value: Binding(get: { player.speed }, set: player.setSpeed), in: 0.5...3, step: 0.05)
                    .accessibilityLabel("Playback speed")
                Button { player.setSpeed(player.speed + 0.05) } label: { Image(systemName: "plus") }
                    .accessibilityLabel("Faster")
            }.buttonStyle(RavenButton(compact: true))
            HStack {
                ForEach([0.75, 1, 1.1, 1.2, 1.5, 2], id: \.self) { rate in
                    Button(speedText(rate)) { player.setSpeed(rate) }
                        .buttonStyle(RavenButton(primary: abs(player.speed - rate) < 0.001, compact: true))
                }
            }
        }
    }

    private var chapters: some View {
        let items = data.chapters
        let selected = data.index(track: player.track, seconds: player.seconds)
        return ScrollViewReader { proxy in
            ScrollView {
                LazyVStack(spacing: 0) {
                    ForEach(items.indices, id: \.self) { i in
                        let chapter = items[i]
                        Button {
                            player.start(chapter.track, at: chapter.start)
                            dismiss()
                        } label: {
                            HStack(spacing: 12) {
                                Text("\(i + 1)").monospacedDigit().frame(width: 30)
                                Text(chapter.title).lineLimit(2).multilineTextAlignment(.leading)
                                Spacer()
                                Text(playbackTime(chapter.length)).monospacedDigit().font(RavenFont.font(13))
                            }.padding(.horizontal, 10).frame(minHeight: 50)
                                .background(selected == i ? RavenColor.primary.opacity(0.12) : .clear, in: RoundedRectangle(cornerRadius: 9))
                                .foregroundStyle(selected == i ? RavenColor.primary : RavenColor.title)
                                .contentShape(Rectangle())
                        }.buttonStyle(.plain).id(i)
                    }
                }
            }.frame(height: min(350, CGFloat(items.count) * 52))
                .onAppear { if let selected { proxy.scrollTo(selected, anchor: .center) } }
        }
    }

    @ViewBuilder private var sleep: some View {
        if player.sleepRemaining != nil {
            HStack(spacing: 6) {
                SleepTimeLabel().foregroundStyle(RavenColor.primary)
                Text(player.playing ? "remaining" : "remaining · Paused")
            }
        } else if player.sleepChapter != nil {
            Text("Playback will pause at the end of this chapter.")
        }
        HStack(spacing: 10) {
            ForEach([10, 15, 30, 45, 60], id: \.self) { value in
                Button("\(value) min") { player.sleepAfter(Double(value * 60)); dismiss() }
                    .buttonStyle(RavenButton(compact: true))
            }
        }
        HStack {
            TextField("1–240", text: $customMinutes)
                .textFieldStyle(.roundedBorder).frame(width: 78).monospacedDigit()
                .focused($editingMinutes).onSubmit(startTimer)
                .accessibilityLabel("Custom minutes")
            Stepper("Minutes", value: Binding(
                get: { minutes ?? 1 },
                set: { customMinutes = String($0) }
            ), in: 1...240).labelsHidden()
            Text("minutes")
            Spacer()
            Button("Start timer", action: startTimer)
                .buttonStyle(RavenButton(primary: true, compact: true)).disabled(minutes == nil)
        }
        if minutes == nil {
            Text("Enter a whole number from 1 to 240.").font(RavenFont.font(14)).foregroundStyle(RavenColor.icon)
        }
        Divider()
        Button("End of chapter") { player.sleepAtChapterEnd(); dismiss() }
            .buttonStyle(RavenButton(compact: true))
        if player.sleepChapter != nil || player.sleepRemaining != nil {
            Button("Cancel timer") { player.cancelSleep(); dismiss() }.buttonStyle(RavenButton(compact: true))
        }
    }

    private func startTimer() {
        guard let minutes else { return }
        player.sleepAfter(Double(minutes * 60))
        dismiss()
    }

    @ViewBuilder private func points(_ points: [ListeningPoint]) -> some View {
        if points.isEmpty {
            Text(panel == .bookmarks ? "Save a position to return to it later." : "Listening history will appear here.")
                .foregroundStyle(RavenColor.icon).padding(.vertical, 20)
        } else {
            ScrollView {
                LazyVStack(spacing: 0) {
                    ForEach(points) { point in
                        let index = point.index(in: book)
                        HStack {
                            Button {
                                player.restore(point)
                                dismiss()
                            } label: {
                                VStack(alignment: .leading, spacing: 4) {
                                    Text(point.label.isEmpty ? "Bookmark" : point.label)
                                        .font(RavenFont.font(15, .semibold)).lineLimit(2)
                                    Text(location(point, in: book, data: data))
                                        .foregroundStyle(RavenColor.subTitle).lineLimit(1)
                                    Text(point.date.formatted(date: .abbreviated, time: .shortened))
                                        .foregroundStyle(RavenColor.icon).font(RavenFont.font(13))
                                }.frame(maxWidth: .infinity, alignment: .leading)
                                    .contentShape(Rectangle()).multilineTextAlignment(.leading)
                            }.disabled(index == nil).help("Play from here")
                            if panel == .bookmarks {
                                Button { editing = point } label: { Image(systemName: "pencil").frame(width: 32, height: 36) }
                                    .help("Edit bookmark").accessibilityLabel("Edit bookmark")
                                Button { player.log.remove(point) } label: { Image(systemName: "trash").frame(width: 32, height: 36) }
                                    .help("Delete bookmark").accessibilityLabel("Delete bookmark")
                            }
                        }.buttonStyle(.plain).padding(.vertical, 12).padding(.horizontal, 10)
                            .modifier(PointHighlight(enabled: index != nil))
                        Divider()
                    }
                }
            }.frame(height: min(305, CGFloat(points.count) * 104))
        }
    }
}

private struct PointHighlight: ViewModifier {
    let enabled: Bool
    @State private var hovered = false

    func body(content: Content) -> some View {
        content
            .background(hovered && enabled ? RavenColor.title.opacity(0.08) : .clear, in: RoundedRectangle(cornerRadius: 9))
            .contentShape(Rectangle())
            .onHover { hovered = $0 }
    }
}

struct SleepTimeLabel: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        TimelineView(.periodic(from: .now, by: 1)) { _ in
            Text(playbackTime(ceil(model.player.sleepRemaining ?? 0))).monospacedDigit()
        }
    }
}

private func location(_ point: ListeningPoint, in book: LibraryBook, data: BookInfo) -> String {
    guard let track = point.index(in: book) else { return "Chapter unavailable" }
    let chapter = data.index(track: track, seconds: point.seconds).map { data.chapters[$0] }
    return (chapter?.title ?? book.trackName(track)) + " · " + playbackTime(point.seconds - (chapter?.start ?? 0))
}

struct BookmarkEditor: View {
    @State var point: ListeningPoint
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let player = model.player
        VStack(alignment: .leading, spacing: 16) {
            Text(player.log.bookmarks.contains(where: { $0.id == point.id }) ? "Edit bookmark" : "Add bookmark")
                .font(RavenFont.font(22, .bold))
            if let book = player.book {
                Text(location(point, in: book, data: player.info[book])).lineLimit(2).foregroundStyle(RavenColor.icon)
            }
            TextField("Name or note", text: $point.label).textFieldStyle(.roundedBorder)
            HStack {
                Spacer()
                Button("Cancel") { dismiss() }.buttonStyle(RavenButton()).keyboardShortcut(.cancelAction)
                Button("Save bookmark") {
                    player.log.save(point)
                    dismiss()
                }.buttonStyle(RavenButton(primary: true)).keyboardShortcut(.defaultAction)
            }
        }.padding(24).frame(width: 428).ravenPresentation()
    }
}
#endif
