package com.mika.jchatmind.rag.evaluation;

import com.mika.jchatmind.rag.Chunk;
import com.mika.jchatmind.rag.RetrievalResult;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RetrievalMetricsTest {
    @Test
    void allExpectedSectionsRetrieved() {
        var scores = RetrievalMetrics.calculate(List.of("A", "B"), List.of(List.of("A"), List.of("B"), List.of("X")), 3);
        assertScores(scores, 2.0 / 3, 1, 1, 1);
        assertTrue(scores.allExpectedSectionsCovered());
        assertTrue(scores.missingExpectedSections().isEmpty());
    }

    @Test
    void manualPartialExampleWithDuplicateRelevantSections() {
        var scores = RetrievalMetrics.calculate(List.of("A", "B"),
                List.of(List.of("X"), List.of("A"), List.of("A"), List.of("B")), 3);
        assertScores(scores, 2.0 / 3, 0.5, 1, 0.5);
        assertEquals(List.of("A"), scores.coveredExpectedSections());
        assertEquals(List.of("B"), scores.missingExpectedSections());
        assertFalse(scores.allExpectedSectionsCovered());
    }

    @Test
    void noRelevantResults() {
        var scores = RetrievalMetrics.calculate(List.of("A"), List.of(List.of("X"), List.of("Y")), 3);
        assertScores(scores, 0, 0, 0, 0);
        assertEquals(List.of("A"), scores.missingExpectedSections());
    }

    @Test
    void emptyRetrievalWithExpectedEvidenceIsZero() {
        assertScores(RetrievalMetrics.calculate(List.of("A"), List.of(), 3), 0, 0, 0, 0);
    }

    @Test
    void multipleSectionsAtDifferentRanks() {
        var scores = RetrievalMetrics.calculate(List.of("A", "B"),
                List.of(List.of("X"), List.of("B"), List.of("A")), 3);
        assertScores(scores, 2.0 / 3, 1, 1, 0.5);
    }

    @Test
    void repeatedLabelsAndChunksDoNotInflateRecall() {
        var scores = RetrievalMetrics.calculate(List.of("A", "B", "B"),
                List.of(List.of("A", "A"), List.of("A"), List.of("A")), 3);
        assertScores(scores, 1, 0.5, 1, 1);
        assertEquals(List.of("A"), scores.coveredExpectedSections());
    }

    @Test
    void oneChunkCoveringMultipleSectionsCountsOnceForPrecision() {
        var scores = RetrievalMetrics.calculate(List.of("A", "B"), List.of(List.of("A", "B", "X")), 3);
        assertScores(scores, 1.0 / 3, 1, 1, 1);
        assertTrue(scores.allExpectedSectionsCovered());
    }

    @Test
    void thresholdShortfallUsesKNotReturnedCount() {
        assertScores(RetrievalMetrics.calculate(List.of("A"), List.of(List.of("A")), 5), 0.2, 1, 1, 1);
    }

    @Test
    void firstRelevantRankBeyondKDoesNotCount() {
        var ranking = List.of(List.of("X"), List.of("Y"), List.of("Z"), List.of("A"));
        assertScores(RetrievalMetrics.calculate(List.of("A"), ranking, 3), 0, 0, 0, 0);
        assertScores(RetrievalMetrics.calculate(List.of("A"), ranking, 5), 0.2, 1, 1, 0.25);
    }

    @Test
    void emptyExpectedLabelsAreUndefinedEvenWithReturnedChunks() {
        var scores = RetrievalMetrics.calculate(List.of(), List.of(List.of("X")), 3);
        assertNull(scores.precisionAtK());
        assertNull(scores.recallAtK());
        assertNull(scores.hitAtK());
        assertNull(scores.reciprocalRank());
        assertNull(scores.allExpectedSectionsCovered());
    }

    @Test
    void rejectsInvalidK() {
        assertThrows(IllegalArgumentException.class, () -> RetrievalMetrics.calculate(List.of("A"), List.of(), 0));
        assertThrows(IllegalArgumentException.class, () -> RetrievalMetrics.calculate(List.of("A"), List.of(), -1));
    }

    @Test
    void macroMeansExcludeUndefinedQuestionsAndSeparatePolicyGaps() {
        List<RetrievalEvaluation.QuestionResult> rows = new ArrayList<>();
        rows.add(row("q1", "answerable", List.of("A"), List.of(hit("X"), hit("A")), 3));
        rows.add(row("q2", "documented_gap", List.of("B"), List.of(hit("B")), 8));
        rows.add(row("q3", "answerable", List.of("C"), List.of(), 2));
        rows.add(row("q4", "out_of_scope", List.of(), List.of(hit("X")), 7));
        var summary = RetrievalEvaluation.summarize(rows, 3, "all");
        assertEquals(4, summary.questions());
        assertEquals(3, summary.eligibleQuestions());
        assertEquals(2.0 / 9, summary.precisionAtK(), 1e-12);
        assertEquals(2.0 / 3, summary.recallAtK(), 1e-12);
        assertEquals(2.0 / 3, summary.hitRateAtK(), 1e-12);
        assertEquals(0.5, summary.mrr(), 1e-12); // (1/2 + 1 + 0) / 3
        assertEquals(0.25, RetrievalEvaluation.summarize(rows, 3, "answerable").mrr(), 1e-12);
        assertEquals(1, RetrievalEvaluation.summarize(rows, 3, "documented_gap").mrr(), 1e-12);
        assertNull(RetrievalEvaluation.summarize(rows, 3, "out_of_scope").mrr());
        var latency = RetrievalEvaluation.latency(rows, 3, "all");
        assertEquals(4, latency.calls());
        assertEquals(5, latency.meanMillis()); // (3+8+2+7)/4
        assertNull(RetrievalEvaluation.summarize(List.of(), 3, "all").recallAtK());
    }

    @Test
    void retainsRanksScoresAndMeasurementKForDerivedResults() {
        var testCase = new RetrievalEvaluation.GoldenCase("q", "Question", "billing", "answerable", List.of("B"));
        var row = RetrievalEvaluation.evaluate(testCase, List.of(hit("X"), hit("B")), 1, 5, 12.5);
        assertEquals(1, row.retrieved().size());
        assertEquals(1, row.retrieved().get(0).rank());
        assertEquals(0.5, row.retrieved().get(0).similarity());
        assertEquals(5, row.measuredRequestK());
        assertEquals(12.5, row.measuredRetrievalMillis());
        assertEquals(List.of("B"), row.metrics().missingExpectedSections());
        assertThrows(IllegalArgumentException.class, () -> RetrievalEvaluation.evaluate(testCase, List.of(), 5, 3, 1));
    }

    @Test
    void readsActualDatasetWithoutUsingGenerationFactsAsRetrievalLabels() throws Exception {
        try (var input = getClass().getResourceAsStream("/evaluation/rag-golden-dataset.json")) {
            var cases = RetrievalEvaluation.loadDataset(input);
            assertEquals(16, cases.size());
            assertEquals(12, cases.stream().filter(item -> item.answerability().equals("answerable")).count());
            assertEquals(3, cases.stream().filter(item -> item.answerability().equals("documented_gap")).count());
            assertEquals(List.of("SC-01"), cases.get(12).expectedSections());
            assertTrue(cases.get(15).expectedSections().isEmpty());
        }
    }

    private static RetrievalEvaluation.QuestionResult row(String id, String group, List<String> expected,
                                                          List<RetrievalResult> ranking, double elapsed) {
        return RetrievalEvaluation.evaluate(new RetrievalEvaluation.GoldenCase(id, "Question", "billing", group, expected),
                ranking, 3, 3, elapsed);
    }

    private static RetrievalResult hit(String section) {
        return new RetrievalResult(new Chunk(section, "doc", "text", "test.md", 0, 4, List.of(section)), 0.5);
    }

    private static void assertScores(RetrievalMetrics.Scores scores, double precision, double recall, double hit, double rr) {
        assertEquals(precision, scores.precisionAtK(), 1e-12);
        assertEquals(recall, scores.recallAtK(), 1e-12);
        assertEquals(hit, scores.hitAtK(), 1e-12);
        assertEquals(rr, scores.reciprocalRank(), 1e-12);
    }
}
