package com.mika.jchatmind.rag.evaluation;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.mika.jchatmind.rag.evaluation.GenerationEvaluation.*;

public final class GenerationEvaluationReport {
    private GenerationEvaluationReport() {}

    public record Detail(CaseResult result, Map<String, Double> metrics, List<String> coveredFacts,
                         List<String> missingFacts, List<Claim> unsupportedOrContradictedClaims,
                         List<String> detectedForbiddenClaims) {}
    public record Report(Map<String, Object> configuration, List<Detail> cases, List<Aggregate> aggregates) {}

    public static Report write(Path directory, Map<String, Object> configuration, List<CaseResult> results) throws IOException {
        List<Detail> details = new ArrayList<>();
        for (CaseResult result : results) {
            var judge = result.judge() == null ? null : result.judge().judgment();
            details.add(new Detail(result, metrics(result), judge == null ? null : annotatedFacts(result.testCase(), judge, true),
                    judge == null ? null : annotatedFacts(result.testCase(), judge, false),
                    judge == null ? null : judge.claims().stream().filter(claim -> !claim.status().equals("supported")).toList(),
                    judge == null ? null : judge.forbidden().stream().filter(ForbiddenClaim::detected)
                            .map(claim -> result.testCase().forbiddenClaims().get(claim.index())).toList()));
        }
        var aggregates = List.of("all", "answerable", "documented_gap", "out_of_scope").stream()
                .map(group -> aggregate(results, group)).toList();
        Report report = new Report(configuration, details, aggregates);
        Files.createDirectories(directory);
        new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(directory.resolve("generation-evaluation.json").toFile(), report);
        Files.writeString(directory.resolve("generation-evaluation.md"), markdown(report), StandardCharsets.UTF_8);
        return report;
    }

    private static String markdown(Report report) {
        StringBuilder text = new StringBuilder("# Generation evaluation\n\n## Configuration\n\n");
        report.configuration().forEach((key, value) -> text.append("- ").append(key).append(": ").append(value).append("\n"));
        text.append("\n## Metric interpretation\n\n"
                + "Correctness and relevance are subjective judge scores in [0,1]. Completeness is covered annotation entries / entries, "
                + "with every conjunct of a compound entry required. Faithfulness is supported atomic claims / all claims. "
                + "Abstention accuracy compares the judge's abstention decision with expected answerability. "
                + "Citation validity is a deterministic valid-distinct-bracketed-label fraction. Citation support is the "
                + "judge-supported citation/claim-link fraction, not a check of every retrieved source.\n\n"
                + "Semantic extraction/classification is done by the LLM; ratios and eligibility are calculated in Java. "
                + "Empty fact/claim/citation denominators are undefined. Judge protocol errors make all judge metrics undefined, "
                + "not zero; deterministic citation validity may still be defined. No missing citations means no citation score, not perfection.\n\n"
                + "## Category macro averages\n\n"
                + "Each defined case has equal weight within a metric. Denominators vary; error cases and undefined metrics are excluded.\n\n"
                + "| Group | Cases | Generation errors | Judge errors | Metric | Mean | Defined | Undefined |\n"
                + "| --- | ---: | ---: | ---: | --- | ---: | ---: | ---: |\n");
        for (Aggregate aggregate : report.aggregates()) {
            for (MetricAverage metric : aggregate.metrics()) {
                text.append(String.format(Locale.ROOT, "| %s | %d | %d | %d | %s | %s | %d | %d |%n",
                        aggregate.group(), aggregate.cases(), aggregate.generationErrors(), aggregate.judgeErrors(),
                        metric.metric(), metric.mean() == null ? "n/a" : String.format(Locale.ROOT, "%.4f", metric.mean()),
                        metric.definedCases(), metric.undefinedCases()));
            }
        }
        text.append("\n## Captured answers and judgments\n\n");
        for (Detail detail : report.cases()) {
            CaseResult row = detail.result();
            text.append("### ").append(row.testCase().id()).append(" — ").append(row.testCase().question()).append("\n\n")
                    .append("Category: ").append(row.testCase().answerability()).append("; required facts: ")
                    .append(row.testCase().requiredFacts()).append("\n\nForbidden claims: ").append(row.testCase().forbiddenClaims())
                    .append("\n\nGeneration error: ").append(row.generationError()).append("\n\n");
            if (row.answer() != null) {
                text.append("Retrieved sections/scores: ").append(row.answer().retrievalResults().stream()
                        .map(hit -> hit.chunk().sectionIds() + "=" + hit.similarity()).toList())
                        .append("\n\nActual supplied context:\n\n```text\n").append(row.answer().context().text())
                        .append("\n```\n\nCaptured answer:\n\n```text\n").append(row.answer().answer()).append("\n```\n\n")
                        .append(String.format(Locale.ROOT, "Retrieval: %.2f ms; generation: %.2f ms.%n%n",
                                row.answer().retrievalMillis(), row.answer().generationMillis()));
            }
            text.append("Effective metrics: ").append(detail.metrics())
                    .append("\n\nCovered facts: ").append(detail.coveredFacts()).append("\n\nMissing facts: ").append(detail.missingFacts())
                    .append("\n\nUnsupported/contradicted claims: ").append(detail.unsupportedOrContradictedClaims())
                    .append("\n\nDetected forbidden claims: ").append(detail.detectedForbiddenClaims()).append("\n\n");
            if (row.judge() != null) {
                text.append("Judge error: ").append(row.judge().error())
                        .append(String.format(Locale.ROOT, "; judge latency: %.2f ms.%n%n", row.judge().judgeMillis()))
                        .append("Judge output (includes explanations and citation-support links):\n\n```json\n")
                        .append(row.judge().rawResponse()).append("\n```\n\n");
            }
        }
        return text.append("## Limits\n\nSame-model self-evaluation can share generator mistakes, show self-preference, miss claims, "
                + "or misread negation. JSON/schema validation does not establish semantic truth. Atomic claim and citation-link "
                + "coverage remain model judgments. Temperature zero does not guarantee bitwise reproducibility. "
                + "Golden facts are coarse and may omit alternative correct wording/evidence. This is a small development benchmark; "
                + "manual reviews must remain distinct from LLM scores. See manual-review.md for manual inspection of captured cases.\n").toString();
    }
}
