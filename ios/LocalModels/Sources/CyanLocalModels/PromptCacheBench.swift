import Foundation

/// Stub measurement used by the `-cacheBench` launch path.
public enum PromptCacheBench {
    public static func run(
        modelPath: String,
        useGpu: Bool,
        visionGpu: Bool = false,
        imagePaths: [String] = [],
        contextTokens: Int,
        cacheDir: String,
        systemPrompt: String,
        question: String,
        audioPath: String?,
        repeats: Int
    ) async -> String {
        "on-device prompt cache bench skipped: Direct Gemini iOS build has no local LLM runtime"
    }
}
