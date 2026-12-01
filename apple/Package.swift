// swift-tools-version: 5.10
// Builds the macOS app with the Command Line Tools alone (no Xcode).
// Xcode builds the same sources for macOS, iPadOS and iOS from project.yml.
import PackageDescription

let package = Package(
    name: "Raven",
    platforms: [.macOS(.v14), .iOS(.v17)],
    targets: [
        .executableTarget(
            name: "Raven",
            path: ".",
            exclude: ["scripts", "project.yml", "README.md", "Info.plist", "Raven.entitlements", "build", "Resources/Assets.xcassets", "Resources/Raven.icns"],
            sources: ["App", "Shared"],
            resources: [.copy("Resources/HostGrotesk.ttf"), .copy("Resources/Badges")]
        ),
    ]
)
