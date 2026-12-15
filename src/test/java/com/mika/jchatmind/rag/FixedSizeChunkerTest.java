package com.mika.jchatmind.rag;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class FixedSizeChunkerTest {
    static Document document(String content) {
        return new Document("TEST", content, "test.md", Map.of());
    }

    static void assertOffsets(Document document, List<Chunk> chunks) {
        for (Chunk chunk : chunks) {
            assertEquals(document.id(), chunk.documentId());
            assertEquals(document.source(), chunk.source());
            assertTrue(chunk.endOffset() > chunk.startOffset());
            assertEquals(document.content().substring(chunk.startOffset(), chunk.endOffset()),
                    chunk.content());
        }
        assertEquals(chunks.size(), chunks.stream().map(Chunk::id).distinct().count());
    }

    @Test
    void preservesRemainderAndOffsets() {
        var document = document("abcdefghij");
        var chunks = new FixedSizeChunker(4).chunk(document);
        assertEquals(List.of("abcd", "efgh", "ij"), chunks.stream().map(Chunk::content).toList());
        assertEquals(List.of(0, 4, 8), chunks.stream().map(Chunk::startOffset).toList());
        assertOffsets(document, chunks);
        assertEquals(chunks, new FixedSizeChunker(4).chunk(document));
    }

    @Test
    void handlesEmptyShortAndExactBoundaries() {
        var chunker = new FixedSizeChunker(4);
        assertTrue(chunker.chunk(document("")).isEmpty());
        assertEquals(List.of("ab"), chunker.chunk(document("ab")).stream().map(Chunk::content).toList());
        assertEquals(2, chunker.chunk(document("abcdefgh")).size());
        assertEquals("  ", chunker.chunk(document("  ")).get(0).content());
        assertEquals(1, new FixedSizeChunker(Integer.MAX_VALUE).chunk(document("abc")).size());
    }

    @Test
    void rejectsInvalidSizes() {
        assertThrows(IllegalArgumentException.class, () -> new FixedSizeChunker(0));
        assertThrows(IllegalArgumentException.class, () -> new FixedSizeChunker(-1));
    }
}
