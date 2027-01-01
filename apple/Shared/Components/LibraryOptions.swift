import SwiftUI

/// Sort and View, side by side. Each opens a panel inside the window.
struct LibraryControls: View {
    private var choice = LayoutChoice()
    @AppStorage(PreferenceKey.sort) private var sort = LibrarySort.title
    @AppStorage(PreferenceKey.sortReversed) private var reversed = false
    @State private var sorting = false
    @State private var viewing = false

    var body: some View {
        HStack(spacing: 8) {
            Button { sorting.toggle() } label: { ControlIcon(symbol: "arrow.up.arrow.down", active: sorting) }
                .help("Sort").accessibilityLabel("Sort")
                .accessibilityValue("\(sort.rawValue), \(sort.direction(reversed: reversed))")
                .inWindowPanel("Sort", isOpen: $sorting) { SortPanel(sort: $sort, reversed: $reversed) }
            Button { viewing.toggle() } label: { ControlIcon(symbol: "square.grid.2x2", active: viewing) }
                .help("Layout and columns").accessibilityLabel("Layout and columns")
                .accessibilityValue(choice.value.wrappedValue.label)
                .inWindowPanel("Layout and columns", isOpen: $viewing) {
                    LayoutChoices(layout: choice.value, columns: choice.$columns).padding(18).frame(maxWidth: 430)
                }
        }.buttonStyle(.plain)
    }
}

private struct ControlIcon: View {
    let symbol: String
    let active: Bool
    @State private var hovering = false

    var body: some View {
        Image(systemName: symbol)
            .font(.system(size: 16, weight: .semibold))
            .foregroundStyle(active || hovering ? RavenColor.primary : RavenColor.title)
            .frame(width: 40, height: 38)
            .background(active || hovering ? RavenColor.bgTertiary : RavenColor.bgStyle, in: RoundedRectangle(cornerRadius: 10))
            .contentShape(Rectangle())
            .onHover { hovering = $0 }
    }
}

private struct SortPanel: View {
    @Binding var sort: LibrarySort
    @Binding var reversed: Bool

    var body: some View {
        VStack(alignment: .leading, spacing: 2) {
            ForEach(LibrarySort.choices, id: \.self) { option in
                PanelRow(title: option.rawValue, selected: sort == option) {
                    if sort != option { reversed = false }
                    sort = option
                }
            }
            Divider().padding(.vertical, 6)
            ChipRow(label: "Order", options: [false, true].map { (sort.direction(reversed: $0), $0) }, selection: $reversed)
                .padding(.horizontal, 4).padding(.bottom, 4)
        }.padding(8).frame(width: 264)
    }
}

/// The layouts with a small picture of each, and the number of columns.
private struct LayoutChoices: View {
    @Binding var layout: LibraryLayout
    @Binding var columns: Int

    var body: some View {
        VStack(alignment: .leading, spacing: 18) {
            LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 12), count: 3), spacing: 16) {
                ForEach(LibraryLayout.allCases) { option in
                    let selected = layout == option
                    Button { layout = option } label: {
                        VStack(spacing: 8) {
                            LayoutPreview(option: option)
                                .frame(height: 94)
                                .background(selected ? RavenColor.primary.opacity(0.1) : RavenColor.bgMain)
                                .clipShape(RoundedRectangle(cornerRadius: 10))
                                .overlay(RoundedRectangle(cornerRadius: 10).strokeBorder(selected ? RavenColor.primary : RavenColor.borderStrong, lineWidth: selected ? 2 : 1))
                            Text(option.label).font(RavenFont.font(14, selected ? .semibold : .medium))
                                .foregroundStyle(selected ? RavenColor.primary : RavenColor.subTitle)
                                .lineLimit(1).minimumScaleFactor(0.7)
                        }
                    }.buttonStyle(.plain).accessibilityAddTraits(selected ? .isSelected : [])
                }
            }
            VStack(alignment: .leading, spacing: 8) {
                HStack {
                    Text("Columns").font(RavenFont.font(14, .medium)).foregroundStyle(RavenColor.subTitle)
                    Spacer()
                    if layout == .list { Text("One book per row").font(RavenFont.font(13)).foregroundStyle(RavenColor.icon) }
                }
                ChipRow(label: "Columns", options: [("Auto", 0)] + (1...8).map { (String($0), $0) }, selection: $columns)
                    .disabled(layout == .list).opacity(layout == .list ? 0.4 : 1)
            }
        }
    }
}

struct LayoutPicker: View {
    private var choice = LayoutChoice()
    @State private var draft: LibraryLayout?
    @State private var columns: Int?

    var body: some View {
        VStack(alignment: .leading, spacing: 20) {
            Text("Layout").font(RavenFont.font(22, .semibold))
            LayoutChoices(layout: Binding(get: { draft ?? choice.value.wrappedValue }, set: { draft = $0 }),
                          columns: Binding(get: { columns ?? choice.columns }, set: { columns = $0 }))
            SaveSettings {
                if let draft { choice.value.wrappedValue = draft }
                if let columns { choice.columns = columns }
            }
        }.padding(24).frame(idealWidth: 490).ravenPresentation()
    }
}

