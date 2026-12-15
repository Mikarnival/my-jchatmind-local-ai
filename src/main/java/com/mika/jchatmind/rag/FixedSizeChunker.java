package com.mika.jchatmind.rag;

import java.util.ArrayList;
import java.util.List;

public class FixedSizeChunker implements ChunkingStrategy {
    private final int chunkSize;

    public FixedSizeChunker(int chunkSize) {
        if (chunkSize <= 0) {
            throw new IllegalArgumentException("Chunk size must be positive");
        }
        this.chunkSize = chunkSize;
    }

    @Override
    public List<Chunk> chunk(Document document) {
        var sections = SectionIndex.sections(document.content());
        List<Chunk> chunks = new ArrayList<>();
        int start = 0;
        while (start < document.content().length()) {
            int end = start + Math.min(chunkSize, document.content().length() - start);
            chunks.add(SectionIndex.slice(document, "fixed-" + chunkSize, start, end, sections));
            start = end;
        }
        return List.copyOf(chunks);
    }
}
