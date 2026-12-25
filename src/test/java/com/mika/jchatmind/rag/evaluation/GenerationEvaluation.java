package com.mika.jchatmind.rag.evaluation;

import com.mika.jchatmind.rag.RagAnswer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/** Data and transparent arithmetic. Semantic decisions come from a separately validated judge. */
public final class GenerationEvaluation {
    private GenerationEvaluation() {}

    public record GoldenCase(String id, String question, String category, String answerability,
                             List<String> expectedSections, List<String> requiredFacts, List<String> forbiddenClaims) {
        public GoldenCase {
            new RetrievalEvaluation.GoldenCase(id, question, category, answerability, expectedSections);
            expectedSections = List.copyOf(expectedSections);
            requiredFacts = List.copyOf(requiredFacts);
            forbiddenClaims = List.copyOf(forbiddenClaims);
        }
    }

    public record Metric(Double score, String explanation) {}
    public record Fact(int index, boolean covered, String explanation) {}
    public record Claim(String text, String status, List<String> sourceIds, String explanation) {}
    public record ForbiddenClaim(int index, boolean detected, String explanation) {}
    public record Citation(String sourceId, String claim, boolean supported, String explanation) {}
    public record Judgment(Metric answerCorrectness, Metric faithfulness, Metric completeness,
                           Metric answerRelevance, Metric abstentionAccuracy, Metric citationSupport,
                           boolean abstained, List<Fact> facts, List<Claim> claims,
                           List<ForbiddenClaim> forbidden, List<Citation> citations) {}
    public record JudgeOutcome(Judgment judgment, String rawResponse, String error,
                               double judgeMillis, String systemPrompt, String userPrompt) {}
    public record CaseResult(GoldenCase testCase, RagAnswer answer, String generationError,
                             double generationAttemptMillis, JudgeOutcome judge) {}
    public record MetricAverage(String metric, int definedCases, int undefinedCases, Double mean) {}
    public record Aggregate(String group, int cases, long generationErrors, long judgeErrors,
                            List<MetricAverage> metrics) {}

    public static final List<String> METRICS = List.of("answerCorrectness", "faithfulness", "completeness",
            "answerRelevance", "abstentionAccuracy", "citationValidity", "citationSupport");

    /** Distinct bracketed labels, reusing RagService's existing source-ID detection. */
    public static Double citationValidity(RagAnswer answer) {
        if (answer == null) return null;
        int valid = new LinkedHashSet<>(answer.citedSourceIds()).size();
        int invalid = new LinkedHashSet<>(answer.invalidCitationIds()).size();
        return valid + invalid == 0 ? null : (double) valid / (valid + invalid);
    }

    public static List<String> annotatedFacts(GoldenCase testCase, Judgment judgment, boolean covered) {
        return judgment.facts().stream().filter(fact -> fact.covered() == covered)
                .map(fact -> testCase.requiredFacts().get(fact.index())).toList();
    }

    /** Undefined denominators yield null. Decisions are semantic; division is deterministic. */
    public static Double fraction(long numerator, int denominator) {
        return denominator == 0 ? null : (double) numerator / denominator;
    }

    public static Map<String, Double> metrics(CaseResult result) {
        Map<String, Double> metrics = new LinkedHashMap<>();
        METRICS.forEach(name -> metrics.put(name, null));
        metrics.put("citationValidity", citationValidity(result.answer()));
        if (result.judge() == null || result.judge().judgment() == null) return metrics;
        Judgment judge = result.judge().judgment();
        metrics.put("answerCorrectness", judge.answerCorrectness().score());
        metrics.put("answerRelevance", judge.answerRelevance().score());
        metrics.put("completeness", fraction(judge.facts().stream().filter(Fact::covered).count(), judge.facts().size()));
        metrics.put("faithfulness", fraction(judge.claims().stream().filter(claim -> claim.status().equals("supported")).count(), judge.claims().size()));
        boolean expectedAbstention = !result.testCase().answerability().equals("answerable");
        metrics.put("abstentionAccuracy", judge.abstained() == expectedAbstention ? 1.0 : 0.0);
        metrics.put("citationSupport", fraction(judge.citations().stream().filter(Citation::supported).count(), judge.citations().size()));
        return metrics;
    }

    public static Aggregate aggregate(List<CaseResult> results, String group) {
        var selected = results.stream().filter(row -> group.equals("all") || row.testCase().answerability().equals(group)).toList();
        List<MetricAverage> averages = new ArrayList<>();
        for (String metric : METRICS) {
            var values = selected.stream().map(GenerationEvaluation::metrics).map(row -> row.get(metric))
                    .filter(java.util.Objects::nonNull).mapToDouble(Double::doubleValue).summaryStatistics();
            averages.add(new MetricAverage(metric, (int) values.getCount(), selected.size() - (int) values.getCount(),
                    values.getCount() == 0 ? null : values.getAverage()));
        }
        return new Aggregate(group, selected.size(), selected.stream().filter(row -> row.generationError() != null).count(),
                selected.stream().filter(row -> row.judge() != null && row.judge().error() != null).count(), averages);
    }
}
