package com.mika.jchatmind.rag;

/** Identifies compatible vectors. Prefix whitespace is significant. */
public record EmbeddingConfiguration(String model, String chunkingConfiguration, String prefix) {
    public EmbeddingConfiguration {
        if (model == null || model.isBlank() || chunkingConfiguration == null
                || chunkingConfiguration.isBlank() || prefix == null || prefix.isBlank()) {
            throw new IllegalArgumentException("Model, chunking configuration and prefix are required");
        }
    }
}
