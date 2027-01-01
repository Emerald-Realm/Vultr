import SwiftUI

private struct OpenPanel: Identifiable {
    let id: Namespace.ID
    let label: String
    let anchor: Anchor<CGRect>
    let edge: HorizontalEdge
    let content: AnyView
    let close: () -> Void
}

private struct OpenPanels: SwiftUI.PreferenceKey {
    static var defaultValue: [OpenPanel] { [] }
    static func reduce(value: inout [OpenPanel], nextValue: () -> [OpenPanel]) { value += nextValue() }
}

/// A panel under the view that opens it. Native menus and popovers are windows of their own and
/// can stand outside Raven's window. This one is drawn inside it, by `panelHost()`.
private struct InWindowPanel<Panel: View>: ViewModifier {
    let label: String
    let edge: HorizontalEdge
    @Binding var isOpen: Bool
    @ViewBuilder let panel: () -> Panel
    @Namespace private var id
    @Environment(\.isEnabled) private var enabled

    func body(content: Content) -> some View {
        content
            .anchorPreference(key: OpenPanels.self, value: .bounds) { anchor in
                guard isOpen else { return [] }
                return [OpenPanel(id: id, label: label, anchor: anchor, edge: edge, content: AnyView(panel())) { isOpen = false }]
            }
            // The page behind another page stays alive but disabled.
            .onChange(of: enabled) { _, enabled in if !enabled { isOpen = false } }
    }
}

extension View {
    /// The panel lines up with the given edge of this view.
    func inWindowPanel<Panel: View>(_ label: String, edge: HorizontalEdge = .trailing, isOpen: Binding<Bool>,
                                    @ViewBuilder content: @escaping () -> Panel) -> some View {
        modifier(InWindowPanel(label: label, edge: edge, isOpen: isOpen, panel: content))
    }

    /// Draws the open panels of this window or sheet.
    func panelHost() -> some View { modifier(PanelHost()) }
}

private struct PanelHost: ViewModifier {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var front = FrontPanel()

    func body(content: Content) -> some View {
        content.environment(\.frontPanel, front).overlayPreferenceValue(OpenPanels.self) { panels in
            GeometryReader { window in
                // A second button for Escape would take the key away from the Cancel button for good.
                if let last = panels.last, !front.hasCancelButton {
                    Button("Close", action: last.close).keyboardShortcut(.cancelAction)
                        .opacity(0).accessibilityHidden(true)
                }
                ForEach(panels) { panel in
                    ZStack {
                        Button(action: panel.close) { Color.black.opacity(0.001) }.buttonStyle(.plain).accessibilityHidden(true)
                        PanelPlacement(anchor: window[panel.anchor], edge: panel.edge) { frame(panel) }
                    }
                    .transition(reduceMotion ? .opacity : .opacity.combined(with: .offset(y: -6)))
                }
            }
            .animation(.easeOut(duration: 0.14), value: panels.map(\.id))
            .onChange(of: panels.last?.id) { front.close = panels.last?.close }
        }
    }

    private func frame(_ panel: OpenPanel) -> some View {
        let shape = RoundedRectangle(cornerRadius: 14, style: .continuous)
        return ViewThatFits(in: .vertical) {
            panel.content
            ScrollView { panel.content }
        }
        .ravenPanelStyle()
        .background(RavenColor.modal, in: shape)
        .clipShape(shape)
        .overlay(shape.strokeBorder(RavenColor.borderStrong, lineWidth: 0.8))
        .shadow(color: .black.opacity(0.22), radius: 18, y: 8)
        .accessibilityElement(children: .contain)
        .accessibilityLabel(panel.label)
        .accessibilityAddTraits(.isModal)
        .accessibilityAction(.escape, panel.close)
    }
}

/// Puts the panel below its button, or above it when there is more room, always inside the window.
struct PanelPlacement: Layout {
    let anchor: CGRect
    var edge = HorizontalEdge.trailing
    private static let margin: CGFloat = 12
    private static let gap: CGFloat = 6

    static func frame(for size: CGSize, anchor: CGRect, edge: HorizontalEdge = .trailing, in window: CGRect) -> CGRect {
        let room = window.insetBy(dx: margin, dy: margin)
        let below = room.maxY - anchor.maxY - gap, above = anchor.minY - gap - room.minY
        let down = size.height <= below || below >= above
        let width = min(size.width, room.width), height = min(size.height, max(down ? below : above, min(160, room.height)))
        let side = edge == .leading ? anchor.minX : anchor.maxX - width
        let x = min(max(room.minX, side), room.maxX - width)
        let y = down ? anchor.maxY + gap : anchor.minY - gap - height
        return CGRect(x: x, y: min(max(room.minY, y), room.maxY - height), width: width, height: height)
    }

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout Void) -> CGSize {
        proposal.replacingUnspecifiedDimensions()
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout Void) {
        for panel in subviews {
            let wanted = panel.sizeThatFits(ProposedViewSize(width: bounds.width - 2 * Self.margin, height: nil))
            let frame = Self.frame(for: wanted, anchor: anchor.offsetBy(dx: bounds.minX, dy: bounds.minY), edge: edge, in: bounds)
            panel.place(at: frame.origin, proposal: ProposedViewSize(frame.size))
        }
    }
}

