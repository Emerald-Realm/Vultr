import SwiftUI

private struct RavenPresentation: ViewModifier {
    @AppStorage(PreferenceKey.theme) private var theme = ThemeChoice.system

    func body(content: Content) -> some View {
        content
            .font(RavenFont.font(15))
            .foregroundStyle(RavenColor.title)
            .tint(RavenColor.primary)
            .controlSize(.large)
            .background(RavenColor.modal.ignoresSafeArea())
            .presentationBackground(RavenColor.modal)
            .preferredColorScheme(theme.colorScheme)
    }
}

extension View {
    func ravenPresentation() -> some View { modifier(RavenPresentation()) }
}

struct RavenButton: ButtonStyle {
    var primary = false
    var compact = false
    @Environment(\.isEnabled) private var enabled
    @State private var hovering = false

    func makeBody(configuration: Configuration) -> some View {
        let shape = RoundedRectangle(cornerRadius: 9, style: .continuous)
        configuration.label
            .font(RavenFont.font(compact ? 14 : 15, .semibold))
            .lineLimit(1)
            .foregroundStyle(primary ? .white : RavenColor.title)
            .padding(.horizontal, compact ? 12 : 18)
            .frame(minWidth: compact ? 36 : 100, minHeight: compact ? 34 : 40)
            .background(primary ? RavenColor.primary : RavenColor.bgTertiary, in: shape)
            .overlay(shape.strokeBorder(primary ? Color.clear : RavenColor.borderStrong, lineWidth: 0.8))
            .overlay(shape.fill(configuration.isPressed ? Color.black.opacity(0.16) : hovering ? RavenColor.title.opacity(0.07) : .clear))
            .contentShape(shape)
            .onHover { hovering = $0 }
            .opacity(enabled ? 1 : 0.48)
    }
}

struct SaveSettings: View {
    @Environment(\.dismiss) private var dismiss
    let save: () -> Void

    var body: some View {
        HStack(spacing: 12) {
            Spacer()
            Button("Cancel") { dismiss() }
                .buttonStyle(RavenButton()).keyboardShortcut(.cancelAction)
            Button("Save Settings") {
                save()
                dismiss()
            }
            .buttonStyle(RavenButton(primary: true)).keyboardShortcut(.defaultAction)
        }
        .padding(.top, 4)
    }
}
