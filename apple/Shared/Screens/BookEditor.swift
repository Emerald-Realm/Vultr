#if os(macOS)
import SwiftUI
import UniformTypeIdentifiers

struct BookEditor: View {
    let book: LibraryBook
    @State var draft: BookFields
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var cover = CoverChange.unchanged
    @State private var importing = false
    @State private var lookup: BookLookupKind?
    @State private var problem: String?

    var body: some View {
        VStack(alignment: .leading, spacing: 18) {
            Text("Edit book").font(RavenFont.font(22, .bold))
            HStack(spacing: 24) {
                coverPicker
                Grid(alignment: .leading, verticalSpacing: 14) {
                    GridRow { Text("Title"); TextField("Title", text: $draft.title).labelsHidden() }
                    GridRow { Text("Author"); TextField("Author", text: $draft.author).labelsHidden() }
                    GridRow { Text("Year"); TextField("Year", text: $draft.year).labelsHidden() }
                }.textFieldStyle(.roundedBorder)
            }
            VStack(spacing: 8) {
                HStack {
                    Text("Description").font(RavenFont.font(15, .semibold))
                    Spacer()
                    Button { lookup = .description } label: { Label("Find online", systemImage: "magnifyingglass") }
                        .buttonStyle(RavenButton(compact: true))
                }
                TextEditor(text: $draft.summary).frame(height: 94).padding(8)
                    .accessibilityLabel("Description").scrollContentBackground(.hidden)
                    .background(RavenColor.bgMain, in: RoundedRectangle(cornerRadius: 8))
                    .overlay(RoundedRectangle(cornerRadius: 8).strokeBorder(RavenColor.borderStrong))
            }.padding(.top, 10)
            HStack(spacing: 12) {
                Text("Saved locally in Raven.").foregroundStyle(RavenColor.icon).font(RavenFont.font(14))
                Spacer()
                Button("Cancel") { dismiss() }.buttonStyle(RavenButton()).keyboardShortcut(.cancelAction)
                Button("Save") {
                    do {
                        try model.player.info.save(draft, for: book, cover: cover)
                        dismiss()
                    } catch { problem = "Couldn’t save the cover. Check the available space on your Mac." }
                }.buttonStyle(RavenButton(primary: true)).keyboardShortcut(.defaultAction)
                    .disabled(draft.title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            }
        }
        .padding(24).frame(width: 560).ravenPresentation()
        .sheet(item: $lookup) { kind in
            BookLookupSheet(kind: kind, title: BookLookup.cleanTitle(draft.title), author: draft.author,
                            description: $draft.summary, cover: $cover)
        }
        .fileImporter(isPresented: $importing, allowedContentTypes: [.image]) { result in
            guard case .success(let url) = result else { return }
            do { cover = .replace(try CoverImage(file: url)) }
            catch { problem = "Couldn’t read that image. Try a different cover." }
        }
        .alert("Cover", isPresented: Binding(get: { problem != nil }, set: { if !$0 { problem = nil } })) {
            Button("OK") {}
        } message: { Text(problem ?? "") }
    }

    private var coverPicker: some View {
        VStack(spacing: 10) {
            Group {
                switch cover {
                case .replace(let image):
                    Image(decorative: image.preview, scale: 1).resizable().scaledToFill()
                case .unchanged:
                    BookCover(book: book, grid: true, showTitle: false, plain: true)
                case .original:
                    BookCover(book: book, grid: true, showTitle: false, plain: true, original: true)
                }
            }
            .frame(width: book.isAudio ? 100 : 75, height: 100)
            .clipShape(RoundedRectangle(cornerRadius: 8))
            Menu {
                Button("Choose image…") { importing = true }
                Button("Find online…") { lookup = .cover }
                Divider()
                Button("Restore original") { cover = .original }
            } label: {
                HStack(spacing: 6) {
                    Text("Change cover")
                    Image(systemName: "chevron.down").font(.system(size: 11, weight: .semibold))
                }
                .font(RavenFont.font(14, .semibold)).foregroundStyle(RavenColor.primary)
                .frame(minHeight: 30).contentShape(Rectangle())
            }.menuStyle(.button).buttonStyle(.plain).menuIndicator(.hidden).fixedSize()
        }
    }
}

private struct BookLookupSheet: View {
    let kind: BookLookupKind
    @State var title: String
    @State var author: String
    @Binding var description: String
    @Binding var cover: CoverChange
    @Environment(\.dismiss) private var dismiss
    @State private var request: UUID?
    @State private var results = [BookSuggestion]()
    @State private var index = 0
    @State private var preview: CoverImage?
    @State private var loading = false
    @State private var message: String?
    private let service = BookLookup()

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            Text("Find a \(kind.rawValue)").font(RavenFont.font(22, .bold))
            Text("Search sends the title and author below to Google Books and Open Library.")
                .font(RavenFont.font(14)).foregroundStyle(RavenColor.icon).fixedSize(horizontal: false, vertical: true)
            HStack {
                TextField("Title", text: $title).disabled(loading)
                TextField("Author", text: $author).disabled(loading)
                Button("Search") { request = UUID() }
                    .buttonStyle(RavenButton(primary: true, compact: true)).keyboardShortcut(.defaultAction)
                    .disabled(loading || BookLookup.cleanTitle(title).isEmpty)
            }.textFieldStyle(.roundedBorder)
            if loading {
                ProgressView("Searching…").controlSize(.small).frame(maxWidth: .infinity, minHeight: 96)
            } else if results.indices.contains(index) {
                suggestion(results[index])
            } else if let message {
                Text(message).foregroundStyle(RavenColor.icon)
            }
            HStack(spacing: 12) {
                if results.count > 1 {
                    Button("Try another") {
                        preview = nil
                        message = nil
                        index = (index + 1) % results.count
                    }.buttonStyle(RavenButton(compact: true))
                }
                Spacer()
                Button("Cancel") { dismiss() }.buttonStyle(RavenButton()).keyboardShortcut(.cancelAction)
                if results.indices.contains(index) {
                    Button("Use \(kind.rawValue)") {
                        switch results[index].value {
                        case .text(let text): description = text
                        case .image: if let preview { cover = .replace(preview) }
                        }
                        dismiss()
                    }.buttonStyle(RavenButton(primary: true)).disabled(kind == .cover && preview == nil)
                }
            }
        }
        .padding(24).frame(width: 520).ravenPresentation()
        .onChange(of: [title, author]) {
            results = []
            preview = nil
            message = nil
        }
        .task(id: request) {
            guard request != nil else { return }
            results = []
            index = 0
            preview = nil
            message = nil
            loading = true
            defer { loading = false }
            do {
                results = try await service.find(kind, title: title, author: author)
                if results.isEmpty { message = "No matches found. Try a shorter title or leave the author blank." }
            } catch { message = "Couldn’t reach the book services. Check your connection and try again." }
        }
    }

    private func suggestion(_ item: BookSuggestion) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text(item.source).foregroundStyle(RavenColor.primary)
                Spacer()
                Text("\(index + 1) of \(results.count)").foregroundStyle(RavenColor.icon)
            }.font(RavenFont.font(13, .medium))
            Text(item.title).font(RavenFont.font(16, .semibold)).lineLimit(1)
            switch item.value {
            case .text(let text):
                ScrollView {
                    Text(text).lineSpacing(4).frame(maxWidth: .infinity, alignment: .leading).textSelection(.enabled)
                }.frame(height: 146).id(index)
            case .image(let url):
                Group {
                    if let preview { Image(decorative: preview.preview, scale: 1).resizable().scaledToFit() }
                    else if let message { Text(message).foregroundStyle(RavenColor.icon) }
                    else { ProgressView().controlSize(.small) }
                }
                .frame(maxWidth: .infinity).frame(height: 146)
                .task(id: url) {
                    do {
                        let image = try CoverImage(data: await service.fetch(url))
                        if !Task.isCancelled { preview = image }
                    } catch {
                        if !Task.isCancelled { message = "This cover is unavailable." }
                    }
                }
            }
        }.padding(14).background(RavenColor.bgMain, in: RoundedRectangle(cornerRadius: 10))
    }
}
#endif
