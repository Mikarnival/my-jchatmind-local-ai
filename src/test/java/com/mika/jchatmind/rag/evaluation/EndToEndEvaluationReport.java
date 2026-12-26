package com.mika.jchatmind.rag.evaluation;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.mika.jchatmind.rag.evaluation.GenerationEvaluation.*;

/** Small report adapter around the existing retrieval and generation evaluators. */
public final class EndToEndEvaluationReport {
    private EndToEndEvaluationReport() {}

    public record CoverageSummary(String group, int cases, long completeTraces, long validatedJudges,
                                  long casesWithOmittedChunks, MetricAverage retrievalSectionRecall,
                                  MetricAverage contextSectionCoverage) {}
    public record Report(Map<String, Object> configuration, List<EndToEndEvaluation.Detail> cases,
                         List<CoverageSummary> coverage, List<RetrievalEvaluation.Summary> retrievalAggregates,
                         List<Aggregate> generationAggregates, Map<String, Long> diagnosticCaseCounts,
                         Map<String, Map<String, Long>> diagnosisConfidenceCounts) {}

    public static Report build(Map<String, Object> configuration, List<CaseResult> captured, int requestedK) {
        var details = captured.stream().map(row -> EndToEndEvaluation.evaluate(row, requestedK)).toList();
        var groups = List.of("all", "answerable", "documented_gap", "out_of_scope");
        var retrieval = details.stream().map(EndToEndEvaluation.Detail::retrieval).filter(java.util.Objects::nonNull).toList();
        var effective = details.stream().map(row -> EndToEndEvaluation.semanticResult(row.captured(),
                row.judgeStatus().equals("VALIDATED"))).toList();
        List<CoverageSummary> coverage = new ArrayList<>();
        for (String group : groups) {
            var selected = details.stream().filter(row -> group.equals("all")
                    || row.captured().testCase().answerability().equals(group)).toList();
            coverage.add(new CoverageSummary(group, selected.size(), selected.stream().filter(row -> row.context() != null).count(),
                    selected.stream().filter(row -> row.judgeStatus().equals("VALIDATED")).count(),
                    selected.stream().filter(row -> row.context() != null && !row.context().omittedChunkIds().isEmpty()).count(),
                    average("retrievalSectionRecall", selected.stream().map(row -> row.context() == null ? null : row.context().retrievalSectionRecall()).toList()),
                    average("contextSectionCoverage", selected.stream().map(row -> row.context() == null ? null : row.context().contextSectionCoverage()).toList())));
        }
        Map<String, Long> counts = new LinkedHashMap<>();
        Map<String, Map<String, Long>> confidenceCounts = new LinkedHashMap<>();
        for (var label : FailureAnalyzer.Label.values()) {
            counts.put(label.name(), details.stream().filter(row -> row.diagnoses().stream().anyMatch(d -> d.label() == label)).count());
            Map<String, Long> levels = new LinkedHashMap<>();
            for (var level : FailureAnalyzer.Confidence.values()) {
                levels.put(level.name(), details.stream().filter(row -> row.diagnoses().stream()
                        .anyMatch(d -> d.label() == label && d.confidence() == level)).count());
            }
            confidenceCounts.put(label.name(), levels);
        }
        return new Report(configuration, details, coverage,
                groups.stream().map(group -> RetrievalEvaluation.summarize(retrieval, requestedK, group)).toList(),
                groups.stream().map(group -> aggregate(effective, group)).toList(), counts, confidenceCounts);
    }

    private static MetricAverage average(String metric, List<Double> values) {
        var stats = values.stream().filter(java.util.Objects::nonNull).mapToDouble(Double::doubleValue).summaryStatistics();
        return new MetricAverage(metric, (int) stats.getCount(), values.size() - (int) stats.getCount(),
                stats.getCount() == 0 ? null : stats.getAverage());
    }

