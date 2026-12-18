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

public final class RetrievalEvaluationReport {
    private RetrievalEvaluationReport() {}

    public static final String DEFINITIONS = """
            Let E be the unique expected sections and C_K the first min(K, returned count) chunks.
            A chunk is relevant if its section labels intersect E.

            - Precision@K = relevant chunk count / K. Missing returned slots count against precision.
            - Recall@K = unique expected sections covered / |E|. Repeated labels count once.
            - Hit@K = 1 if any chunk is relevant, otherwise 0. Hit Rate@K is its macro mean.
            - Reciprocal Rank@K = 1 / first relevant rank within K, or 0 when none is found.
            - MRR@K = macro mean of reciprocal ranks across eligible questions.
            - Expected Section Coverage lists covered/missing labels and covered/expected counts.
              Its fractional value is already Recall@K, so no duplicate fraction is averaged.
              Complete-coverage rate is a separate strict measure: fraction covering ALL expected labels,
              not a guarantee of complete section text or complete evidence.
            - Retrieval latency = elapsed wall time around RetrievalService.retrieve(), including
              query embedding, HTTP, SQL, and possible model/connection startup. Mean/min/max use
              one measured request per question, including out-of-scope requests.

            Manual example: E={A,B}, chunks=[{X},{A},{A},{B}], K=3.
            Precision=2/3, Recall=1/2, Hit=1, RR=1/2, coverage={A}, missing={B}, complete=false.
            For three eligible questions with RR={1/2,1,0}, MRR=(1/2+1+0)/3=1/2.
            Their corresponding hits {1,1,0} give Hit Rate=2/3.
            Two example measured calls of 3 ms and 8 ms have mean latency 5.5 ms.

            Empty retrieval with nonempty E gives zero precision/recall/hit/RR. K<=0 is invalid.
            Empty E makes all relevance scores and complete coverage undefined (JSON null / n/a),
            not zero. Out-of-scope questions are reported separately and excluded from relevance means.
            Answerable and documented-gap questions with labels are eligible; a policy-gap hit means
            retrieving evidence that a policy is unspecified, not supplying the absent policy itself.
            Macro averaging gives each eligible question equal weight, not each chunk or section.
            Label overlap does not establish that a chunk contains the full evidence or a correct answer.
            """;

    public record Run(Map<String, Object> configuration, List<RetrievalEvaluation.QuestionResult> results,
                      List<RetrievalEvaluation.Summary> summaries, List<RetrievalEvaluation.Latency> latency) {}

    public static Run write(Path directory, Map<String, Object> configuration,
                            List<RetrievalEvaluation.QuestionResult> rows, List<Integer> ks, int measuredK) throws IOException {
        List<RetrievalEvaluation.Summary> summaries = new ArrayList<>();
        List<RetrievalEvaluation.Latency> latency = new ArrayList<>();
        List<String> groups = List.of("all", "answerable", "documented_gap", "out_of_scope");
        for (int k : ks) {
            for (String group : groups) {
                summaries.add(RetrievalEvaluation.summarize(rows, k, group));
            }
        }
        for (String group : groups) {
            latency.add(RetrievalEvaluation.latency(rows, measuredK, group));
        }
        Run run = new Run(configuration, List.copyOf(rows), List.copyOf(summaries), List.copyOf(latency));
        Files.createDirectories(directory);
        new ObjectMapper().writerWithDefaultPrettyPrinter().writeValue(directory.resolve("retrieval-evaluation.json").toFile(), run);
        Files.writeString(directory.resolve("retrieval-evaluation.md"), markdown(run, ks), StandardCharsets.UTF_8);
        return run;
    }

