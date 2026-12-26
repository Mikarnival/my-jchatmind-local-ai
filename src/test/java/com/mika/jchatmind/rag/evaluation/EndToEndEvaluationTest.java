package com.mika.jchatmind.rag.evaluation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mika.jchatmind.rag.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static com.mika.jchatmind.rag.evaluation.FailureAnalyzer.Label.*;
import static com.mika.jchatmind.rag.evaluation.GenerationEvaluation.*;
import static org.junit.jupiter.api.Assertions.*;

/** A-G are controlled static scenarios, not additional model experiments. */
class EndToEndEvaluationTest {
    @TempDir Path temp;

    private GoldenCase golden(List<String> expected, String answerability) {
        return new GoldenCase("T", "Which contracts are billed?", "fixture", answerability, expected,
                List.of("Only Active contracts are billed."), List.of("Draft contracts are billed."));
    }
    private GoldenCase golden() { return golden(List.of("BR-02"), "answerable"); }
    private List<RetrievalResult> ranking(String... sections) {
        List<RetrievalResult> hits = new ArrayList<>();
        for (int i = 0; i < sections.length; i++) {
            String text = "Only Active contracts are billed. Example section " + sections[i];
            hits.add(new RetrievalResult(new Chunk("C" + (i + 1), "DOC", text, "fixture.md", 0, text.length(),
                    List.of(sections[i])), 0.9 - i * 0.1));
        }
        return hits;
    }
    private RagAnswer answer(String text, List<RetrievalResult> ranking, int budget) {
        var context = new ContextBuilder(budget).build(ranking);
        return new RagAnswer(golden().question(), text, ranking, context, new RagPromptBuilder().build(golden().question(), context),
                text.contains("[S1]") ? List.of("S1") : List.of(), List.of(), 1, 2, context.sources().isEmpty());
    }
    private RagAnswer answer() { return answer("Only Active contracts are billed [S1].", ranking("BR-02"), 12000); }
    private Metric metric(Double score) { return new Metric(score, "Static fixture judgment; not a model observation."); }
    private Judgment judgment(double correctness, boolean factCovered, String claimStatus, boolean abstained) {
        var claims = claimStatus == null ? List.<Claim>of() : List.of(new Claim("Fixture atomic assertion", claimStatus,
                claimStatus.equals("unsupported") ? List.of() : List.of("S1"), "Static controlled evidence decision."));
        return new Judgment(metric(correctness), metric(claimStatus == null ? null : claimStatus.equals("supported") ? 1.0 : 0.0),
                metric(factCovered ? 1.0 : 0.0), metric(1.0), metric(1.0), metric(null), abstained,
                List.of(new Fact(0, factCovered, "Controlled fact coverage.")), claims,
                List.of(new ForbiddenClaim(0, correctness == 0, "Controlled forbidden assertion.")), List.of());
    }
    private CaseResult result(GoldenCase testCase, RagAnswer answer, Judgment judgment) {
        return new CaseResult(testCase, answer, null, 3, new JudgeOutcome(judgment, "static", null, 4, "fixture", "fixture"));
    }
    private CaseResult good() { return result(golden(), answer(), judgment(1, true, "supported", false)); }
    private List<FailureAnalyzer.Label> labels(EndToEndEvaluation.Detail row) {
        return row.diagnoses().stream().map(FailureAnalyzer.Diagnosis::label).toList();
    }

    @Test
    void scenarioACompleteRetrievalContextAndGoodGenerationHaveNoDetectedIssue() {
        var row = EndToEndEvaluation.evaluate(good(), 3);
        assertEquals(1.0, row.retrieval().metrics().recallAtK());
        assertEquals(1.0, row.context().contextSectionCoverage());
        assertEquals("VALIDATED", row.judgeStatus());
        assertEquals(List.of(NO_ISSUE_DETECTED), labels(row));
    }

    @Test
    void scenarioBMissingExpectedLabelsAreSuspectedEvenWhenAlternativeEvidenceSupportsAnswer() {
        var captured = answer("Only Active contracts are billed [S1].", ranking("CL-02"), 12000);
        var row = EndToEndEvaluation.evaluate(result(golden(), captured, judgment(1, true, "supported", false)), 3);
        assertEquals(List.of("BR-02"), row.context().missingAtRetrieval());
        assertEquals(List.of(RETRIEVAL_LABEL_MISS), labels(row));
        assertEquals(FailureAnalyzer.Confidence.SUSPECTED, row.diagnoses().get(0).confidence());
        assertFalse(row.diagnoses().get(0).evidence().isEmpty());
        assertEquals(1.0, row.generationMetrics().get("faithfulness"));
    }

