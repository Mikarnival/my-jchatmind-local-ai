package com.mika.jchatmind.rag;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.*;

/** Opt-in real Ollama calls; no mocks, synthetic vectors, or ranking pass thresholds. */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "RUN_EMBEDDING_EXPERIMENT", matches = "true")
class EmbeddingExperimentTest {
    @Autowired
    EmbeddingService embeddings;

    @Value("${spring.ai.ollama.embedding.options.model}")
    String model;

    record Sample(String id, String text, float[] vector) {}
    record Scored(String id, double score) {}

    @Test
    void observeRealVectorsSimilarityAndKnowledgeChunks() throws Exception {
        String query = "Which contracts are billed every month?";
        List<String> texts = List.of(
                "Only active contracts are eligible for monthly billing.",
                "Monthly invoices are generated for activated contracts.",
                "Draft contracts are excluded from billing.",
                "Generated invoices initially have the status Unpaid.",
                "Customers can mark overdue invoices as paid.",
                "How to bake sourdough bread at home.",
                "Only active contracts are eligible for monthly billing.",
                "Only draft contracts are eligible for monthly billing.",
                "Active contracts are not eligible for monthly billing.");

        long queryStart = System.nanoTime();
        float[] queryVector = embeddings.embed("search_query: " + query);
        double queryMs = millisecondsSince(queryStart);
        long batchStart = System.nanoTime();
        List<float[]> vectors = embeddings.embed(texts.stream().map(text -> "search_document: " + text).toList());
        double batchMs = millisecondsSince(batchStart);
        assertEquals(texts.size(), vectors.size());
        List<Sample> samples = new ArrayList<>();
        samples.add(new Sample("QUERY", query, queryVector));
        for (int i = 0; i < texts.size(); i++) {
            assertEquals(queryVector.length, vectors.get(i).length);
            samples.add(new Sample("T%02d".formatted(i + 1), texts.get(i), vectors.get(i)));
        }

        var documents = new DocumentLoader().loadDirectory(Path.of("src/main/resources/knowledge/billing"));
        List<ChunkingStrategy> strategies = List.of(new FixedSizeChunker(400),
                new SlidingWindowChunker(500, 100), new SectionBasedChunker());
        List<Chunk> chunks = new ArrayList<>();
        for (var strategy : strategies) {
            // Two real source documents per strategy, six chunks in total.
            for (Document document : documents.subList(0, 2)) {
                chunks.add(strategy.chunk(document).get(0));
            }
        }
        long chunkStart = System.nanoTime();
        var chunkVectors = embeddings.embed(chunks.stream()
                .map(chunk -> "search_document: " + chunk.content()).toList());
        double chunkMs = millisecondsSince(chunkStart);
        assertEquals(chunks.size(), chunkVectors.size());
        List<EmbeddedChunk> embeddedChunks = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            assertEquals(queryVector.length, chunkVectors.get(i).length);
            embeddedChunks.add(new EmbeddedChunk(chunks.get(i), chunkVectors.get(i)));
        }

        StringBuilder report = new StringBuilder("# Real embedding experiment\n\n");
        report.append("Model: ").append(model).append("; dimensions: ").append(queryVector.length)
                .append("\n\nQuery prefix: `search_query: `; document/pair prefix: `search_document: `. "
                        + "No application-side normalization. Timing covers service calls including HTTP and possible model loading; "
                        + "not model compute alone.\n\n");
        report.append(String.format(Locale.ROOT, "Query: %.2f ms; nine-text batch: %.2f ms; six-chunk batch: %.2f ms.%n%n",
                queryMs, batchMs, chunkMs));
        report.append("Query: ").append(query).append("\n\n");
        for (Sample sample : samples) {
            report.append(sample.id()).append(": ").append(sample.text()).append("\n\n");
            report.append(String.format(Locale.ROOT, "Magnitude: %.8f; first 10: %s%n%n",
                    CosineSimilarity.magnitude(sample.vector()),
                    Arrays.toString(Arrays.copyOf(sample.vector(), Math.min(10, sample.vector().length)))));
        }
        List<Scored> ranking = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            ranking.add(new Scored(samples.get(i + 1).id(), CosineSimilarity.calculate(queryVector, vectors.get(i))));
        }
        ranking.sort(Comparator.comparingDouble(Scored::score).reversed());
        report.append("Query ranking:\n\n");
        for (Scored scored : ranking) {
            report.append(String.format(Locale.ROOT, "- %s: %.8f%n", scored.id(), scored.score()));
        }
        report.append("\nPair comparisons (same document prefix on both sides):\n\n");
        int[] partners = {6, 1, 5, 7, 8};
        String[] labels = {"identical T01/T07", "paraphrase T01/T02", "unrelated T01/T06",
                "contradictory eligibility T01/T08", "negation T01/T09"};
        for (int i = 0; i < partners.length; i++) {
            report.append(String.format(Locale.ROOT, "- %s: %.8f%n", labels[i],
                    CosineSimilarity.calculate(vectors.get(0), vectors.get(partners[i]))));
        }
        report.append("\nReal knowledge chunks (provenance retained):\n\n");
        for (EmbeddedChunk embedded : embeddedChunks) {
            report.append(embedded.chunk().id()).append("; source: ").append(embedded.chunk().source())
                    .append("; sections: ").append(embedded.chunk().sectionIds()).append("\n\n")
                    .append(String.format(Locale.ROOT, "Dimensions: %d; magnitude: %.8f; query cosine: %.8f; first 10: %s%n%n",
                            embedded.embedding().length, CosineSimilarity.magnitude(embedded.embedding()),
                            CosineSimilarity.calculate(queryVector, embedded.embedding()),
                            Arrays.toString(Arrays.copyOf(embedded.embedding(), 10))));
        }
        Path output = Path.of("target/rag-experiments");
        Files.createDirectories(output);
        Files.writeString(output.resolve("embedding-report.md"), report, StandardCharsets.UTF_8);
        ObjectMapper mapper = new ObjectMapper();
        mapper.writerWithDefaultPrettyPrinter().writeValue(output.resolve("text-vectors.json").toFile(), samples);
        mapper.writerWithDefaultPrettyPrinter().writeValue(output.resolve("embedded-chunks.json").toFile(), embeddedChunks);
        System.out.println(report);
    }

    private static double millisecondsSince(long start) {
        return (System.nanoTime() - start) / 1_000_000.0;
    }
}