private struct LayoutPreview: View {
    let option: LibraryLayout
    private var artwork = ArtworkChoice()

    init(option: LibraryLayout) { self.option = option }

    var body: some View {
        VStack(spacing: 5) {
            ForEach(0..<(option == .list ? 3 : 2), id: \.self) { _ in
                HStack(spacing: 6) {
                    ForEach(0..<(option == .list ? 1 : 3), id: \.self) { index in
                        VStack(alignment: .leading, spacing: 3) {
                            RoundedRectangle(cornerRadius: 3).fill(RavenColor.primary.opacity(0.8 - Double(index) * 0.18))
                                .overlay { if artwork.style == .spine { BookSpine().clipShape(RoundedRectangle(cornerRadius: 3)) } }
                            if option == .standard || option == .card {
                                Capsule().fill(RavenColor.icon.opacity(0.6)).frame(height: 2)
                            }
                        }
                        .padding(option == .card ? 4 : 0)
                        .background(option == .card ? RavenColor.borderStrong.opacity(0.65) : .clear, in: RoundedRectangle(cornerRadius: 4))
                        .frame(width: option == .list ? 19 : nil)
                    }
                    if option == .list {
                        VStack(alignment: .leading, spacing: 4) {
                            Capsule().fill(RavenColor.icon.opacity(0.7)).frame(height: 3)
                            Capsule().fill(RavenColor.icon.opacity(0.35)).frame(width: 32, height: 2)
                        }
                    }
                }
                if option.shelf { ShelfLedge(wood: option == .wood).frame(height: 5) }
            }
        }.padding(12).background { if option == .wood { WoodTexture() } }
    }
}

struct ShelfLedge: View {
    let wood: Bool
    var body: some View {
        Group {
            if wood { WoodTexture(surface: .ledge) }
            else { Rectangle().fill(RavenColor.borderStrong.gradient) }
        }
        .shadow(color: .black.opacity(0.2), radius: 3, y: 3)
    }
}

struct WoodTexture: View {
    enum Surface { case top, back, ledge, left, right }
    var surface: Surface = .back

    // Same normalized texture regions as Android's WoodPanel.
    private static let panels: [Surface: CGImage] = {
        guard let url = RavenResources.bundle.url(forResource: "Shelf", withExtension: "png"),
              let source = CGImageSourceCreateWithURL(url as CFURL, nil),
              let image = CGImageSourceCreateImageAtIndex(source, 0, nil) else { return [:] }
        let w = CGFloat(image.width), h = CGFloat(image.height)
        func crop(_ x: CGFloat, _ y: CGFloat, _ width: CGFloat, _ height: CGFloat) -> CGImage? {
            image.cropping(to: CGRect(x: floor(w * x), y: floor(h * y), width: floor(w * width), height: floor(h * height)))
        }
        return [Surface.top: crop(0.021, 0.001, 0.958, 0.014),
                .back: crop(0.04, 0.021, 0.92, 0.03),
                .ledge: crop(0.021, 0.339, 0.958, 0.025),
                .left: crop(0.002, 0.065, 0.014, 0.25),
                .right: crop(0.984, 0.065, 0.014, 0.25)].compactMapValues { $0 }
    }()

    var body: some View {
        if let image = Self.panels[surface] {
            let colors: [Color] = surface == .back
                ? [.black.opacity(0.2), .clear, .black.opacity(0.1)]
                : [.white.opacity(0.18), .clear, .black.opacity(0.2)]
            Image(decorative: image, scale: 1).resizable()
                .overlay(LinearGradient(colors: colors, startPoint: .top, endPoint: .bottom))
                .overlay {
                    if surface != .top, let left = Self.panels[.left], let right = Self.panels[.right] {
                        HStack(spacing: 0) {
                            Image(decorative: left, scale: 1).resizable().frame(width: 8)
                            Spacer(minLength: 0)
                            Image(decorative: right, scale: 1).resizable().frame(width: 8)
                        }
                    }
                }
                .allowsHitTesting(false)
                .accessibilityHidden(true)
        }
    }
}

struct ArtworkPicker: View {
    private var choice = ArtworkChoice()
    @State private var draft: ArtworkStyle?
    @State private var rotate: Bool?

