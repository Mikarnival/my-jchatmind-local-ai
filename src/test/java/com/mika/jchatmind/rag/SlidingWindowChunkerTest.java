package com.mika.jchatmind.rag;

import org.junit.jupiter.api.Test;
import java.util.List;
import static com.mika.jchatmind.rag.FixedSizeChunkerTest.*;
import static org.junit.jupiter.api.Assertions.*;

class SlidingWindowChunkerTest {
    @Test
    void preservesOverlapRemainderAndOffsets() {
        var document = document("abcdefghijk");
        var chunks = new SlidingWindowChunker(5, 2).chunk(document);
        assertEquals(List.of("abcde", "defgh", "ghijk"), chunks.stream().map(Chunk::content).toList());
        assertEquals(List.of(0, 3, 6), chunks.stream().map(Chunk::startOffset).toList());
        for (int i = 1; i < chunks.size(); i++) {
            assertEquals(2, chunks.get(i - 1).endOffset() - chunks.get(i).startOffset());
            assertEquals(chunks.get(i - 1).content().substring(3), chunks.get(i).content().substring(0, 2));
        }
        assertOffsets(document, chunks);
        assertEquals(List.of("abcde", "defgh", "ghi"), new SlidingWindowChunker(5, 2)
                .chunk(document("abcdefghi")).stream().map(Chunk::content).toList());
    }

    @Test
    void handlesEmptyShortExactAndZeroOverlap() {
        var chunker = new SlidingWindowChunker(5, 2);
        assertTrue(chunker.chunk(document("")).isEmpty());
        assertEquals(1, chunker.chunk(document("abc")).size());
        assertEquals(1, chunker.chunk(document("abcde")).size());
        assertEquals(List.of("abcde", "fghij"), new SlidingWindowChunker(5, 0)
                .chunk(document("abcdefghij")).stream().map(Chunk::content).toList());
        assertEquals(3, new SlidingWindowChunker(3, 2).chunk(document("abcde")).size());
    }

    @Test
    void rejectsInvalidParameters() {
        assertThrows(IllegalArgumentException.class, () -> new SlidingWindowChunker(0, 0));
        assertThrows(IllegalArgumentException.class, () -> new SlidingWindowChunker(-1, 0));
        assertThrows(IllegalArgumentException.class, () -> new SlidingWindowChunker(5, -1));
        assertThrows(IllegalArgumentException.class, () -> new SlidingWindowChunker(5, 5));
        assertThrows(IllegalArgumentException.class, () -> new SlidingWindowChunker(5, 6));
    }
}
