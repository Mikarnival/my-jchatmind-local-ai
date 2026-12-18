package com.mika.jchatmind.rag;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ContextBuilderTest {
    static RetrievalResult result(String id, String content, double score) {
        return new RetrievalResult(new Chunk(id, "DOC-" + id, content, "billing/" + id + ".md",
                0, content.length(), List.of("BR-02")), score);
    }

    @Test
    void preservesRankSourceAndOriginalContent() {
        String content = "## BR-02 — Test\r\n\r\n| Key | Value |\r\n- Item {literal}\r\n";
        var context = new ContextBuilder(4000).build(List.of(result("b", content, 0.8), result("a", "Other", 0.7)));
        assertEquals(List.of("b", "a"), context.sources().stream().map(ContextBuilder.Source::chunkId).toList());
        assertEquals(List.of("S1", "S2"), context.sources().stream().map(ContextBuilder.Source::id).toList());
        assertEquals("DOC-b", context.sources().get(0).documentId());
        assertEquals("billing/b.md", context.sources().get(0).source());
        assertEquals(List.of("BR-02"), context.sources().get(0).sectionIds());
        assertTrue(context.text().contains(content));
        assertTrue(context.text().indexOf("BEGIN SOURCE S1") < context.text().indexOf("BEGIN SOURCE S2"));
        assertTrue(context.omittedChunkIds().isEmpty());
    }

    @Test
    void emptyResultsProduceEmptyContext() {
        var context = new ContextBuilder(100).build(List.of());
        assertEquals("", context.text());
        assertTrue(context.sources().isEmpty());
        assertTrue(context.omittedChunkIds().isEmpty());
    }

    @Test
    void exactLimitIncludesWholeEntryAndReportsEveryOmission() {
        var first = result("first", "Text", 0.9);
        int exactSize = new ContextBuilder(4000).build(List.of(first)).text().length();
        var context = new ContextBuilder(exactSize).build(List.of(first, result("second", "Other", 0.8)));
        assertEquals(exactSize, context.text().length());
        assertEquals(List.of("first"), context.sources().stream().map(ContextBuilder.Source::chunkId).toList());
        assertEquals(List.of("second"), context.omittedChunkIds());
        var tooSmall = new ContextBuilder(exactSize - 1).build(List.of(first));
        assertTrue(tooSmall.sources().isEmpty());
        assertEquals(List.of("first"), tooSmall.omittedChunkIds());
    }

    @Test
    void doesNotFavorLowerRanksWhenFirstEntryDoesNotFit() {
        var context = new ContextBuilder(300).build(List.of(result("large", "x".repeat(500), 0.9),
                result("small", "Small", 0.7)));
        assertEquals(List.of("large", "small"), context.omittedChunkIds());
        assertEquals("", context.text());
    }

    @Test
    void rejectsInvalidArguments() {
        assertThrows(IllegalArgumentException.class, () -> new ContextBuilder(0));
        assertThrows(IllegalArgumentException.class, () -> new ContextBuilder(-1));
        assertThrows(IllegalArgumentException.class, () -> new ContextBuilder(100).build(null));
    }
}
