import SwiftUI

/// The reader profile: display badge, name, level, listening totals and all badges.
/// Mirrors the Android profile; level and badge rules come from shared Kotlin.
struct ProfileScreen: View {
    @Environment(AppModel.self) private var model
    @AppStorage(PreferenceKey.profileName) private var name = "Reader"
    @AppStorage(PreferenceKey.profileBadge) private var selectedBadgeId = ""
    @State private var inspecting: ListeningSummary.Badge?
    @State private var sharing = false
    private var bookCount: Int { model.books.count }

    private var summary: ListeningSummary {
        SharedCore.listeningProgress(listenedMs: model.player.listenedMs, selectedBadgeId: selectedBadgeId.isEmpty ? nil : selectedBadgeId)
    }

    var body: some View {
        let summary = summary
        Page(title: "Profile") {
            Button { sharing = true } label: { Label("Share", systemImage: "square.and.arrow.up") }
                .buttonStyle(RavenButton(compact: true)).help("Share or save listening statistics")
        } content: {
            VStack(alignment: .leading, spacing: 28) {
                header(summary)
                stats(summary)
                badges(summary)
            }
            .padding(.horizontal, PageLayout.gutter)
            .frame(maxWidth: 900)
            .frame(maxWidth: .infinity)
        }
        .sheet(item: $inspecting) { badge in
            BadgeDetails(position: badge.index, selected: $selectedBadgeId)
        }
        .sheet(isPresented: $sharing) {
            ListeningShareSheet(summary: summary, time: model.player.listenedMs,
                                finished: model.player.marks.values.filter(\.completed).count)
        }
    }

    private func header(_ summary: ListeningSummary) -> some View {
        VStack(spacing: 8) {
            Button { inspecting = summary.displayBadge } label: {
                BadgeImage(badge: summary.displayBadge, size: 126)
            }.buttonStyle(.plain).help("View badges")
            TextField("Reader", text: $name)
                .textFieldStyle(.plain)
                .font(RavenFont.font(21, .semibold))
                .foregroundStyle(RavenColor.title)
                .multilineTextAlignment(.center)
                .accessibilityLabel("Display name")
            Text("Level \(summary.level)").font(RavenFont.font(14, .medium))
            ProgressView(value: summary.milestoneFraction)
                .tint(RavenColor.primary).padding(.top, 4)
                .accessibilityLabel("Progress to next badge")
            Text(summary.isMaxLevel ? "Maximum level reached" : "\(summary.level) of \(summary.nextMilestoneHours) \(summary.nextMilestoneHours == 1 ? "hour" : "hours") to the next badge")
                .font(RavenFont.font(13))
        }
        .foregroundStyle(RavenColor.icon)
        .frame(maxWidth: 320)
        .frame(maxWidth: .infinity)
    }

    private func stats(_ summary: ListeningSummary) -> some View {
        let time = Duration.milliseconds(model.player.listenedMs).formatted(.units(allowed: [.hours, .minutes, .seconds], width: .abbreviated, maximumUnitCount: 2))
        return ViewThatFits(in: .horizontal) {
            HStack(spacing: 14) { statCards(summary, time: time) }
            VStack(spacing: 14) { statCards(summary, time: time) }
        }
    }

    @ViewBuilder
    private func statCards(_ summary: ListeningSummary, time: String) -> some View {
        StatCard(label: "Listening time", value: time)
        StatCard(label: "Books in library", value: "\(bookCount)")
        StatCard(label: "Badges earned", value: "\(summary.badges.filter(\.earned).count) of \(summary.badges.count)")
    }

    private func badges(_ summary: ListeningSummary) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            SectionTitle(text: "Badges", icon: .profile)
            Text("Select a badge to see your progress or choose it for your profile.")
                .font(RavenFont.font(12))
                .foregroundStyle(RavenColor.icon)
                .padding(.horizontal, 4)
                .padding(.bottom, 14)
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 112, maximum: 140), spacing: 16)], spacing: 18) {
                ForEach(summary.badges) { badge in
                    Button {
                        inspecting = badge
                    } label: {
                        VStack(spacing: 6) {
                            BadgeImage(badge: badge, size: 72).accessibilityHidden(true)
                            Text(badge.title)
                                .font(RavenFont.font(12, .medium))
                                .foregroundStyle(badge.earned ? RavenColor.title : RavenColor.icon)
                                .lineLimit(1)
                            Text("\(badge.hours) h")
                                .font(RavenFont.font(12))
                                .foregroundStyle(RavenColor.icon)
                        }
                        .padding(.vertical, 10)
                        .frame(maxWidth: .infinity)
                        .background(
                            RoundedRectangle(cornerRadius: 12, style: .continuous)
                                .fill(badge.id == summary.displayBadge.id && badge.earned ? RavenColor.primaryFaint : .clear)
                        )
                        .contentShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                    }
                    .buttonStyle(.plain)
                    .accessibilityValue(badge.earned ? "Earned" : "Locked")
                    .help("View \(badge.title)")
                }
            }
        }
    }
}

private struct StatCard: View {
    let label: String
    let value: String

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(label).font(RavenFont.font(12)).foregroundStyle(RavenColor.icon)
            Text(value).font(RavenFont.font(24, .semibold)).foregroundStyle(RavenColor.title)
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(RavenColor.bgSecondary))
        .overlay(RoundedRectangle(cornerRadius: 12, style: .continuous).strokeBorder(RavenColor.borderStrong.opacity(0.6), lineWidth: 0.5))
        .accessibilityElement(children: .combine)
    }
}
