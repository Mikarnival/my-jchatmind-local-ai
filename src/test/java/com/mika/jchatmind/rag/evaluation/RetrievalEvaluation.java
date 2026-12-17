package com.mika.jchatmind.rag.evaluation;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mika.jchatmind.rag.RetrievalResult;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.ToDoubleFunction;

/** Converts ranked results to inspectable per-question scores and macro averages. */
public final class RetrievalEvaluation {
    private RetrievalEvaluation() {}

    // requiredFacts/forbiddenClaims describe generation; retrieval does not evaluate them.
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record GoldenCase(String id, String question, String category, String answerability,
                             List<String> expectedSections) {
        public GoldenCase {
            if (id == null || id.isBlank() || question == null || question.isBlank()
                    || category == null || category.isBlank() || answerability == null
                    || !List.of("answerable", "documented_gap", "out_of_scope").contains(answerability)
                    || expectedSections == null) {
                throw new IllegalArgumentException("Invalid retrieval golden case");
            }
            expectedSections = List.copyOf(new LinkedHashSet<>(expectedSections));
            if (answerability.equals("out_of_scope") && !expectedSections.isEmpty()) {
                throw new IllegalArgumentException("Out-of-scope case must not have relevant sections");
            }
        }
    }

    public record RankedHit(int rank, String chunkId, String documentId, List<String> sectionIds, double similarity) {
        public RankedHit {
            sectionIds = List.copyOf(sectionIds);
        }
    }

    public record QuestionResult(GoldenCase testCase, int k, List<RankedHit> retrieved,
                                 RetrievalMetrics.Scores metrics, int measuredRequestK,
                                 double measuredRetrievalMillis) {
        public QuestionResult {
            retrieved = List.copyOf(retrieved);
        }
    }

    public record Summary(int k, String group, int questions, int eligibleQuestions,
                          Double precisionAtK, Double recallAtK, Double hitRateAtK, Double mrr,
                          Double completeCoverageRate) {}

    public record Latency(String group, int calls, int requestedK, Double minMillis, Double meanMillis, Double maxMillis) {}

    public static List<GoldenCase> loadDataset(InputStream input) throws IOException {
        if (input == null) {
            throw new IllegalArgumentException("Golden dataset stream is missing");
        }
        List<GoldenCase> cases = new ObjectMapper().readValue(input, new TypeReference<>() {});
        if (cases.isEmpty() || cases.stream().map(GoldenCase::id).distinct().count() != cases.size()) {
            throw new IllegalArgumentException("Dataset must be nonempty with unique question IDs");
        }
        return List.copyOf(cases);
    }

    /** Smaller K metrics are derived from a larger observed ranking, never separately timed. */
    public static QuestionResult evaluate(GoldenCase testCase, List<RetrievalResult> ranking,
                                           int k, int measuredRequestK, double elapsedMillis) {
        if (k <= 0 || measuredRequestK < k || ranking.size() > measuredRequestK
                || !Double.isFinite(elapsedMillis) || elapsedMillis < 0) {
            throw new IllegalArgumentException("Invalid K, ranking size or duration");
        }
        List<RankedHit> hits = new ArrayList<>();
        for (int i = 0; i < Math.min(k, ranking.size()); i++) {
            var result = ranking.get(i);
            hits.add(new RankedHit(i + 1, result.chunk().id(), result.chunk().documentId(),
                    result.chunk().sectionIds(), result.similarity()));
        }
        var scores = RetrievalMetrics.calculate(testCase.expectedSections(),
                hits.stream().map(RankedHit::sectionIds).toList(), k);
        return new QuestionResult(testCase, k, hits, scores, measuredRequestK, elapsedMillis);
    }

    /** Macro average: each eligible question has equal weight; undefined scores are excluded. */
    public static Summary summarize(List<QuestionResult> results, int k, String group) {
        var selected = select(results, k, group);
        var eligible = selected.stream().filter(row -> row.metrics().recallAtK() != null).toList();
        return new Summary(k, group, selected.size(), eligible.size(),
                average(eligible, row -> row.metrics().precisionAtK()),
                average(eligible, row -> row.metrics().recallAtK()),
                average(eligible, row -> row.metrics().hitAtK()),
                average(eligible, row -> row.metrics().reciprocalRank()),
                average(eligible, row -> row.metrics().allExpectedSectionsCovered() ? 1.0 : 0.0));
    }

    /** Use one row per actual request, not the repeated duration on derived K rows. */
    public static Latency latency(List<QuestionResult> results, int measuredK, String group) {
        var selected = select(results, measuredK, group);
        var stats = selected.stream().mapToDouble(QuestionResult::measuredRetrievalMillis).summaryStatistics();
        return new Latency(group, selected.size(), measuredK,
                selected.isEmpty() ? null : stats.getMin(), selected.isEmpty() ? null : stats.getAverage(),
                selected.isEmpty() ? null : stats.getMax());
    }

    private static List<QuestionResult> select(List<QuestionResult> results, int k, String group) {
        if (k <= 0) {
            throw new IllegalArgumentException("K must be positive");
        }
        return results.stream().filter(row -> row.k() == k)
                .filter(row -> group.equals("all") || row.testCase().answerability().equals(group)).toList();
    }

    private static Double average(List<QuestionResult> rows, ToDoubleFunction<QuestionResult> value) {
        return rows.isEmpty() ? null : rows.stream().mapToDouble(value).average().orElseThrow();
    }
}