    private static String markdown(Run run, List<Integer> ks) {
        StringBuilder text = new StringBuilder("# Retrieval evaluation\n\n## Configuration\n\n");
        run.configuration().forEach((key, value) -> text.append("- ").append(key).append(": ").append(value).append("\n"));
        text.append("\n## Definitions and manual examples\n\n").append(DEFINITIONS)
                .append("\n## Top-K comparison and category aggregates\n\n")
                .append("| K | Group | Questions | Eligible | Precision | Recall | Hit rate | MRR | Complete coverage |\n")
                .append("| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |\n");
        for (var summary : run.summaries()) {
            text.append(String.format(Locale.ROOT, "| %d | %s | %d | %d | %s | %s | %s | %s | %s |%n",
                    summary.k(), summary.group(), summary.questions(), summary.eligibleQuestions(),
                    number(summary.precisionAtK()), number(summary.recallAtK()), number(summary.hitRateAtK()),
                    number(summary.mrr()), number(summary.completeCoverageRate())));
        }
        text.append("\n## Measured latency (one request per question)\n\n")
                .append("| Group | Calls | Requested K | Min ms | Mean ms | Max ms |\n| --- | ---: | ---: | ---: | ---: | ---: |\n");
        for (var latency : run.latency()) {
            text.append(String.format(Locale.ROOT, "| %s | %d | %d | %s | %s | %s |%n", latency.group(),
                    latency.calls(), latency.requestedK(), number(latency.minMillis()),
                    number(latency.meanMillis()), number(latency.maxMillis())));
        }
        for (int k : ks) {
            text.append("\n## Per-question metrics: K=").append(k).append("\n\n")
                    .append("All relevance scores for empty annotations are n/a; inspect candidate counts/scores separately.\n\n")
                    .append("| ID | Answerability | Returned | P@K | R@K | Hit | RR | Covered / expected | Missing |\n")
                    .append("| --- | --- | ---: | ---: | ---: | ---: | ---: | --- | --- |\n");
            for (var row : run.results()) {
                if (row.k() != k) continue;
                var scores = row.metrics();
                text.append(String.format(Locale.ROOT, "| %s | %s | %d | %s | %s | %s | %s | %d / %d | %s |%n",
                        row.testCase().id(), row.testCase().answerability(), row.retrieved().size(),
                        number(scores.precisionAtK()), number(scores.recallAtK()), number(scores.hitAtK()),
                        number(scores.reciprocalRank()), scores.coveredExpectedSections().size(), row.testCase().expectedSections().size(),
                        scores.missingExpectedSections()));
            }
            text.append("\nIncomplete retrievals: ");
            text.append(run.results().stream().filter(row -> row.k() == k)
                    .filter(row -> !row.metrics().missingExpectedSections().isEmpty())
                    .map(row -> row.testCase().id() + " missing " + row.metrics().missingExpectedSections()).toList());
            text.append("\n\nOut-of-scope candidates:\n\n");
            for (var row : run.results()) {
                if (row.k() == k && row.testCase().answerability().equals("out_of_scope")) {
                    text.append(row.testCase().id()).append(" returned ").append(row.retrieved().size())
                            .append(" candidates: ").append(row.retrieved()).append("\n\n");
                }
            }
        }
        text.append("\n## Ranked results (each evaluated K)\n\n");
        for (var row : run.results()) {
            text.append("### ").append(row.testCase().id()).append(" / K=").append(row.k())
                    .append(" — ").append(row.testCase().question()).append("\n\n")
                    .append("Category: ").append(row.testCase().category()).append("; answerability: ")
                    .append(row.testCase().answerability()).append("; expected: ").append(row.testCase().expectedSections())
                    .append(String.format(Locale.ROOT, "; measured request K=%d latency %.3f ms; lower-K rows reuse that measurement.%n%n",
                            row.measuredRequestK(), row.measuredRetrievalMillis()));
            for (var hit : row.retrieved()) {
                text.append(String.format(Locale.ROOT, "%d. `%s` | %s | %.8f%n", hit.rank(), hit.chunkId(), hit.sectionIds(), hit.similarity()));
            }
            text.append("\n");
        }
        return text.append("## Limits\n\nSmall development benchmark, not an independent production test set. "
                + "Labels may be incomplete, overlap is not complete evidence, and no generated answer is evaluated. "
                + "Unfiltered Top-K returns candidates even for unrelated questions. No threshold was calibrated. "
                + "Smaller K rankings are derived; their latency was not separately measured. "
                + "One pass in fixed dataset order includes cold-start and cache effects. Model tags can change.\n").toString();
    }

    private static String number(Double value) {
        return value == null ? "n/a" : String.format(Locale.ROOT, "%.4f", value);
    }
}
