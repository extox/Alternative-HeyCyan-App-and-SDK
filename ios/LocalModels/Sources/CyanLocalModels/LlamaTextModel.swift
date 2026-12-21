import Foundation

/// Stub: llama.cpp is not linked in this Direct Gemini iOS build.
final class LlamaTextModel: LocalTextModel, @unchecked Sendable {
    let runtime = LocalModelRuntime.llamaCpp
    let supportsImages = false
    let onGpu = false

    init(path: String, useGpu: Bool, contextTokens: Int) throws {
        throw LocalModelError.loadFailed("llama.cpp is not bundled in this build")
    }

    func generate(
        messages: [LocalChatMessage],
        systemPrompt: String,
        options: LocalGenerationOptions,
        imagePath: String?,
        onToken: @escaping (String) -> Void
    ) async throws -> String {
        throw LocalModelError.generationFailed("llama.cpp is not bundled in this build")
    }

    func cancel() {}
}
