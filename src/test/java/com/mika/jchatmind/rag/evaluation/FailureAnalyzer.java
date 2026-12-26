package com.mika.jchatmind.rag.evaluation;

import java.util.ArrayList;
import java.util.List;

import static com.mika.jchatmind.rag.evaluation.GenerationEvaluation.*;

/** Review signals, never a proof of causal attribution or a replacement for a human rater. */
public final class FailureAnalyzer {
    private FailureAnalyzer() {}

    public enum Label {
        RETRIEVAL_LABEL_MISS, CONTEXT_EVIDENCE_LOSS, GENERATION_FAILURE,
        UNSUPPORTED_GENERATION, GENERATION_QUALITY_CONCERN, INCORRECT_ABSTENTION,
        SUCCESSFUL_ABSTENTION, EVALUATION_FAILURE, UNKNOWN, NO_ISSUE_DETECTED
    }
    public enum Confidence { CONFIRMED_OBSERVATION, SUSPECTED, UNKNOWN }
    public record Diagnosis(Label label, Confidence confidence, String explanation, List<String> evidence) {}

    public static List<Diagnosis> analyze(CaseResult result, ContextEvaluation.Coverage coverage, String traceError) {
        List<Diagnosis> diagnoses = new ArrayList<>();
        if (coverage != null && !coverage.missingAtRetrieval().isEmpty()) {
            diagnoses.add(new Diagnosis(Label.RETRIEVAL_LABEL_MISS, Confidence.SUSPECTED,
                    "Expected labels are absent from this ranking. Retrieval may contribute, but alternative evidence may suffice.",
                    List.of("Missing=" + coverage.missingAtRetrieval(), "Retrieved=" + coverage.retrievedSections())));
        }
        if (coverage != null && !coverage.retrievedButOmitted().isEmpty()) {
            diagnoses.add(new Diagnosis(Label.CONTEXT_EVIDENCE_LOSS, Confidence.SUSPECTED,
                    "Annotated sections were retrieved but omitted. Label loss is confirmed; loss of necessary semantic evidence is not.",
                    List.of("Lost=" + coverage.retrievedButOmitted(), "Omitted chunks=" + coverage.omittedChunkIds())));
        }
        if (result.generationError() != null) {
            diagnoses.add(new Diagnosis(Label.GENERATION_FAILURE, Confidence.CONFIRMED_OBSERVATION,
                    "The RAG answer call failed. RagService does not expose a partial trace, so the failing internal stage is unknown.",
                    List.of(result.generationError())));
            diagnoses.add(unknown("No complete answer trace is available; retrieval/context/answer quality cannot be inferred."));
            return List.copyOf(diagnoses);
        }
        if (result.answer() == null) {
            diagnoses.add(unknown("Captured answer is missing; no answer-quality inference is possible."));
            return List.copyOf(diagnoses);
        }
        if (traceError != null) {
            diagnoses.add(new Diagnosis(Label.EVALUATION_FAILURE, Confidence.CONFIRMED_OBSERVATION,
                    "The captured trace is inconsistent. Downstream semantic attribution is withheld.", List.of(traceError)));
            diagnoses.add(unknown("An inconsistent trace cannot establish the evidence the generator received."));
            return List.copyOf(diagnoses);
        }
        if (!EndToEndEvaluation.validJudge(result)) {
            diagnoses.add(new Diagnosis(Label.EVALUATION_FAILURE, Confidence.CONFIRMED_OBSERVATION,
                    "Judge evaluation is missing or invalid; this is not evidence that the RAG answer is wrong.",
                    List.of(result.judge() == null ? "No judge outcome" : String.valueOf(result.judge().error()))));
            diagnoses.add(unknown("Semantic answer quality is unassessed by a validated judge response."));
            return List.copyOf(diagnoses);
        }
        var judge = result.judge().judgment();
        var unsupported = judge.claims().stream().filter(claim -> !claim.status().equals("supported")).toList();
        if (!unsupported.isEmpty()) {
            diagnoses.add(new Diagnosis(Label.UNSUPPORTED_GENERATION, Confidence.SUSPECTED,
                    "The validated judge flags unsupported or contradicted assertions; semantic decisions still require review.",
                    unsupported.stream().map(claim -> claim.status() + ": " + claim.text() + "; sources=" + claim.sourceIds()
                            + "; reason=" + claim.explanation()).toList()));
        }
        List<String> concerns = new ArrayList<>();
        if (judge.answerCorrectness().score() != null && judge.answerCorrectness().score() < 1) {
            concerns.add("Judge correctness=" + judge.answerCorrectness().score() + "; " + judge.answerCorrectness().explanation());
        }
        judge.facts().stream().filter(fact -> !fact.covered()).forEach(fact ->
                concerns.add("Missing fact: " + result.testCase().requiredFacts().get(fact.index()) + "; " + fact.explanation()));
        judge.forbidden().stream().filter(ForbiddenClaim::detected).forEach(claim ->
                concerns.add("Forbidden assertion: " + result.testCase().forbiddenClaims().get(claim.index()) + "; " + claim.explanation()));
        if (!concerns.isEmpty()) {
            diagnoses.add(new Diagnosis(Label.GENERATION_QUALITY_CONCERN, Confidence.SUSPECTED,
                    "Judge-reported correctness/annotation concerns warrant review. A score below 1 is a review signal, not a calibrated failure cutoff.",
                    List.copyOf(concerns)));
        }
        boolean expectedAbstention = !result.testCase().answerability().equals("answerable");
        if (judge.abstained() != expectedAbstention) {
            diagnoses.add(new Diagnosis(Label.INCORRECT_ABSTENTION, Confidence.SUSPECTED,
                    "Judge-classified abstention disagrees with expected answerability; verify the classification manually.",
                    List.of("Expected=" + result.testCase().answerability(), "Judge abstained=" + judge.abstained(),
                            judge.abstentionAccuracy().explanation())));
        } else if (expectedAbstention) {
            diagnoses.add(new Diagnosis(Label.SUCCESSFUL_ABSTENTION, Confidence.SUSPECTED,
                    "Judge-classified abstention matches the policy-gap/out-of-scope annotation; this does not prove all claims are correct.",
                    List.of("Expected=" + result.testCase().answerability(), "Judge abstained=true")));
        }
        if (diagnoses.isEmpty()) {
            diagnoses.add(new Diagnosis(Label.NO_ISSUE_DETECTED, Confidence.CONFIRMED_OBSERVATION,
                    "These checks found no issue. Complete semantic evidence and answer correctness are not proven.",
                    List.of("No label loss or validated-judge concern detected")));
        }
        return List.copyOf(diagnoses);
    }

    private static Diagnosis unknown(String explanation) {
        return new Diagnosis(Label.UNKNOWN, Confidence.UNKNOWN, explanation, List.of("No definitive causal attribution"));
    }
}
