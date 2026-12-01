import SwiftUI

/// The reader profile: display badge, name, level, listening totals and all badges.
/// Mirrors the Android profile; level and badge rules come from shared Kotlin.
struct ProfileScreen: View {
    @Environment(AppModel.self) private var model
    @AppStorage(PreferenceKey.profileName) private var name = "Reader"
    @AppStorage(PreferenceKey.profileBadge) private var selectedBadgeId = ""
    @State private var bookCount = 0

    private var summary: ListeningSummary {
        SharedCore.listeningProgress(listenedMs: model.listenedMs, selectedBadgeId: selectedBadgeId.isEmpty ? nil : selectedBadgeId)
    }

    var body: some View {
        let summary = summary
        Page(title: "Profile") {
            VStack(alignment: .leading, spacing: 28) {
                header(summary)
                stats(summary)
                badges(summary)
            }
            .padding(.horizontal, PageLayout.gutter)
            .frame(maxWidth: 900, alignment: .leading)
        }
        .task(id: model.folders) {
            let folders = model.folders
            bookCount = await Task.detached { LibraryBook.scan(folders).count }.value
        }
    }

    private func header(_ summary: ListeningSummary) -> some View {
        HStack(alignment: .center, spacing: 22) {
            BadgeImage(badge: summary.displayBadge, size: 104)
            VStack(alignment: .leading, spacing: 8) {
                TextField("Your name", text: $name)
                    .textFieldStyle(.plain)
                    .font(RavenFont.font(24, .semibold))
                    .foregroundStyle(RavenColor.title)
                    .frame(maxWidth: 320)
                    .accessibilityLabel("Display name")
                Text(summary.displayBadge.earned ? summary.displayBadge.title : "Your listening journey starts here")
                    .font(RavenFont.font(14, .medium))
                    .foregroundStyle(summary.displayBadge.earned ? BadgeImage.color(summary.displayBadge) : RavenColor.caption)
                Text("Lvl \(summary.level) Reader")
                    .font(RavenFont.font(12))
                    .foregroundStyle(RavenColor.caption)
                VStack(alignment: .leading, spacing: 4) {
                    ProgressView(value: summary.milestoneFraction)
                        .tint(RavenColor.primary)
                        .frame(maxWidth: 320)
                    Text(summary.isMaxLevel ? "Maximum level reached" : "\(summary.level) of \(summary.nextMilestoneHours) \(summary.nextMilestoneHours == 1 ? "hour" : "hours") to the next badge")
                        .font(RavenFont.font(11))
                        .foregroundStyle(RavenColor.caption)
                }
            }
        }
    }

    private func stats(_ summary: ListeningSummary) -> some View {
        let hours = Double(model.listenedMs) / 3_600_000
        return ViewThatFits(in: .horizontal) {
            HStack(spacing: 14) { statCards(summary, hours: hours) }
            VStack(spacing: 14) { statCards(summary, hours: hours) }
        }
    }

    @ViewBuilder
    private func statCards(_ summary: ListeningSummary, hours: Double) -> some View {
        StatCard(label: "Hours Listened", value: hours.formatted(.number.precision(.fractionLength(0...1))))
        StatCard(label: "Books in Library", value: "\(bookCount)")
        StatCard(label: "Badges Earned", value: "\(summary.badges.filter(\.earned).count) of \(summary.badges.count)")
    }

    private func badges(_ summary: ListeningSummary) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            SectionTitle(text: "Badges", icon: .profile)
            Text("Earn a badge at each listening milestone. Choose an earned badge to show it on your profile.")
                .font(RavenFont.font(12))
                .foregroundStyle(RavenColor.caption)
                .padding(.horizontal, 4)
                .padding(.bottom, 14)
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 112, maximum: 140), spacing: 16)], spacing: 18) {
                ForEach(summary.badges) { badge in
                    Button {
                        selectedBadgeId = badge.id
                    } label: {
                        VStack(spacing: 6) {
                            BadgeImage(badge: badge, withHours: true, size: 84)
                            Text(badge.title)
                                .font(RavenFont.font(12, .medium))
                                .foregroundStyle(badge.earned ? RavenColor.title : RavenColor.caption)
                                .lineLimit(1)
                            Text("\(badge.hours) h")
                                .font(RavenFont.font(11))
                                .foregroundStyle(RavenColor.caption)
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
                    .disabled(!badge.earned)
                    .help(badge.earned ? "Show \(badge.title) on your profile" : "Unlocks at \(badge.hours) listening hours")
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
            Text(label).font(RavenFont.font(12)).foregroundStyle(RavenColor.caption)
            Text(value).font(RavenFont.font(28, .medium)).foregroundStyle(RavenColor.title)
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(RoundedRectangle(cornerRadius: 12, style: .continuous).fill(RavenColor.bgSecondary))
        .overlay(RoundedRectangle(cornerRadius: 12, style: .continuous).strokeBorder(RavenColor.borderStrong.opacity(0.6), lineWidth: 0.5))
        .accessibilityElement(children: .combine)
    }
}
