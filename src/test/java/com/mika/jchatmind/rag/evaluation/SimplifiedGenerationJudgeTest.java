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
import java.util.Map;

import static com.mika.jchatmind.rag.evaluation.GenerationEvaluation.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class SimplifiedGenerationJudgeTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final ChatModel model = mock(ChatModel.class);
    private final SimplifiedGenerationJudge judge = new SimplifiedGenerationJudge(ChatClient.create(model));
    private final GoldenCase testCase = new GoldenCase("T", "Which contracts?", "billing", "answerable", List.of("BR-02"),
            List.of("Contract must be Active."), List.of("All contracts are billed."));

    private RagAnswer answer(String text, List<String> valid, List<String> invalid) {
        String content = "Only Active contracts are billed.";
        var chunk = new Chunk("chunk", "doc", content, "test.md", 0, content.length(), List.of("BR-02"));
        var results = List.of(new RetrievalResult(chunk, 0.8));
        var context = new ContextBuilder(2000).build(results);
        return new RagAnswer(testCase.question(), text, results, context, new RagPromptBuilder().build(testCase.question(), context),
                valid, invalid, 1, 2, false);
    }
    private RagAnswer answer() { return answer("Active status is required [S1].", List.of("S1"), List.of()); }
    private ObjectNode decisions() {
        return mapper.valueToTree(new SimplifiedGenerationJudge.Decisions(0.75, 1, "answer",
                Map.of("F0", true), Map.of("X0", false),
                Map.of("A1", List.of(new SimplifiedGenerationJudge.ClaimDecision("Only active contracts qualify", "supported", List.of("S1")))),
                List.of(new SimplifiedGenerationJudge.CitationDecision("S1", "A1", "An Active contract is required", true)),
                "Eligibility is supported; no universal billing rule is asserted."));
    }
    private JudgeOutcome evaluate(ObjectNode json, GoldenCase testCase, RagAnswer answer) throws Exception {
        when(model.call(any(Prompt.class))).thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage(mapper.writeValueAsString(json))))));
        return judge.judge(testCase, answer);
    }

    @Test
    void acceptsAnchoredParaphrasesAndComputesRatiosWithoutModelArithmetic() throws Exception {
        var outcome = evaluate(decisions(), testCase, answer());
        assertNull(outcome.error());
        var metrics = metrics(new CaseResult(testCase, answer(), null, 3, outcome));
        assertEquals(0.75, metrics.get("answerCorrectness"));
        assertEquals(1, metrics.get("completeness"));
        assertEquals(1, metrics.get("faithfulness"));
        assertEquals(1, metrics.get("citationSupport"));
        var sent = ArgumentCaptor.forClass(Prompt.class);
        verify(model, times(1)).call(sent.capture());
        var input = mapper.readTree(sent.getValue().getUserMessage().getText());
        assertEquals(answer().answer(), input.get("ANSWER").asText());
        assertEquals(answer().context().text(), input.get("suppliedContext").asText());
        assertEquals("Contract must be Active.", input.get("requiredFacts").get("F0").asText());
        assertFalse(outcome.rawResponse().contains("completeness"));
    }

    @Test
    void schemaAndValidationRequireExactlyTheKnownAnnotationKeys() throws Exception {
        var two = new GoldenCase("T", testCase.question(), "billing", "answerable", List.of(),
                List.of("Contract must be Active.", "The plan and customer must exist."), testCase.forbiddenClaims());
        var schema = judge.schema(two, answer());
        assertEquals(2, schema.get("properties").get("facts").get("required").size());
        var json = decisions(); ((ObjectNode) json.get("facts")).put("F1", false);
        var outcome = evaluate(json, two, answer());
        assertNull(outcome.error());
        assertEquals(0.5, metrics(new CaseResult(two, answer(), null, 3, outcome)).get("completeness"));
        ((ObjectNode) json.get("facts")).put("F99", true);
        assertNotNull(evaluate(json, two, answer()).error());
        ((ObjectNode) json.get("facts")).remove("F99"); ((ObjectNode) json.get("facts")).remove("F1");
        assertNotNull(evaluate(json, two, answer()).error());
    }

    @Test
    void missingOrUnknownAnswerUnitsRemainErrors() throws Exception {
        var json = decisions(); json.putObject("claims");
        assertNotNull(evaluate(json, testCase, answer()).error());
        json = decisions(); ((ObjectNode) json.get("claims")).set("A99", json.get("claims").get("A1"));
        assertNotNull(evaluate(json, testCase, answer()).error());
    }

    @Test
    void handlesNonFactualUnitsAndUndefinedDenominators() throws Exception {
        var captured = answer("I cannot answer.", List.of(), List.of());
        var noAnnotations = new GoldenCase("T", testCase.question(), "gap", "documented_gap", List.of(), List.of(), List.of());
        var json = decisions(); json.put("response", "policy_unspecified");
        json.putObject("facts"); json.putObject("forbidden"); json.putArray("citations");
        json.set("claims", mapper.valueToTree(Map.of("A1", List.of(new SimplifiedGenerationJudge.ClaimDecision("Declines answer", "not_factual", List.of())))));
        var outcome = evaluate(json, noAnnotations, captured);
        assertNull(outcome.error());
        var metrics = metrics(new CaseResult(noAnnotations, captured, null, 3, outcome));
        assertNull(metrics.get("completeness"));
        assertNull(metrics.get("faithfulness"));
        assertNull(metrics.get("citationSupport"));
        assertNull(metrics.get("citationValidity"));
        assertEquals(1, metrics.get("abstentionAccuracy"));
    }

    @Test
    void keepsUnsupportedAndContradictedClaimsInFaithfulnessDenominator() throws Exception {
        var json = decisions();
        json.set("claims", mapper.valueToTree(Map.of("A1", List.of(
                new SimplifiedGenerationJudge.ClaimDecision("Claim one", "supported", List.of("S1")),
                new SimplifiedGenerationJudge.ClaimDecision("Claim two", "unsupported", List.of()),
                new SimplifiedGenerationJudge.ClaimDecision("Claim three", "contradicted", List.of("S1"))))));
        var outcome = evaluate(json, testCase, answer());
        assertNull(outcome.error());
        assertEquals(1.0 / 3, metrics(new CaseResult(testCase, answer(), null, 3, outcome)).get("faithfulness"));
        // A valid anchor is traceability, not proof that a paraphrase is semantically correct.
    }

    @Test
    void rejectsUnknownEvidenceAndMissingCitationDecisions() throws Exception {
        var json = decisions(); ((ObjectNode) json.get("claims").get("A1").get(0)).putArray("sources").add("S99");
        assertNotNull(evaluate(json, testCase, answer()).error());
        json = decisions(); json.putArray("citations");
        assertNotNull(evaluate(json, testCase, answer()).error());
    }

    @Test
    void invalidCitationCanBeEvaluatedButCannotBeSupported() throws Exception {
        var captured = answer("Active status is required [S99].", List.of(), List.of("S99"));
        var json = decisions(); var citation = (ObjectNode) json.get("citations").get(0);
        citation.put("source", "S99"); citation.put("supported", false);
        assertNull(evaluate(json, testCase, captured).error());
        assertEquals(0, citationValidity(captured));
        citation.put("supported", true);
        assertNotNull(evaluate(json, testCase, captured).error());
    }

    @Test
    void malformedJsonMissingFieldsAndWrongTypesAreNotScores() throws Exception {
        when(model.call(any(Prompt.class))).thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("not JSON")))));
        assertNotNull(judge.judge(testCase, answer()).error());
        var json = decisions(); json.remove("forbidden");
        assertNotNull(evaluate(json, testCase, answer()).error());
        json = decisions(); json.put("correctness", 2);
        assertNotNull(evaluate(json, testCase, answer()).error());
        json = decisions(); ((ObjectNode) json.get("facts")).put("F0", "true");
        assertNotNull(evaluate(json, testCase, answer()).error());
    }

    @Test
    void modelFailureIsRecordedWithoutRepairOrRegeneration() {
        when(model.call(any(Prompt.class))).thenThrow(new IllegalStateException("model unavailable"));
        var outcome = judge.judge(testCase, answer());
        assertNotNull(outcome.error());
        assertNull(outcome.judgment());
        assertNull(outcome.rawResponse());
        verify(model, times(1)).call(any(Prompt.class));
        assertNull(metrics(new CaseResult(testCase, answer(), null, 0, outcome)).get("faithfulness"));
    }

    @Test
    void policyUnspecifiedIsAbstentionEvenWhenTheExplanationIsSubstantive() throws Exception {
        var gap = new GoldenCase("T", testCase.question(), "gap", "documented_gap", testCase.expectedSections(),
                testCase.requiredFacts(), testCase.forbiddenClaims());
        var json = decisions(); json.put("response", "policy_unspecified");
        var outcome = evaluate(json, gap, answer());
        assertNull(outcome.error());
        assertTrue(outcome.judgment().abstained());
        assertEquals(1, metrics(new CaseResult(gap, answer(), null, 3, outcome)).get("abstentionAccuracy"));
        outcome = evaluate(json, testCase, answer());
        assertEquals(0, metrics(new CaseResult(testCase, answer(), null, 3, outcome)).get("abstentionAccuracy"));
        json.put("response", "unknown_category");
        assertNotNull(evaluate(json, testCase, answer()).error());
    }

    @Test
    void schemaRequiresUnitCoverageAndEvidenceForSupportedDecisions() throws Exception {
        var schema = judge.schema(testCase, answer());
        assertEquals("A1", schema.get("properties").get("claims").get("required").get(0).asText());
        var unit = schema.get("properties").get("claims").get("properties").get("A1");
        assertEquals(1, unit.get("minItems").asInt());
        assertEquals(1, unit.get("items").get("oneOf").get(0).get("properties").get("sources").get("minItems").asInt());
        var json = decisions(); ((ObjectNode) json.get("claims").get("A1").get(0)).putArray("sources");
        assertNotNull(evaluate(json, testCase, answer()).error());
    }
}