    @Test
    void scenarioCActualContextBuilderDropsRetrievedExpectedSectionUnderBudget() {
        var ranking = ranking("CL-01", "BR-02");
        int firstEntrySize = new ContextBuilder(12000).build(ranking.subList(0, 1)).text().length();
        var captured = answer("Only Active contracts are billed [S1].", ranking, firstEntrySize);
        var row = EndToEndEvaluation.evaluate(result(golden(), captured, judgment(1, true, "supported", false)), 3);
        assertEquals(1.0, row.context().retrievalSectionRecall());
        assertEquals(0.0, row.context().contextSectionCoverage());
        assertEquals(List.of("BR-02"), row.context().retrievedButOmitted());
        assertEquals(List.of("C2"), row.context().omittedChunkIds());
        assertTrue(labels(row).contains(CONTEXT_EVIDENCE_LOSS));
        assertFalse(labels(row).contains(RETRIEVAL_LABEL_MISS));
    }

    @Test
    void scenarioDCompleteSectionCoverageCanCoexistWithIncorrectAnswer() {
        var captured = answer("Draft contracts are billed [S1].", ranking("BR-02"), 12000);
        var row = EndToEndEvaluation.evaluate(result(golden(), captured, judgment(0, false, "contradicted", false)), 3);
        assertEquals(1.0, row.context().contextSectionCoverage());
        assertTrue(labels(row).contains(GENERATION_QUALITY_CONCERN));
        assertTrue(labels(row).contains(UNSUPPORTED_GENERATION));
        assertFalse(labels(row).contains(RETRIEVAL_LABEL_MISS));
        assertEquals(0.0, row.generationMetrics().get("completeness"));
    }

    @Test
    void scenarioEUnsupportedAssertionIsAJudgeDependentSignal() {
        var captured = answer("There is a 30-day deadline.", ranking("BR-02"), 12000);
        var row = EndToEndEvaluation.evaluate(result(golden(), captured, judgment(0.5, false, "unsupported", false)), 3);
        assertTrue(labels(row).contains(UNSUPPORTED_GENERATION));
        assertEquals(0.0, row.generationMetrics().get("faithfulness"));
        assertTrue(row.diagnoses().stream().allMatch(d -> d.confidence() == FailureAnalyzer.Confidence.SUSPECTED));
    }

    @Test
    void scenarioFInvalidJudgeIsNotAnIncorrectAnswerEvenWithPartialJudgment() {
        var invalid = new CaseResult(golden(), answer(), null, 3,
                new JudgeOutcome(judgment(0, false, "contradicted", true), "bad json", "Invalid JSON", 4, "fixture", "fixture"));
        var row = EndToEndEvaluation.evaluate(invalid, 3);
        assertEquals(List.of(EVALUATION_FAILURE, UNKNOWN), labels(row));
        assertEquals("INVALID", row.judgeStatus());
        assertNull(row.generationMetrics().get("answerCorrectness"));
        assertNull(row.generationMetrics().get("faithfulness"));
        assertEquals(1.0, row.generationMetrics().get("citationValidity"));
        var report = EndToEndEvaluationReport.build(Map.of(), List.of(invalid), 3);
        assertEquals(0, report.generationAggregates().get(0).metrics().get(0).definedCases());
    }

    @Test
    void scenarioGAppropriateOutOfScopeAbstentionHasUndefinedLabelScores() {
        var captured = answer("This question is outside the billing knowledge scope.", ranking("BR-02"), 12000);
        var row = EndToEndEvaluation.evaluate(result(golden(List.of(), "out_of_scope"), captured, judgment(1, true, null, true)), 3);
        assertEquals(List.of(SUCCESSFUL_ABSTENTION), labels(row));
        assertNull(row.context().retrievalSectionRecall());
        assertNull(row.context().contextSectionCoverage());
        assertNull(row.retrieval().metrics().recallAtK());
        assertNull(row.generationMetrics().get("faithfulness"));
        assertNull(row.generationMetrics().get("citationValidity"));
    }