    var body: some View {
        VStack(alignment: .leading, spacing: 20) {
            Text("Artwork").font(RavenFont.font(22, .semibold))
            HStack(spacing: 12) {
                ForEach(ArtworkStyle.allCases) { style in
                    let active = (draft ?? choice.style) == style
                    Button { draft = style } label: {
                        VStack(spacing: 8) {
                            ArtworkFrame(style: style) {
                                LinearGradient(colors: [RavenColor.primary, BadgeImage.accent(0)], startPoint: .topLeading, endPoint: .bottomTrailing)
                            }
                            .frame(width: 84, height: 84)
                            .frame(maxWidth: .infinity, minHeight: 116)
                            .background(active ? RavenColor.primaryFaint : RavenColor.bgMain, in: RoundedRectangle(cornerRadius: 10))
                            .overlay(RoundedRectangle(cornerRadius: 10).strokeBorder(active ? RavenColor.primary : RavenColor.borderStrong, lineWidth: active ? 2 : 1))
                            Text(style.label).font(RavenFont.font(14, .medium)).foregroundStyle(active ? RavenColor.primary : RavenColor.subTitle)
                        }.contentShape(Rectangle())
                    }.buttonStyle(.plain).accessibilityAddTraits(active ? .isSelected : [])
                }
            }
            if (draft ?? choice.style) == .disc {
                Toggle(isOn: Binding(get: { rotate ?? choice.rotate }, set: { rotate = $0 })) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Rotate while playing").font(RavenFont.font(15))
                        Text("The disc spins in the player and stops on pause").font(RavenFont.font(13)).foregroundStyle(RavenColor.icon)
                    }.frame(maxWidth: .infinity, alignment: .leading)
                }.toggleStyle(.switch)
            }
            SaveSettings {
                if let draft { choice.style = draft }
                if let rotate { choice.rotate = rotate }
            }
        }.padding(24).frame(idealWidth: 470).ravenPresentation()
    }
}

struct ImportOptions: View {
    @Environment(\.dismiss) private var dismiss
    @AppStorage(PreferenceKey.formats) private var mask = ImportFormat.all
    var body: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text("Book import").font(RavenFont.font(21, .semibold))
            Text("File types").foregroundStyle(RavenColor.icon)
            ForEach(ImportFormat.allCases, id: \.self) { format in
                HStack {
                    Text(format.rawValue)
                    Spacer()
                    Toggle(format.rawValue, isOn: Binding(get: { mask & format.bit != 0 }, set: {
                        mask = $0 ? mask | format.bit : mask & ~format.bit
                    })).toggleStyle(.switch).labelsHidden()
                }
            }
            Button("Done") { dismiss() }.buttonStyle(RavenButton(primary: true)).keyboardShortcut(.defaultAction).frame(maxWidth: .infinity, alignment: .trailing)
        }
        .padding(24).frame(idealWidth: 400).ravenPresentation()
    }
}

struct AppearancePicker: View {
    @Binding var theme: ThemeChoice
    @Binding var mode: InterfaceMode
    let choosingTheme: Bool
    @State private var draftTheme: ThemeChoice?
    @State private var draftMode: InterfaceMode?

    var body: some View {
        VStack(alignment: .leading, spacing: 20) {
            Text(choosingTheme ? "Theme" : "Mode").font(RavenFont.font(21, .semibold))
            if choosingTheme {
                HStack(spacing: 12) {
                    ForEach(ThemeChoice.allCases) { item in
                        let active = (draftTheme ?? theme) == item
                        Button { draftTheme = item } label: {
                            VStack(spacing: 8) {
                                MageIconView(icon: .themeBird, active: true, size: 66)
                                    .foregroundStyle(item == .dark ? RavenColor.title : RavenColor.primary)
                                    .overlay {
                                        if item == .system {
                                            MageIconView(icon: .themeBird, active: true, size: 66)
                                                .foregroundStyle(RavenColor.caption)
                                                .mask(alignment: .trailing) { Rectangle().frame(width: 38) }
                                        }
                                    }
                                    .offset(x: 5)
                                    .frame(maxWidth: .infinity, minHeight: 100)
                                    .background(active ? RavenColor.primaryFaint : RavenColor.bgMain, in: RoundedRectangle(cornerRadius: 8))
                                    .overlay(RoundedRectangle(cornerRadius: 8).strokeBorder(active ? RavenColor.primary : RavenColor.borderStrong, lineWidth: active ? 2 : 1))
                                Text(item.label).font(RavenFont.font(14, .medium)).foregroundStyle(active ? RavenColor.primary : RavenColor.subTitle)
                            }
                        }.buttonStyle(.plain).accessibilityAddTraits(active ? .isSelected : [])
                    }
                }
            } else {
                VStack(spacing: 10) {
                    ForEach(InterfaceMode.allCases, id: \.self) { item in
                        let active = (draftMode ?? mode) == item
                        Button { draftMode = item } label: {
                            HStack(spacing: 12) {
                                MageIconView(icon: item == .minimal ? .appearance : .gem, active: true, size: 22)
                                Text(item.rawValue).font(RavenFont.font(16, .medium))
                                Spacer()
                                Image(systemName: active ? "largecircle.fill.circle" : "circle")
                            }
                            .foregroundStyle(active ? RavenColor.primary : RavenColor.subTitle)
                            .frame(minHeight: 48).padding(.horizontal, 14)
                            .background(active ? RavenColor.primary.opacity(0.1) : RavenColor.bgMain, in: RoundedRectangle(cornerRadius: 10))
                            .contentShape(Rectangle())
                        }.buttonStyle(.plain).accessibilityAddTraits(active ? .isSelected : [])
                    }
                }
            }
            SaveSettings {
                if let draftTheme { theme = draftTheme }
                if let draftMode { mode = draftMode }
            }
        }.padding(26).frame(idealWidth: 458).ravenPresentation()
    }
}
