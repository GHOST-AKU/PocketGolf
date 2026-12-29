// swift-tools-version: 5.9
import PackageDescription

let package = Package(
    name: "PocketGolfSteps",
    platforms: [.iOS(.v15)],
    products: [.library(name: "PocketGolfSteps", targets: ["PocketGolfSteps"])],
    targets: [.target(name: "PocketGolfSteps")]
)
