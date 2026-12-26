package com.mika.jchatmind.rag.evaluation;

import com.mika.jchatmind.rag.RagAnswer;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;

/** Deterministic section-label accounting, not an assessment of semantic evidence. */
public final class ContextEvaluation {
    private ContextEvaluation() {}

    public record Coverage(List<String> expectedSections, List<String> retrievedSections,
                           List<String> suppliedSections, List<String> omittedChunkIds,
                           Double retrievalSectionRecall, Double contextSectionCoverage,
                           List<String> missingAtRetrieval, List<String> retrievedButOmitted,
                           List<String> missingFromContext) {}

    public static Coverage evaluate(List<String> expectedSections, RagAnswer answer) {
        if (expectedSections == null || answer == null || answer.context() == null) {
            throw new IllegalArgumentException("Expected labels and a captured answer/context are required");
        }
        // Check the partition of this captured ranking; never reconstruct context using today's settings.
        var chunks = new LinkedHashMap<String, com.mika.jchatmind.rag.Chunk>();
        answer.retrievalResults().forEach(hit -> {
            if (chunks.putIfAbsent(hit.chunk().id(), hit.chunk()) != null) {
                throw new IllegalArgumentException("Duplicate retrieved chunk ID");
            }
        });
        var accounted = new LinkedHashSet<String>();
        var sourceIds = new LinkedHashSet<String>();
        for (var source : answer.context().sources()) {
            var chunk = chunks.get(source.chunkId());
            if (chunk == null || !accounted.add(source.chunkId()) || !sourceIds.add(source.id())
                    || !chunk.documentId().equals(source.documentId()) || !chunk.source().equals(source.source())
                    || !chunk.sectionIds().equals(source.sectionIds())) {
                throw new IllegalArgumentException("Supplied source does not match the captured ranking");
            }
        }
        for (String id : answer.context().omittedChunkIds()) {
            if (!chunks.containsKey(id) || !accounted.add(id)) {
                throw new IllegalArgumentException("Invalid or duplicated omitted chunk ID");
            }
        }
        if (!accounted.equals(chunks.keySet())) {
            throw new IllegalArgumentException("Ranking is not partitioned into supplied and omitted chunks");
        }
        // Verify the exact context retained in the prompt rather than merely trusting source labels.
        String user = "<retrieved_context>\n" + answer.context().text()
                + "</retrieved_context>\n\n<original_question>\n" + answer.question() + "\n</original_question>";
        if (answer.prompt() == null || !user.equals(answer.prompt().user())) {
            throw new IllegalArgumentException("Captured prompt differs from supplied context/question");
        }
        var expected = new LinkedHashSet<>(expectedSections);
        var retrieved = new LinkedHashSet<String>();
        chunks.values().forEach(chunk -> retrieved.addAll(chunk.sectionIds()));
        var supplied = new LinkedHashSet<String>();
        answer.context().sources().forEach(source -> supplied.addAll(source.sectionIds()));
        List<String> missing = expected.stream().filter(id -> !retrieved.contains(id)).toList();
        List<String> lost = expected.stream().filter(retrieved::contains).filter(id -> !supplied.contains(id)).toList();
        List<String> missingContext = expected.stream().filter(id -> !supplied.contains(id)).toList();
        return new Coverage(List.copyOf(expected), List.copyOf(retrieved), List.copyOf(supplied),
                answer.context().omittedChunkIds(),
                GenerationEvaluation.fraction(expected.size() - missing.size(), expected.size()),
                GenerationEvaluation.fraction(expected.size() - missingContext.size(), expected.size()),
                missing, lost, missingContext);
    }
}
