package com.mika.jchatmind.rag.evaluation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mika.jchatmind.rag.*;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

import java.util.List;

import static com.mika.jchatmind.rag.evaluation.GenerationEvaluation.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class GenerationEvaluationTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final ChatModel model = mock(ChatModel.class);
    private final GenerationJudge judge = new GenerationJudge(ChatClient.create(model));
    private final GoldenCase testCase = new GoldenCase("T", "Which contracts?", "billing", "answerable", List.of("BR-02"),
            List.of("Active contracts are billed."), List.of("Draft contracts are billed."));

    private RagAnswer answer(String text, List<String> valid, List<String> invalid) {
        String content = "Only Active contracts are billed.";
        var chunk = new Chunk("chunk", "doc", content, "test.md", 0, content.length(), List.of("BR-02"));
        var results = List.of(new RetrievalResult(chunk, 0.8));
        var context = new ContextBuilder(2000).build(results);
        return new RagAnswer(testCase.question(), text, results, context, new RagPromptBuilder().build(testCase.question(), context),
                valid, invalid, 1, 2, false);
    }

    private RagAnswer answer() { return answer("Active contracts are billed [S1].", List.of("S1"), List.of()); }
    private Metric metric(Double score) { return new Metric(score, "Brief evidence explanation."); }
    private ObjectNode validJson() {
        return mapper.valueToTree(new Judgment(metric(1.0), metric(1.0), metric(1.0), metric(1.0), metric(1.0), metric(1.0), false,
                List.of(new Fact(0, true, "Same meaning.")),
                List.of(new Claim("Active contracts are billed", "supported", List.of("S1"), "Stated in S1.")),
                List.of(new ForbiddenClaim(0, false, "Not asserted.")),
                List.of(new Citation("S1", "Active contracts are billed", true, "S1 supports this claim."))));
    }

    private JudgeOutcome evaluate(ObjectNode json, GoldenCase testCase, RagAnswer answer) throws Exception {
        when(model.call(any(Prompt.class))).thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(mapper.writeValueAsString(json))))));
        return judge.judge(testCase, answer);
    }

    @Test
    void judgesCapturedAnswerWithActualContextAndSeparateStructuredPrompt() throws Exception {
        var outcome = evaluate(validJson(), testCase, answer());
        assertNull(outcome.error());
        assertNotNull(outcome.judgment());
        var prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(model, times(1)).call(prompt.capture());
        assertEquals(GenerationJudge.SYSTEM, prompt.getValue().getSystemMessage().getText());
        var input = mapper.readTree(prompt.getValue().getUserMessage().getText());
        assertEquals(answer().answer(), input.get("generatedAnswer").asText());
        assertEquals(answer().context().text(), input.get("suppliedContext").asText());
        assertEquals("answerable", input.get("expectedAnswerability").asText());
        assertEquals(1, input.get("requiredFacts").size());
        assertEquals(1, input.get("forbiddenClaims").size());
    }

    @Test
    void computesCompletenessAtAnnotationGranularityAndReportsMissingFact() throws Exception {
        var twoFacts = new GoldenCase("T", testCase.question(), "billing", "answerable", List.of("BR-02"),
                List.of("Active contracts are billed.", "The plan must be configured and the customer must exist."), testCase.forbiddenClaims());
        var json = validJson();
        json.set("facts", mapper.valueToTree(List.of(new Fact(0, true, "Present."), new Fact(1, false, "Compound fact incomplete."))));
        json.set("completeness", mapper.valueToTree(metric(0.5)));
        var outcome = evaluate(json, twoFacts, answer());
        assertNull(outcome.error());
        assertEquals(List.of(twoFacts.requiredFacts().get(1)), annotatedFacts(twoFacts, outcome.judgment(), false));
        assertEquals(0.5, metrics(new CaseResult(twoFacts, answer(), null, 3, outcome)).get("completeness"));
    }

    @Test
    void emptyClaimFactAndCitationDenominatorsAreUndefined() throws Exception {
        var noFacts = new GoldenCase("T", testCase.question(), "billing", "answerable", List.of(), List.of(), List.of());
        var json = validJson();
        for (String field : List.of("facts", "claims", "forbidden", "citations")) json.putArray(field);
        for (String field : List.of("completeness", "faithfulness", "citationSupport")) json.set(field, mapper.valueToTree(metric(null)));
        var captured = answer("I cannot answer.", List.of(), List.of());
        var outcome = evaluate(json, noFacts, captured);
        assertNull(outcome.error());
        var metrics = metrics(new CaseResult(noFacts, captured, null, 3, outcome));
        assertNull(metrics.get("completeness"));
        assertNull(metrics.get("faithfulness"));
        assertNull(metrics.get("citationValidity"));
        assertNull(metrics.get("citationSupport"));
    }

    @Test
    void contradictionAndForbiddenClaimAreNotGrounded() throws Exception {
        var json = validJson();
        json.set("claims", mapper.valueToTree(List.of(new Claim("Draft contracts are billed", "contradicted", List.of("S1"), "Only Active contracts are billed."))));
        json.set("forbidden", mapper.valueToTree(List.of(new ForbiddenClaim(0, true, "It asserts the forbidden rule."))));
        json.set("citations", mapper.valueToTree(List.of(new Citation("S1", "Draft contracts are billed", false, "S1 contradicts this."))));
        json.set("facts", mapper.valueToTree(List.of(new Fact(0, false, "Not expressed."))));
        for (String field : List.of("answerCorrectness", "completeness", "faithfulness", "citationSupport")) json.set(field, mapper.valueToTree(metric(0.0)));
        var outcome = evaluate(json, testCase, answer("Draft contracts are billed [S1].", List.of("S1"), List.of()));
        assertNull(outcome.error());
        assertEquals("contradicted", outcome.judgment().claims().get(0).status());
        assertTrue(outcome.judgment().forbidden().get(0).detected());
    }

    @Test
    void unknownCitationsHaveDeterministicZeroValidityAndCannotReceiveSupport() throws Exception {
        var json = validJson();
        json.set("citations", mapper.valueToTree(List.of(new Citation("S99", "Active contracts are billed", false, "Unknown source."))));
        json.set("citationSupport", mapper.valueToTree(metric(0.0)));
        var captured = answer("Active contracts are billed [S99].", List.of(), List.of("S99"));
        assertEquals(0, citationValidity(captured));
        assertNull(evaluate(json, testCase, captured).error());
        ((ObjectNode) json.get("citations").get(0)).put("supported", true);
        assertNotNull(evaluate(json, testCase, captured).error());
    }

    @Test
    void recordsInvalidJsonAndModelFailuresWithoutSemanticScores() {
        when(model.call(any(Prompt.class))).thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("not JSON")))));
        var malformed = judge.judge(testCase, answer());
        assertNull(malformed.judgment());
        assertNotNull(malformed.error());
        assertEquals("not JSON", malformed.rawResponse());
        when(model.call(any(Prompt.class))).thenThrow(new IllegalStateException("model unavailable"));
        var failure = judge.judge(testCase, answer());
        assertNull(failure.rawResponse());
        assertTrue(failure.error().contains("model unavailable"));
        var metrics = metrics(new CaseResult(testCase, answer(), null, 3, failure));
        assertNull(metrics.get("answerCorrectness"));
        assertEquals(1, metrics.get("citationValidity"));
    }

    @Test
    void rejectsMissingFieldsOutOfRangeScoresAndInconsistentRatios() throws Exception {
        var missing = validJson(); missing.remove("facts");
        assertNotNull(evaluate(missing, testCase, answer()).error());
        var range = validJson(); ((ObjectNode) range.get("answerCorrectness")).put("score", 2);
        assertNotNull(evaluate(range, testCase, answer()).error());
        var inconsistent = validJson(); ((ObjectNode) inconsistent.get("completeness")).put("score", 0);
        assertNotNull(evaluate(inconsistent, testCase, answer()).error());
        var absentFact = validJson(); absentFact.putArray("facts");
        assertNotNull(evaluate(absentFact, testCase, answer()).error());
        var coercion = validJson(); ((ObjectNode) coercion.get("faithfulness")).put("score", "1");
        assertNotNull(evaluate(coercion, testCase, answer()).error());
    }

    @Test
    void rejectsInventedClaimTextMissingCitationsAndUnknownEvidence() throws Exception {
        var invented = validJson(); ((ObjectNode) invented.get("claims").get(0)).put("text", "Invented text");
        assertNotNull(evaluate(invented, testCase, answer()).error());
        var missingCitation = validJson(); missingCitation.putArray("citations");
        assertNotNull(evaluate(missingCitation, testCase, answer()).error());
        var unknownSource = validJson(); ((ObjectNode) unknownSource.get("claims").get(0)).putArray("sourceIds").add("S99");
        assertNotNull(evaluate(unknownSource, testCase, answer()).error());
    }

    @Test
    void aggregatesDefinedMetricsOnlyAndRetainsFailureDenominators() throws Exception {
        var good = new CaseResult(testCase, answer(), null, 3, evaluate(validJson(), testCase, answer()));
        var bad = new CaseResult(testCase, answer(), null, 3, new JudgeOutcome(null, "bad", "invalid JSON", 5, "system", "input"));
        var generationFailure = new CaseResult(testCase, null, "model failure", 3, null);
        var summary = aggregate(List.of(good, bad, generationFailure), "all");
        assertEquals(1, summary.generationErrors());
        assertEquals(1, summary.judgeErrors());
        var correctness = summary.metrics().get(0);
        assertEquals(1, correctness.definedCases());
        assertEquals(2, correctness.undefinedCases());
        assertEquals(1, correctness.mean());
    }

    @Test
    void abstentionAccuracyDependsOnAnswerabilityRatherThanCorrectness() throws Exception {
        var gap = new GoldenCase("T", testCase.question(), "gap", "documented_gap", List.of(), testCase.requiredFacts(), testCase.forbiddenClaims());
        var json = validJson(); json.put("abstained", true);
        assertNull(evaluate(json, gap, answer()).error());
        // The same declared abstention is a mismatch for an answerable question.
        assertNotNull(evaluate(json, testCase, answer()).error());
    }
}