    public static Report write(Path directory, Map<String, Object> configuration, List<CaseResult> captured, int requestedK) throws IOException {
        var report = build(configuration, captured, requestedK);
        Files.createDirectories(directory);
        new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(directory.resolve("end-to-end-evaluation.json").toFile(), report);
        Files.writeString(directory.resolve("end-to-end-evaluation.md"), markdown(report), StandardCharsets.UTF_8);
        return report;
    }

    private static String markdown(Report report) {
        var text = new StringBuilder("# End-to-end RAG evaluation\n\n");
        text.append("One captured execution per case: ranking → actual packed context → answer → original judge outcome. "
                + "No separately measured rankings or later judge replays are substituted. Semantic judgments are LLM assessments, not verified truth.\n\n"
                + "## Configuration\n\n");
        report.configuration().forEach((key, value) -> text.append("- ").append(key).append(": ")
                .append(key.equals("inputFileSHA256") && value instanceof Map<?, ?> hashes
                        ? hashes.size() + " original file hashes retained in JSON" : value).append('\n'));
        text.append("\n## Coverage and denominators\n\n"
                + "Retrieval recall = expected labels retrieved / distinct expected labels. Context coverage = expected labels supplied / distinct expected labels. "
                + "Retrieved-but-omitted = expected ∩ retrieved minus supplied. Empty expected sets and unavailable traces give null, never automatic 0/1. "
                + "Section-label coverage does not guarantee complete semantic evidence; missing labels do not exclude alternative evidence.\n\n"
                + "| Group | Cases | Complete traces | Valid judges | Cases with omissions | Retrieval recall (defined/undefined) | Context coverage (defined/undefined) |\n"
                + "| --- | ---: | ---: | ---: | ---: | --- | --- |\n");
        for (var group : report.coverage()) {
            text.append("| ").append(group.group()).append(" | ").append(group.cases()).append(" | ").append(group.completeTraces())
                    .append(" | ").append(group.validatedJudges()).append(" | ").append(group.casesWithOmittedChunks()).append(" | ")
                    .append(format(group.retrievalSectionRecall())).append(" | ").append(format(group.contextSectionCoverage())).append(" |\n");
        }
        text.append("\n## Diagnostic case counts\n\nMultiple labels may apply; totals are not disjoint answer-failure counts. "
                + "CONFIRMED_OBSERVATION covers mechanical observations, SUSPECTED covers semantic/cause hypotheses, UNKNOWN withholds conclusions.\n\n"
                + "| Label | Cases | Confidence breakdown |\n| --- | ---: | --- |\n");
        report.diagnosticCaseCounts().forEach((label, count) -> text.append("| ").append(label).append(" | ").append(count)
                .append(" | ").append(report.diagnosisConfidenceCounts().get(label)).append(" |\n"));
        text.append("\n## Generation macro averages\n\nInvalid judge outcomes are excluded from semantic scores, while deterministic citation validity may remain defined. "
                + "A missing fact/claim/citation denominator is undefined. These reuse Phase 06.2 metric definitions.\n\n"
                + "| Group | Metric | Mean | Defined | Undefined |\n| --- | --- | ---: | ---: | ---: |\n");
        for (var group : report.generationAggregates()) {
            for (var metric : group.metrics()) {
                text.append("| ").append(group.group()).append(" | ").append(metric.metric()).append(" | ").append(metric.mean())
                        .append(" | ").append(metric.definedCases()).append(" | ").append(metric.undefinedCases()).append(" |\n");
            }
        }
        text.append("\n## Case overview\n\n| ID | Missing at retrieval | Retrieved but omitted | Judge | Labels |\n"
                + "| --- | --- | --- | --- | --- |\n");
        for (var row : report.cases()) {
            text.append("| ").append(row.captured().testCase().id()).append(" | ")
                    .append(row.context() == null ? "unavailable" : row.context().missingAtRetrieval()).append(" | ")
                    .append(row.context() == null ? "unavailable" : row.context().retrievedButOmitted()).append(" | ")
                    .append(row.judgeStatus()).append(" | ").append(row.diagnoses().stream().map(d -> d.label().name()).toList()).append(" |\n");
        }
        text.append("\n## Per-case observations\n\n");
        ObjectMapper mapper = new ObjectMapper();
        for (var row : report.cases()) {
            var captured = row.captured();
            text.append("### ").append(captured.testCase().id()).append(" — ").append(captured.testCase().question()).append("\n\n")
                    .append("Category: ").append(captured.testCase().category()).append("; answerability: ").append(captured.testCase().answerability())
                    .append("\n\nRequired facts: ").append(captured.testCase().requiredFacts())
                    .append("\n\nForbidden claims: ").append(captured.testCase().forbiddenClaims())
                    .append("\n\nExpected sections: ").append(captured.testCase().expectedSections())
                    .append("\n\nRetrieved sections: ").append(row.context() == null ? "unavailable" : row.context().retrievedSections())
                    .append("\n\nSupplied context sections: ").append(row.context() == null ? "unavailable" : row.context().suppliedSections())
                    .append("\n\nOmitted chunk IDs: ").append(row.context() == null ? "unavailable" : row.context().omittedChunkIds())
                    .append("\n\nMissing at retrieval: ").append(row.context() == null ? "unavailable" : row.context().missingAtRetrieval())
                    .append("\n\nRetrieved but omitted: ").append(row.context() == null ? "unavailable" : row.context().retrievedButOmitted())
                    .append("\n\nRetrieval metrics: ").append(row.retrieval() == null ? "unavailable" : row.retrieval().metrics())
                    .append("\n\nContext coverage: ").append(row.context() == null ? "unavailable" : row.context().contextSectionCoverage())
                    .append("\n\nGeneration metrics: ").append(row.generationMetrics())
                    .append("\n\nJudge validation status: ").append(row.judgeStatus()).append("; trace error: ").append(row.traceError())
                    .append("; generation error: ").append(captured.generationError()).append("\n\n");
            if (captured.answer() != null) {
                text.append("Captured answer:\n\n```text\n").append(captured.answer().answer()).append("\n```\n\n")
                        .append("Actual supplied context:\n\n<details><summary>Expand captured context</summary>\n\n```text\n")
                        .append(captured.answer().context().text()).append("\n```\n\n</details>\n\n")
                        .append("Historical latency (ms): retrieval=").append(captured.answer().retrievalMillis())
                        .append(", generation=").append(captured.answer().generationMillis()).append("\n\n");
            }
            for (var diagnosis : row.diagnoses()) {
                text.append("- **").append(diagnosis.label()).append("** (").append(diagnosis.confidence()).append("): ")
                        .append(diagnosis.explanation()).append(" Evidence: ").append(diagnosis.evidence()).append('\n');
            }
            if (captured.judge() != null) {
                text.append("\nJudge latency (historical ms): ").append(captured.judge().judgeMillis())
                        .append("; error: ").append(captured.judge().error()).append("\n\n");
                if (captured.judge().judgment() != null) {
                    text.append("Judge decisions and explanations:\n\n```json\n").append(mapper.valueToTree(captured.judge().judgment()).toPrettyString())
                            .append("\n```\n\n");
                } else {
                    text.append("Rejected raw judge output is retained in the JSON report and original capture; it is not used as a score.\n\n");
                }
            }
        }
        return text.append("## Limits\n\nLabel accounting is deterministic; adequacy, correctness, claim extraction and abstention remain semantic. "
                + "Same-model judging and invalid responses limit evaluation coverage. Diagnostics are review signals, not causal proof. "
                + "Complete labels can coexist with an incorrect answer; alternative evidence can answer a question with missing labels. "
                + "Generation-call failures lack a partial RagService trace. Offline latencies are inherited observations, not new performance measurements. "
                + "No overall pass rate is inferred from this partially judged dataset. See manual-review.md for separate representative-case inspection.\n").toString();
    }

    private static String format(MetricAverage metric) {
        return metric.mean() + " (" + metric.definedCases() + "/" + metric.undefinedCases() + ")";
    }
}
