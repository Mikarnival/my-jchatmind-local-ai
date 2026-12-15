package com.mika.jchatmind.rag;

import java.util.Objects;

/** Associates provenance with a vector; arrays are copied to prevent accidental mutation. */
public record EmbeddedChunk(Chunk chunk, float[] embedding) {
    public EmbeddedChunk {
        Objects.requireNonNull(chunk);
        CosineSimilarity.magnitude(embedding);
        embedding = embedding.clone();
    }

    @Override
    public float[] embedding() {
        return embedding.clone();
    }
}
