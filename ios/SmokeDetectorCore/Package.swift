// swift-tools-version: 6.0
// The iOS client without SwiftUI (HLD §6.5), in two libraries:
// - `SmokeDetectorCore`: session, API, logbook, auto-sync.
// - `SmokeDetectorScreens`: what each screen does (its state, its actions, the keys of its words, where it leads), as
//   one `@Observable` screen model per screen. The SwiftUI views in `ios/App` only bind to them.
// Plain Swift, Foundation and Observation only, so both build and test on Linux (in the `swift:6.1-noble` container)
// as well as on Apple platforms. No dependencies.
import PackageDescription

let package = Package(
    name: "SmokeDetectorCore",
    platforms: [.iOS(.v17), .macOS(.v14)],
    products: [
        .library(name: "SmokeDetectorCore", targets: ["SmokeDetectorCore"]),
        .library(name: "SmokeDetectorScreens", targets: ["SmokeDetectorScreens"]),
    ],
    targets: [
        .target(name: "SmokeDetectorCore"),
        .testTarget(name: "SmokeDetectorCoreTests", dependencies: ["SmokeDetectorCore"]),
        .target(name: "SmokeDetectorScreens", dependencies: ["SmokeDetectorCore"]),
        .testTarget(name: "SmokeDetectorScreensTests", dependencies: ["SmokeDetectorScreens", "SmokeDetectorCore"]),
    ],
    swiftLanguageModes: [.v6]
)
