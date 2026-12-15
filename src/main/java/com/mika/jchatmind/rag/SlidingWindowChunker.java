package com.mika.jchatmind.rag;

import java.util.ArrayList;
import java.util.List;

public class SlidingWindowChunker implements ChunkingStrategy {
    private final int chunkSize;
    private final int overlap;

    public SlidingWindowChunker(int chunkSize, int overlap) {
        if (chunkSize <= 0 || overlap < 0 || overlap >= chunkSize) {
            throw new IllegalArgumentException("Require size > 0 and 0 <= overlap < size");
        }
        this.chunkSize = chunkSize;
        this.overlap = overlap;
    }

    @Override
    public List<Chunk> chunk(Document document) {
        var sections = SectionIndex.sections(document.content());
        List<Chunk> chunks = new ArrayList<>();
        int start = 0;
        while (start < document.content().length()) {
            int end = start + Math.min(chunkSize, document.content().length() - start);
            chunks.add(SectionIndex.slice(document, "sliding-" + chunkSize + "-" + overlap,
                    start, end, sections));
            if (end == document.content().length()) {
                break; // No extra chunk consisting solely of already covered text.
            }
            start = end - overlap;
        }
        return List.copyOf(chunks);
    }
}
