import SwiftUI

/// The bar at the bottom of the content area, like the Android dock player.
/// Playback on Apple platforms (AVFoundation) is the next step, so it shows the idle state for now.
struct MiniPlayerBar: View {
    var body: some View {
        HStack(spacing: 12) {
            RoundedRectangle(cornerRadius: 4, style: .continuous)
                .fill(RavenColor.bgTertiary)
                .frame(width: 34, height: 34)
                .overlay { MageIconView(icon: .audio, size: 16).foregroundStyle(RavenColor.caption) }
            VStack(alignment: .leading, spacing: 1) {
                Text("Raven")
                    .font(RavenFont.font(14, .medium))
                    .foregroundStyle(RavenColor.title)
                Text("Nothing playing · \(SharedCore.formatPlaybackTime(positionMs: 0, durationMs: 0))")
                    .font(RavenFont.font(11))
                    .foregroundStyle(RavenColor.caption)
            }
            Spacer()
            Image(systemName: "play.fill")
                .font(.system(size: 14))
                .foregroundStyle(RavenColor.caption)
                .frame(width: 32, height: 32)
                .background(Circle().fill(RavenColor.bgStyle))
                .accessibilityLabel("Play")
        }
        .padding(.horizontal, 14)
        .frame(height: 52)
        .background(
            Capsule().fill(RavenColor.bgMain)
                .overlay(Capsule().strokeBorder(RavenColor.borderStrong, lineWidth: 0.5))
                .shadow(color: .black.opacity(0.06), radius: 6, y: 2)
        )
        .padding(.horizontal, 20)
        .padding(.bottom, 14)
        .frame(maxWidth: 720)
    }
}
