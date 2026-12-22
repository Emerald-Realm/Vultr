// swift-tools-version: 5.10
// Links the shared Kotlin reader when built by scripts/run-mac.sh.
// Xcode builds the same sources for macOS, iPadOS and iOS from project.yml.
import PackageDescription
import Foundation

let frameworks = URL(fileURLWithPath: #filePath).deletingLastPathComponent()
    .appendingPathComponent("../shared/build/bin/macosArm64/debugFramework").standardizedFileURL.path
let shared = FileManager.default.fileExists(atPath: frameworks + "/RavenShared.framework/RavenShared")

let frameworkSearch: [SwiftSetting] = shared ? [.unsafeFlags(["-F", frameworks])] : []
let frameworkLink: [LinkerSetting] = shared ? [.unsafeFlags(["-F", frameworks, "-framework", "RavenShared", "-lsqlite3"])] : []

let package = Package(
    name: "Raven",
    platforms: [.macOS(.v14), .iOS(.v17)],
    dependencies: [.package(url: "https://github.com/weichsel/ZIPFoundation.git", exact: "0.9.20")],
    targets: [
        .executableTarget(
            name: "Raven",
            dependencies: ["ZIPFoundation"],
            path: ".",
            exclude: ["Native", "Tests", "scripts", "project.yml", "README.md", "Info.plist", "Raven.entitlements", "build", "Resources/Assets.xcassets", "Resources/Raven.icns"],
            sources: ["App", "Shared"],
            resources: [.copy("Resources/HostGrotesk.ttf"), .copy("Resources/Badges"), .copy("Resources/Shelf.png")],
            swiftSettings: frameworkSearch,
            linkerSettings: frameworkLink
        ),
        .testTarget(
            name: "RavenTests",
            dependencies: ["Raven", "ZIPFoundation"],
            path: "Tests",
            swiftSettings: frameworkSearch,
            linkerSettings: frameworkLink
        ),
    ]
)
