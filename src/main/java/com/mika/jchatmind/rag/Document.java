package com.mika.jchatmind.rag;

import java.util.Map;

/** A source document before chunking. Content excludes the provenance header. */
public record Document(
        String id,
        String content,
        String source,
        Map<String, String> metadata
) {
    public Document {
        metadata = Map.copyOf(metadata);
    }
}
