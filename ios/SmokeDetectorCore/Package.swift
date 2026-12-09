// swift-tools-version: 6.0
// The core of the iOS client without screens (HLD §6.5): session, API, logbook, auto-sync.
// Plain Swift and Foundation only, so it builds and tests on Linux (in the `swift:6.1-noble` container)
// as well as on Apple platforms. No dependencies.
import PackageDescription

let package = Package(
    name: "SmokeDetectorCore",
    platforms: [.iOS(.v17), .macOS(.v14)],
    products: [
        .library(name: "SmokeDetectorCore", targets: ["SmokeDetectorCore"]),
    ],
    targets: [
        .target(name: "SmokeDetectorCore"),
        .testTarget(name: "SmokeDetectorCoreTests", dependencies: ["SmokeDetectorCore"]),
    ],
    swiftLanguageModes: [.v6]
)
