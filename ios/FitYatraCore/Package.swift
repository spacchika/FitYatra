// swift-tools-version:5.10
import PackageDescription

// Platform-independent FitYatra logic: data model, plan generator, progression,
// readiness, form analysis and the AI coach. Builds and tests on macOS and Linux.
let package = Package(
    name: "FitYatraCore",
    platforms: [.iOS(.v17), .macOS(.v14)],
    products: [.library(name: "FitYatraCore", targets: ["FitYatraCore"])],
    targets: [
        .target(name: "FitYatraCore", resources: [.copy("Resources/exercise_library.json")]),
        .testTarget(name: "FitYatraCoreTests", dependencies: ["FitYatraCore"])
    ],
    swiftLanguageVersions: [.v5]
)