private extension View {
    func ravenPanelStyle() -> some View {
        font(RavenFont.font(15)).foregroundStyle(RavenColor.title).tint(RavenColor.primary)
    }
}

/// A button that opens a list of actions or choices inside the window.
struct PanelMenu<Label: View, Rows: View>: View {
    let name: String
    @ViewBuilder let rows: () -> Rows
    @ViewBuilder let label: (_ open: Bool) -> Label
    @State private var isOpen = false

    var body: some View {
        Button { isOpen.toggle() } label: { label(isOpen).contentShape(Rectangle()) }
            .buttonStyle(.plain)
            .accessibilityLabel(name)
            .inWindowPanel(name, isOpen: $isOpen) {
                VStack(alignment: .leading, spacing: 2, content: rows)
                    .fixedSize(horizontal: true, vertical: false)
                    .padding(6)
                    .environment(\.closePanel, ClosePanel { isOpen = false })
            }
    }
}

struct PanelRow: View {
    let title: String
    var symbol: String?
    var selected: Bool?
    var role: ButtonRole?
    let action: () -> Void
    @Environment(\.closePanel) private var close
    @State private var hovering = false

    var body: some View {
        Button(role: role) {
            action()
            close?.run()
        } label: {
            HStack(spacing: 10) {
                if let selected {
                    Image(systemName: "checkmark").font(.system(size: 12, weight: .semibold))
                        .foregroundStyle(RavenColor.primary).opacity(selected ? 1 : 0).frame(width: 14)
                }
                if let symbol { Image(systemName: symbol).font(.system(size: 13, weight: .medium)).frame(width: 18) }
                Text(title).lineLimit(1)
                Spacer(minLength: 24)
            }
            .font(RavenFont.font(14, selected == true ? .semibold : .medium))
            .foregroundStyle(role == .destructive ? .red : RavenColor.title)
            .padding(.horizontal, 10).frame(minWidth: 190, minHeight: 34)
            .background(hovering ? RavenColor.bgTertiary : .clear, in: RoundedRectangle(cornerRadius: 8))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .onHover { hovering = $0 }
        .accessibilityAddTraits(selected == true ? .isSelected : [])
    }
}

struct ClosePanel {
    let run: () -> Void
}

extension EnvironmentValues {
    /// Set inside a `PanelMenu`, so that its rows can close it.
    @Entry var closePanel: ClosePanel?
    @Entry fileprivate var frontPanel: FrontPanel?
}

/// An object, because SwiftUI keeps the first action of a button for its keyboard shortcut. That
/// action must still find the panel that opened later.
private final class FrontPanel {
    var close: (() -> Void)?
    var hasCancelButton = false
}

/// Escape presses this button. An open panel closes first.
struct CancelButton: View {
    let action: () -> Void
    @Environment(\.frontPanel) private var frontPanel

    var body: some View {
        Button("Cancel") { if let close = frontPanel?.close { close() } else { action() } }
            .buttonStyle(RavenButton()).keyboardShortcut(.cancelAction)
            .onAppear { frontPanel?.hasCancelButton = true }
    }
}

/// Choices side by side, as wide as their container.
struct ChipRow<Value: Hashable>: View {
    let label: String
    let options: [(title: String, value: Value)]
    @Binding var selection: Value

    var body: some View {
        HStack(spacing: 4) {
            ForEach(options, id: \.value) { option in
                Chip(title: option.title, active: option.value == selection) { selection = option.value }
            }
        }
        .accessibilityElement(children: .contain).accessibilityLabel(label)
    }
}

/// A choice that fills its share of the row.
struct Chip: View {
    let title: String
    let active: Bool
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            Text(title).lineLimit(1)
                .font(RavenFont.font(13, active ? .semibold : .medium))
                .foregroundStyle(active ? .white : RavenColor.subTitle)
                .padding(.horizontal, 4).frame(maxWidth: .infinity, minHeight: 32)
                .background(active ? RavenColor.primary : RavenColor.bgTertiary, in: RoundedRectangle(cornerRadius: 8))
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(active ? .isSelected : [])
    }
}
