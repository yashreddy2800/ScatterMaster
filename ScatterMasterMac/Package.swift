// swift-tools-version: 6.0
import PackageDescription

let package = Package(
    name: "ScatterMasterMac",
    platforms: [
        .macOS(.v14),
    ],
    products: [
        .library(
            name: "ScatterMasterCore",
            targets: ["ScatterMasterCore"],
        ),
        .executable(
            name: "ScatterMasterMac",
            targets: ["ScatterMasterMac"],
        ),
    ],
    targets: [
        .target(
            name: "ScatterMasterCore",
            path: "Sources/ScatterMasterCore",
        ),
        .executableTarget(
            name: "ScatterMasterMac",
            dependencies: ["ScatterMasterCore"],
            path: "Sources/ScatterMasterMac",
        ),
        .testTarget(
            name: "ScatterMasterMacTests",
            dependencies: ["ScatterMasterCore"],
            path: "Tests/ScatterMasterMacTests",
        ),
    ],
)
