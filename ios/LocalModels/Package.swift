// swift-tools-version: 5.9
// Lightweight on-device LLM stub for the CyanBridge iOS host.
//
// Native on-device LLM binaries are omitted so Xcode can resolve this package without a
// Bazel/cmake build. Glasses questions use Direct Gemini API. LocalModelBridgeImpl still
// compiles; load and generate report that on-device runtimes are not bundled.
import PackageDescription

let package = Package(
    name: "CyanLocalModels",
    platforms: [.iOS("16.4")],
    products: [
        .library(name: "CyanLocalModels", targets: ["CyanLocalModels"]),
    ],
    targets: [
        .target(
            name: "CyanLocalModels",
            path: "Sources/CyanLocalModels"
        ),
    ]
)
