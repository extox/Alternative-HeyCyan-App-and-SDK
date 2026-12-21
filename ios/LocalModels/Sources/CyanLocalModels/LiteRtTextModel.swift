import Foundation

/// Stub: LiteRT-LM is not linked in this Direct Gemini iOS build.
final class LiteRtTextModel: LocalTextModel, @unchecked Sendable {
    let runtime = LocalModelRuntime.liteRtLm
    let supportsImages = false
    let onGpu = false

    static func load(path: String, useGpu: Bool, contextTokens: Int, cacheDir: String?) async throws -> LiteRtTextModel {
        throw LocalModelError.loadFailed("LiteRT-LM is not bundled in this build")
    }

    func generate(
        messages: [LocalChatMessage],
        systemPrompt: String,
        options: LocalGenerationOptions,
        imagePath: String?,
        onToken: @escaping (String) -> Void
    ) async throws -> String {
        throw LocalModelError.generationFailed("LiteRT-LM is not bundled in this build")
    }

    func cancel() {}
}
