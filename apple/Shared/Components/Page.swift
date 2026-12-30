import SwiftUI

/// Keep the title and page actions visible while scrolling.
/// The window title bar stays transparent, so it shares the page colour instead of a grey band.
struct Page<Trailing: View, Content: View>: View {
    let title: String
    var subtitle: String?
    @ViewBuilder var trailing: () -> Trailing
    @ViewBuilder var content: () -> Content

    var body: some View {
        VStack(spacing: 0) {
            HStack(alignment: .center) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(title)
                        .font(RavenFont.font(26, .bold))
                        .foregroundStyle(RavenColor.title)
                        .accessibilityAddTraits(.isHeader)
                    if let subtitle {
                        Text(subtitle).font(RavenFont.font(13)).foregroundStyle(RavenColor.icon)
                    }
                }
                Spacer(minLength: 12)
                trailing()
            }
            .padding(.horizontal, PageLayout.gutter)
            .padding(.vertical, 16)
            Divider()
            GeometryReader { area in
                ScrollView {
                    content()
                        .frame(maxWidth: .infinity, minHeight: max(0, area.size.height - 48), alignment: .topLeading)
                        .padding(.vertical, 24)
                }
                .scrollContentBackground(.hidden)
            }
        }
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
            if let icon { MageIconView(icon: icon, active: true, size: 17).foregroundStyle(RavenColor.primary) }
            Text(text).font(RavenFont.font(15, .semibold)).foregroundStyle(RavenColor.subTitle)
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

/// The add-books action, for folders and single files, placed on the right of a page's title row.
struct AddFolderButton: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        Button {
            model.isImportingFolder = true
        } label: {
            ViewThatFits {
                Label("Add books", systemImage: "plus").fixedSize()
                Image(systemName: "plus")
            }
        }
        .buttonStyle(RavenButton(primary: true))
        .help("Add folders or files (⌘O)")
        .accessibilityLabel("Add books")
    }
}
