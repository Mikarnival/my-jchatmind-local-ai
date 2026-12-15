package com.mika.jchatmind.rag;

import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import static com.mika.jchatmind.rag.FixedSizeChunkerTest.*;
import static org.junit.jupiter.api.Assertions.*;

class ChunkingExperimentTest {
    @Test
    void measuresRedundancyAndDistinguishesCoverageFromIntactSections() {
        var document = document("## AB-01 — Test\n" + "x".repeat(30));
        var result = ChunkingExperiment.evaluate("overlap", new SlidingWindowChunker(20, 5), List.of(document));
        assertEquals(56, result.indexedCharacters());
        assertEquals(10, result.redundantCharacters());
        assertEquals(1, result.coveredSections());
        assertEquals(0, result.intactSections());
        var empty = ChunkingExperiment.evaluate("empty", new FixedSizeChunker(20), List.of());
        assertEquals(0, empty.minimum());
        assertEquals(0, empty.maximum());
        assertEquals(0, empty.average());
    }

    @Test
    void comparesActualKnowledgeBase() throws IOException {
        var documents = new DocumentLoader().loadDirectory(Path.of("src/main/resources/knowledge/billing"));
        assertEquals(5, documents.size());
        List<ChunkingExperiment.Result> results = new ArrayList<>();
        for (int size : new int[]{200, 400, 500, 1000}) {
            results.add(ChunkingExperiment.evaluate("fixed-" + size, new FixedSizeChunker(size), documents));
        }
        for (int[] configuration : new int[][]{{200, 50}, {400, 50}, {500, 100}, {1000, 200}}) {
            results.add(ChunkingExperiment.evaluate("sliding-" + configuration[0] + "/" + configuration[1],
                    new SlidingWindowChunker(configuration[0], configuration[1]), documents));
        }
        results.add(ChunkingExperiment.evaluate("section", new SectionBasedChunker(), documents));
        long characters = documents.stream().mapToLong(document -> document.content().length()).sum();
        for (var result : results) {
            assertEquals(13, result.totalSections());
            assertEquals(13, result.coveredSections());
            assertEquals(characters, result.indexedCharacters() - result.redundantCharacters());
            for (Document document : documents) {
                assertOffsets(document, result.chunks().stream()
                        .filter(chunk -> chunk.documentId().equals(document.id())).toList());
            }
        }
        assertEquals(13, results.get(8).chunks().size());
        assertEquals(13, results.get(8).intactSections());
        String report = ChunkingExperiment.report(results);
        Path output = Path.of("target/rag-experiments/chunking-report.md");
        Files.createDirectories(output.getParent());
        Files.writeString(output, report, StandardCharsets.UTF_8);
        System.out.println(report);
        System.out.println("Report: " + output.toAbsolutePath());
    }
}