    @Test
    void emptyRankingWithExpectedLabelsIsZeroCoverageNotUndefinedOrGenerationFailure() {
        var captured = answer(RagService.INSUFFICIENT_CONTEXT, List.of(), 12000);
        var row = EndToEndEvaluation.evaluate(result(golden(), captured, judgment(0, false, null, true)), 3);
        assertEquals(0.0, row.context().retrievalSectionRecall());
        assertEquals(0.0, row.context().contextSectionCoverage());
        assertTrue(labels(row).contains(INCORRECT_ABSTENTION));
        assertFalse(labels(row).contains(GENERATION_FAILURE));
        assertTrue(row.captured().answer().generationSkipped());
    }

    @Test
    void setBasedCoverageDeduplicatesExpectedAndRetrievedLabels() {
        var captured = answer("Only Active contracts are billed [S1].", ranking("BR-02", "BR-02"), 12000);
        var coverage = ContextEvaluation.evaluate(List.of("BR-02", "BR-02", "SC-02"), captured);
        assertEquals(0.5, coverage.retrievalSectionRecall());
        assertEquals(0.5, coverage.contextSectionCoverage());
        assertEquals(List.of("SC-02"), coverage.missingAtRetrieval());
        assertEquals(List.of("BR-02"), coverage.retrievedSections());
    }

    @Test
    void omittedDuplicateSectionChunkDoesNotMeanSectionEvidenceLoss() {
        var ranking = ranking("BR-02", "BR-02");
        int firstSize = new ContextBuilder(12000).build(ranking.subList(0, 1)).text().length();
        var coverage = ContextEvaluation.evaluate(List.of("BR-02"), answer("Answer.", ranking, firstSize));
        assertEquals(List.of("C2"), coverage.omittedChunkIds());
        assertTrue(coverage.retrievedButOmitted().isEmpty());
        assertEquals(1.0, coverage.contextSectionCoverage());
    }

    @Test
    void mismatchedSourceMetadataInvalidatesTraceAndSuppressesSemanticAttribution() {
        var original = answer();
        var context = new ContextBuilder.Context(original.context().text(),
                List.of(new ContextBuilder.Source("S1", "C1", "DOC", List.of("SC-99"), "fixture.md")), List.of(), 12000);
        var captured = new RagAnswer(original.question(), original.answer(), original.retrievalResults(), context, original.prompt(),
                original.citedSourceIds(), List.of(), 1, 2, false);
        var row = EndToEndEvaluation.evaluate(result(golden(), captured, judgment(0, false, "unsupported", false)), 3);
        assertEquals("TRACE_INVALID", row.judgeStatus());
        assertEquals(List.of(EVALUATION_FAILURE, UNKNOWN), labels(row));
        assertNull(row.generationMetrics().get("faithfulness"));
        assertNull(row.context());
    }

    @Test
    void differentPromptContextAndUnaccountedChunksAreRejected() {
        var original = answer();
        var captured = new RagAnswer(original.question(), original.answer(), original.retrievalResults(), original.context(),
                new RagPromptBuilder.RagPrompt("system", "unrelated prompt"), List.of("S1"), List.of(), 1, 2, false);
        assertThrows(IllegalArgumentException.class, () -> ContextEvaluation.evaluate(List.of("BR-02"), captured));
        var absent = new ContextBuilder.Context("", List.of(), List.of(), 12000);
        var unaccounted = new RagAnswer(original.question(), original.answer(), original.retrievalResults(), absent,
                new RagPromptBuilder().build(original.question(), absent), List.of(), List.of(), 1, 2, false);
        assertThrows(IllegalArgumentException.class, () -> ContextEvaluation.evaluate(List.of("BR-02"), unaccounted));
    }

    @Test
    void liveBoundaryGeneratesOnceAndJudgesTheSameAnswerInstance() {
        var captured = answer();
        var calls = new AtomicInteger();
        var judgeCalls = new AtomicInteger();
        var result = EndToEndEvaluation.capture(golden(), test -> { calls.incrementAndGet(); return captured; },
                (test, answer) -> {
                    judgeCalls.incrementAndGet();
                    assertSame(captured, answer);
                    return good().judge();
                });
        assertSame(captured, result.answer());
        assertEquals(1, calls.get());
        assertEquals(1, judgeCalls.get());
    }

    @Test
    void generationCallFailureHasUnknownPartialStagesAndNeverInvokesJudge() {
        var failed = EndToEndEvaluation.capture(golden(), test -> { throw new IllegalStateException("pipeline unavailable"); },
                (test, answer) -> { fail("Must not judge a failed generation"); return null; });
        var row = EndToEndEvaluation.evaluate(failed, 3);
        assertEquals(List.of(GENERATION_FAILURE, UNKNOWN), labels(row));
        assertNull(row.retrieval());
        assertNull(row.context());
        assertTrue(row.generationMetrics().values().stream().allMatch(java.util.Objects::isNull));
    }

