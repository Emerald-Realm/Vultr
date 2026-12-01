import SwiftUI

/// A scrolling page with a large title in the content, like the App Store and Music apps.
/// The window title bar stays transparent, so it shares the page colour instead of a grey band.
struct Page<Trailing: View, Content: View>: View {
    let title: String
    var subtitle: String?
    @ViewBuilder var trailing: () -> Trailing
    @ViewBuilder var content: () -> Content

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                HStack(alignment: .center) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text(title)
                            .font(RavenFont.font(28, .bold))
                            .foregroundStyle(RavenColor.title)
                            .accessibilityAddTraits(.isHeader)
                        if let subtitle {
                            Text(subtitle).font(RavenFont.font(13)).foregroundStyle(RavenColor.caption)
                        }
                    }
                    Spacer(minLength: 12)
                    trailing()
                }
                .padding(.horizontal, Page.gutter)
                .padding(.top, 6)
                .padding(.bottom, 18)
                content()
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.bottom, 90)
        }
        .scrollContentBackground(.hidden)
    }
}

extension Page where Trailing == EmptyView {
    init(title: String, subtitle: String? = nil, @ViewBuilder content: @escaping () -> Content) {
        self.init(title: title, subtitle: subtitle, trailing: { EmptyView() }, content: content)
    }
}

enum PageLayout {
    static let gutter: CGFloat = 28
}

extension Page {
    static var gutter: CGFloat { PageLayout.gutter }
}

/// A grouped block of rows, styled like Raven's Android settings sections.
struct Card<Content: View>: View {
    @ViewBuilder var content: () -> Content

    var body: some View {
        VStack(spacing: 0) { content() }
            .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(RavenColor.bgSecondary))
            .overlay(RoundedRectangle(cornerRadius: 12, style: .continuous).strokeBorder(RavenColor.borderStrong.opacity(0.6), lineWidth: 0.5))
    }
}

struct SectionTitle: View {
    let text: String
    var icon: MageIcon?

    var body: some View {
        HStack(spacing: 6) {
            if let icon { MageIconView(icon: icon, active: true, size: 14).foregroundStyle(RavenColor.primary) }
            Text(text).font(RavenFont.font(13, .semibold)).foregroundStyle(RavenColor.subTitle)
        }
        .padding(.horizontal, 4)
        .padding(.bottom, 8)
        .accessibilityAddTraits(.isHeader)
    }
}

/// Hides the window toolbar's own background (macOS 15 and later) so the page colour runs
/// up to the top edge. Scrolled content still gets the system's soft edge under the toolbar.
struct TransparentTitleBar: ViewModifier {
    func body(content: Content) -> some View {
        #if os(macOS)
        if #available(macOS 15.0, *) {
            content.toolbarBackgroundVisibility(.hidden, for: .windowToolbar)
        } else {
            content
        }
        #else
        content
        #endif
    }
}

/// The add-folder action, placed on the right of a page's title row.
struct AddFolderButton: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        Button {
            model.isImportingFolder = true
        } label: {
            Image(systemName: "plus")
                .font(.system(size: 15, weight: .semibold))
                .foregroundStyle(RavenColor.title)
                .frame(width: 34, height: 34)
                .background(Circle().fill(RavenColor.bgStyle))
                .contentShape(Circle())
        }
        .buttonStyle(.plain)
        .help("Add book folder (⌘O)")
        .accessibilityLabel("Add book folder")
    }
}
