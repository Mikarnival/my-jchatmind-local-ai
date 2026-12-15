package com.mika.jchatmind.rag;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Locale;

/** Reusable measurement harness. Keeps chunks available for later embedding experiments. */
public final class ChunkingExperiment {
    private ChunkingExperiment() {}

    public record Result(String name, List<Chunk> chunks, int minimum, double average,
                         int maximum, long indexedCharacters, long redundantCharacters,
                         int coveredSections, int intactSections, int totalSections) {
        public Result {
            chunks = List.copyOf(chunks);
        }
    }

    public static Result evaluate(String name, ChunkingStrategy strategy, List<Document> documents) {
        List<Chunk> all = new ArrayList<>();
        long uniqueCharacters = 0;
        int covered = 0;
        int intact = 0;
        int total = 0;
        for (Document document : documents) {
            List<Chunk> chunks = strategy.chunk(document);
            all.addAll(chunks);
            BitSet positions = new BitSet(document.content().length());
            for (Chunk chunk : chunks) {
                positions.set(chunk.startOffset(), chunk.endOffset());
            }
            uniqueCharacters += positions.cardinality();
            for (var section : SectionIndex.sections(document.content())) {
                total++;
                if (positions.nextClearBit(section.start()) >= section.end()) {
                    covered++;
                }
                if (chunks.stream().anyMatch(chunk -> chunk.startOffset() <= section.start()
                        && chunk.endOffset() >= section.end())) {
                    intact++;
                }
            }
        }
        var lengths = all.stream().mapToInt(chunk -> chunk.content().length()).summaryStatistics();
        return new Result(name, all, all.isEmpty() ? 0 : lengths.getMin(), lengths.getAverage(),
                all.isEmpty() ? 0 : lengths.getMax(), lengths.getSum(),
                lengths.getSum() - uniqueCharacters, covered, intact, total);
    }

    public static String report(List<Result> results) {
        StringBuilder report = new StringBuilder("# Chunking experiment\n\n"
                + "Lengths and offsets use UTF-16 units in loaded content. Indexed characters = sum of chunk lengths. "
                + "Redundancy = indexed characters minus unique covered source positions, measured per document. "
                + "Coverage counts sections whose entire span is covered by the union of chunks. "
                + "Intact counts sections fully contained in at least one chunk. Neither measures retrieval quality.\n\n"
                + "| Configuration | Chunks | Min | Average | Max | Indexed | Redundant | Coverage | Intact |\n"
                + "| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |\n");
        for (Result result : results) {
            report.append(String.format(Locale.ROOT,
                    "| %s | %d | %d | %.2f | %d | %d | %d | %d/%d | %d/%d |%n",
                    result.name(), result.chunks().size(), result.minimum(), result.average(),
                    result.maximum(), result.indexedCharacters(), result.redundantCharacters(),
                    result.coveredSections(), result.totalSections(), result.intactSections(), result.totalSections()));
        }
        report.append("\n## Representative chunks\n\n"
                + "Second chunk in deterministic document order for each configuration (first if only one exists). Complete original content is shown.\n\n");
        for (Result result : results) {
            if (result.chunks().isEmpty()) {
                continue;
            }
            Chunk chunk = result.chunks().get(Math.min(1, result.chunks().size() - 1));
            report.append("### ").append(result.name()).append("\n\n")
                    .append(chunk.id()).append("; source: ").append(chunk.source())
                    .append("; sections: ").append(chunk.sectionIds()).append("\n\n```text\n")
                    .append(chunk.content())
                    .append("\n```\n\n");
        }
        return report.toString();
    }
}
