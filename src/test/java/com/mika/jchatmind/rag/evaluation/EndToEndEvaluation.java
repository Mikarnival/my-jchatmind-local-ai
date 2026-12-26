package com.mika.jchatmind.rag.evaluation;

import com.mika.jchatmind.rag.RagAnswer;

import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;

import static com.mika.jchatmind.rag.evaluation.GenerationEvaluation.*;

/** Joins observations already present in ONE RagAnswer, never separately reruns retrieval/context packing. */
public final class EndToEndEvaluation {
    private EndToEndEvaluation() {}

    public record Detail(CaseResult captured, RetrievalEvaluation.QuestionResult retrieval,
                         ContextEvaluation.Coverage context, String traceError, String judgeStatus,
                         Map<String, Double> generationMetrics, List<FailureAnalyzer.Diagnosis> diagnoses) {}

    public static boolean validJudge(CaseResult result) {
        return result.answer() != null && result.generationError() == null
                && result.judge() != null && result.judge().error() == null && result.judge().judgment() != null;
    }

    public static Detail evaluate(CaseResult result, int requestedK) {
        if (requestedK <= 0) throw new IllegalArgumentException("Requested K must be positive");
        RetrievalEvaluation.QuestionResult retrieval = null;
        ContextEvaluation.Coverage coverage = null;
        String traceError = null;
        if (result.answer() != null) {
            var testCase = result.testCase();
            var answer = result.answer();
            try {
                if (!testCase.question().equals(answer.question())) throw new IllegalArgumentException("Question/answer mismatch");
                retrieval = RetrievalEvaluation.evaluate(new RetrievalEvaluation.GoldenCase(testCase.id(), testCase.question(),
                                testCase.category(), testCase.answerability(), testCase.expectedSections()),
                        answer.retrievalResults(), requestedK, requestedK, answer.retrievalMillis());
                coverage = ContextEvaluation.evaluate(testCase.expectedSections(), answer);
            } catch (IllegalArgumentException failure) {
                traceError = failure.getMessage();
            }
        }
        String status = result.answer() == null ? "NOT_ATTEMPTED" : traceError != null ? "TRACE_INVALID"
                : result.judge() == null ? "MISSING" : validJudge(result) ? "VALIDATED" : "INVALID";
        // Never allow an invalid judge/trace to supply semantic scores, even if a partial judgment survived.
        var effective = semanticResult(result, traceError == null && validJudge(result));
        return new Detail(result, retrieval, coverage, traceError, status, metrics(effective),
                FailureAnalyzer.analyze(result, coverage, traceError));
    }

    static CaseResult semanticResult(CaseResult result, boolean usable) {
        if (usable) return result;
        return new CaseResult(result.testCase(), result.answer(), result.generationError(), result.generationAttemptMillis(),
                result.judge() == null ? null : new JudgeOutcome(null, result.judge().rawResponse(),
                        result.judge().error() == null ? "Judge or trace unavailable for semantic analysis" : result.judge().error(),
                        result.judge().judgeMillis(), result.judge().systemPrompt(), result.judge().userPrompt()));
    }

    /** Live boundary: exactly one generation attempt, then judge that very same immutable answer. */
    public static CaseResult capture(GoldenCase testCase, Function<GoldenCase, RagAnswer> generator,
                                     BiFunction<GoldenCase, RagAnswer, JudgeOutcome> judge) {
        long start = System.nanoTime();
        RagAnswer answer;
        try {
            answer = generator.apply(testCase);
            if (answer == null) throw new IllegalStateException("No RagAnswer returned");
        } catch (Exception failure) {
            return new CaseResult(testCase, null, failure.getClass().getSimpleName() + ": " + failure.getMessage(),
                    elapsed(start), null);
        }
        double attemptMillis = elapsed(start);
        JudgeOutcome outcome;
        long judgeStart = System.nanoTime();
        try {
            outcome = judge.apply(testCase, answer);
            if (outcome == null) throw new IllegalStateException("No judge outcome returned");
        } catch (Exception failure) {
            outcome = new JudgeOutcome(null, null, failure.getClass().getSimpleName() + ": " + failure.getMessage(),
                    elapsed(judgeStart), "", "");
        }
        return new CaseResult(testCase, answer, null, attemptMillis, outcome);
    }

    private static double elapsed(long start) { return (System.nanoTime() - start) / 1_000_000.0; }
}
