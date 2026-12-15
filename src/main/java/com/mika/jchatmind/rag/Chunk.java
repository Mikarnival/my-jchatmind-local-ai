package com.mika.jchatmind.rag;

import java.util.List;

/** Offsets are zero-based UTF-16 indices into Document.content(): [start, end). */
public record Chunk(String id, String documentId, String content, String source,
                    int startOffset, int endOffset, List<String> sectionIds) {
    public Chunk {
        sectionIds = List.copyOf(sectionIds);
    }
}
