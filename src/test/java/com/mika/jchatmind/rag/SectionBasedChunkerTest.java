package com.mika.jchatmind.rag;

import org.junit.jupiter.api.Test;
import java.util.List;
import static com.mika.jchatmind.rag.FixedSizeChunkerTest.*;
import static org.junit.jupiter.api.Assertions.*;

class SectionBasedChunkerTest {
    @Test
    void preservesPreambleHeadingsTablesAndSectionIds() {
        String first = "# Title\r\n\r\nIntroduction.\r\n\r\n## AB-01 — First\r\nText\r\n"
                + "### Detail\r\n| A | B |\r\n\r\n";
        String second = "## AB-02 — Second\r\n- Item\r\n";
        var document = document(first + second);
        var chunks = new SectionBasedChunker().chunk(document);
        assertEquals(List.of(first, second), chunks.stream().map(Chunk::content).toList());
        assertEquals(List.of("AB-01"), chunks.get(0).sectionIds());
        assertEquals(List.of("AB-02"), chunks.get(1).sectionIds());
        assertEquals(first.length(), chunks.get(1).startOffset());
        assertOffsets(document, chunks);
        assertEquals(document.content(), chunks.stream().map(Chunk::content).reduce("", String::concat));
    }

    @Test
    void handlesEmptyUnsectionedAndSingleSectionDocumentsWithoutSizeLimit() {
        var chunker = new SectionBasedChunker();
        assertTrue(chunker.chunk(document("")).isEmpty());
        assertEquals(List.of(), chunker.chunk(document("# Plain\nText")).get(0).sectionIds());
        String content = "## AB-01 — Only\n" + "x".repeat(5000);
        assertEquals(content, chunker.chunk(document(content)).get(0).content());
        assertEquals(List.of("AB-01"), chunker.chunk(document("## AB-01 — Only")).get(0).sectionIds());
    }

    @Test
    void labelsCharacterChunksByIntersectingSectionSpansNotTextReferences() {
        var document = document("Intro AB-99\n## AB-01 — One\nBody AB-99\n## AB-02 — Two\nBody");
        var chunks = new FixedSizeChunker(10).chunk(document);
        assertTrue(chunks.get(0).sectionIds().isEmpty());
        assertTrue(chunks.stream().anyMatch(chunk -> chunk.sectionIds().equals(List.of("AB-01", "AB-02"))));
        assertTrue(chunks.stream().noneMatch(chunk -> chunk.sectionIds().contains("AB-99")));
        assertOffsets(document, chunks);
    }
}
