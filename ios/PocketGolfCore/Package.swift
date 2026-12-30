// swift-tools-version: 5.9
import PackageDescription

let package = Package(
    name: "PocketGolfCore",
    platforms: [.iOS(.v16)],
    products: [.library(name: "PocketGolfCore", targets: ["PocketGolfCore"])],
    targets: [.target(name: "PocketGolfCore", resources: [.process("Resources")])]
)
