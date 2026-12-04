package com.mika.jchatmind.evaluation;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

public class AgentQualityReport {

    public static String summarize(
            List<AgentQualityResult> results
    ) {
        int total = results.size();

        long toolPassed = results.stream()
                .filter(r -> r.toolResult().passed())
                .count();

        long responsePassed = results.stream()
                .filter(r -> r.responseResult().passed())
                .count();

        long overallPassed = results.stream()
                .filter(AgentQualityResult::passed)
                .count();

        return String.format(
                Locale.ROOT,
                """
                Evaluation Summary
                ------------------
                Total Cases: %d
                Tool Accuracy: %.2f%%
                Response Accuracy: %.2f%%
                Overall Pass Rate: %.2f%%
                """,
                total,
                percentage(toolPassed, total),
                percentage(responsePassed, total),
                percentage(overallPassed, total)
        );
    }

    private static double percentage(
            long passed,
            int total
    ) {
        if (total == 0) {
            return 0.0;
        }

        return 100.0 * passed / total;
    }

    public static void writeCsv(
            Path path,
            List<AgentQualityResult> results
    ) throws IOException {

        StringBuilder csv = new StringBuilder();

        csv.append(
                "testId,toolPassed,responsePassed,overallPassed,"
                        + "toolReason,responseReason,response,error\n"
        );

        for (AgentQualityResult result : results) {
            csv.append(String.join(",",
                    escape(result.testId()),
                    escape(String.valueOf(
                            result.toolResult().passed())),
                    escape(String.valueOf(
                            result.responseResult().passed())),
                    escape(String.valueOf(result.passed())),
                    escape(result.toolResult().reason()),
                    escape(result.responseResult().reason()),
                    escape(result.response()),
                    escape(result.error())
            ));
            csv.append("\n");
        }

        if (path.getParent() != null) {
            Files.createDirectories(path.getParent());
        }

        Files.writeString(
                path,
                csv.toString(),
                StandardCharsets.UTF_8
        );
    }

    private static String escape(String value) {
        if (value == null) {
            return "";
        }

        // Prevent spreadsheet formula interpretation
        String safe = value;

        if (!safe.isEmpty()
                && "=+-@\t\r".indexOf(safe.charAt(0)) >= 0) {
            safe = "'" + safe;
        }

        return "\"" + safe.replace("\"", "\"\"") + "\"";
    }
}