    @Test
    void judgeCallFailureRetainsAnswerAndBecomesEvaluationFailure() {
        var captured = answer();
        var failed = EndToEndEvaluation.capture(golden(), test -> captured,
                (test, answer) -> { throw new IllegalStateException("judge unavailable"); });
        assertSame(captured, failed.answer());
        assertNull(failed.generationError());
        assertEquals(List.of(EVALUATION_FAILURE, UNKNOWN), labels(EndToEndEvaluation.evaluate(failed, 3)));
    }

    @Test
    void aggregationRetainsAnswerabilityGroupsCoverageAndUndefinedDenominators() {
        var scope = result(golden(List.of(), "out_of_scope"), answer("Outside scope.", ranking("BR-02"), 12000), judgment(1, true, null, true));
        var gap = result(golden(List.of("BR-02"), "documented_gap"), answer(), judgment(1, true, "supported", true));
        var report = EndToEndEvaluationReport.build(Map.of(), List.of(good(), scope, gap), 3);
        assertEquals(3, report.coverage().get(0).cases());
        assertEquals(2, report.coverage().get(0).contextSectionCoverage().definedCases());
        assertEquals(1, report.coverage().get(0).contextSectionCoverage().undefinedCases());
        assertEquals(1, report.coverage().get(2).cases());
        assertEquals(2L, report.diagnosticCaseCounts().get("SUCCESSFUL_ABSTENTION"));
        assertEquals(0, report.retrievalAggregates().get(3).eligibleQuestions());
        assertNull(report.retrievalAggregates().get(3).recallAtK());
    }

    @Test
    void reportsContainActualEvidenceAnswerValidationAndDiagnostics() throws Exception {
        var report = EndToEndEvaluationReport.write(temp, Map.of("mode", "fixture"), List.of(good()), 3);
        var json = new ObjectMapper().readTree(Files.readAllBytes(temp.resolve("end-to-end-evaluation.json")));
        assertEquals(answer().context().text(), json.at("/cases/0/captured/answer/context/text").asText());
        assertEquals("BR-02", json.at("/cases/0/context/suppliedSections/0").asText());
        assertEquals("VALIDATED", json.at("/cases/0/judgeStatus").asText());
        assertEquals("NO_ISSUE_DETECTED", json.at("/cases/0/diagnoses/0/label").asText());
        var markdown = Files.readString(temp.resolve("end-to-end-evaluation.md"));
        assertTrue(markdown.contains(answer().answer()));
        assertTrue(markdown.contains("section-label") || markdown.contains("Section-label"));
    }

    @Test
    void missingJudgeIsUnknownAndInvalidKIsRejected() {
        var noJudge = new CaseResult(golden(), answer(), null, 3, null);
        assertEquals(List.of(EVALUATION_FAILURE, UNKNOWN), labels(EndToEndEvaluation.evaluate(noJudge, 3)));
        assertThrows(IllegalArgumentException.class, () -> EndToEndEvaluation.evaluate(good(), 0));
        assertThrows(IllegalArgumentException.class, () -> ContextEvaluation.evaluate(null, answer()));
    }

    @Test
    void missingLabelsAndJudgeErrorsRemainSeparateSimultaneousSignals() {
        var captured = answer("Only Active contracts are billed [S1].", ranking("CL-02"), 12000);
        var invalid = new CaseResult(golden(), captured, null, 3, new JudgeOutcome(null, "invalid", "Invalid JSON", 4, "fixture", "fixture"));
        var row = EndToEndEvaluation.evaluate(invalid, 3);
        assertEquals(List.of(RETRIEVAL_LABEL_MISS, EVALUATION_FAILURE, UNKNOWN), labels(row));
        assertNull(row.generationMetrics().get("answerCorrectness"));
    }

    @Test
    void policyGapAnswerWithoutJudgeClassifiedAbstentionIsOnlyASuspectedMismatch() {
        var gap = result(golden(List.of("BR-02"), "documented_gap"), answer(), judgment(1, true, "supported", false));
        var row = EndToEndEvaluation.evaluate(gap, 3);
        assertEquals(List.of(INCORRECT_ABSTENTION), labels(row));
        assertEquals(FailureAnalyzer.Confidence.SUSPECTED, row.diagnoses().get(0).confidence());
        assertEquals(0.0, row.generationMetrics().get("abstentionAccuracy"));
    }
}
