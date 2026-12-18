package com.mika.jchatmind.rag.evaluation;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Pure label-based metrics: no embeddings, database, chat model, or Spring context. */
public final class RetrievalMetrics {
    private RetrievalMetrics() {}

    /** Null scores mean undefined (no relevant-section annotations), not zero. */
    public record Scores(Double precisionAtK, Double recallAtK, Double hitAtK, Double reciprocalRank,
                         List<String> coveredExpectedSections, List<String> missingExpectedSections,
                         Boolean allExpectedSectionsCovered) {
        public Scores {
            coveredExpectedSections = List.copyOf(coveredExpectedSections);
            missingExpectedSections = List.copyOf(missingExpectedSections);
        }
    }

    public static Scores calculate(List<String> expectedSections, List<List<String>> rankedChunkSections, int k) {
        if (k <= 0 || expectedSections == null || rankedChunkSections == null) {
            throw new IllegalArgumentException("Require positive K and non-null section lists");
        }
        Set<String> expected = new LinkedHashSet<>(expectedSections);
        if (expected.isEmpty()) {
            return new Scores(null, null, null, null, List.of(), List.of(), null);
        }
        Set<String> covered = new LinkedHashSet<>();
        int relevantChunks = 0;
        double reciprocalRank = 0;
        for (int i = 0; i < Math.min(k, rankedChunkSections.size()); i++) {
            Set<String> overlap = new LinkedHashSet<>(rankedChunkSections.get(i));
            overlap.retainAll(expected);
            if (!overlap.isEmpty()) {
                relevantChunks++;
                if (reciprocalRank == 0) {
                    reciprocalRank = 1.0 / (i + 1);
                }
                covered.addAll(overlap);
            }
        }
        List<String> missing = new ArrayList<>(expected);
        missing.removeAll(covered);
        return new Scores((double) relevantChunks / k, (double) covered.size() / expected.size(),
                relevantChunks > 0 ? 1.0 : 0.0, reciprocalRank, new ArrayList<>(covered), missing, missing.isEmpty());
    }
}
