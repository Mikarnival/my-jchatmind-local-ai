package com.mika.jchatmind.rag.evaluation;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.mika.jchatmind.rag.evaluation.GenerationEvaluation.*;

/** Fail closed if saved inputs are absent, mismatched, or changed. Never calls any RAG service. */
public final class SavedGenerationAnswers {
    private SavedGenerationAnswers() {}

    public record Capture(Path directory, List<CaseResult> cases, Map<String, String> originalFileHashes) {}

    public static Capture load(Path reportPath) throws IOException {
        Path report = reportPath.toAbsolutePath().normalize();
        Map<String, String> before = hashes(report.getParent());
        ObjectMapper mapper = new ObjectMapper();
        var root = mapper.readTree(Files.readAllBytes(report));
        if (!root.path("cases").isArray() || root.path("cases").isEmpty()) {
            throw new IllegalArgumentException("Saved baseline has no cases");
        }
        List<CaseResult> cases = new ArrayList<>();
        for (var entry : root.get("cases")) {
            CaseResult result = mapper.treeToValue(entry.get("result"), CaseResult.class);
            String id = result.testCase().id();
            if (!id.matches("[A-Za-z0-9_-]+") || result.answer() == null || result.generationError() != null
                    || !result.testCase().question().equals(result.answer().question())) {
                throw new IllegalArgumentException("Missing or invalid saved answer: " + id);
            }
            var answerFile = mapper.readTree(Files.readAllBytes(report.getParent().resolve(id + "-answer.json")));
            if (!answerFile.equals(entry.get("result").get("answer"))) {
                throw new IllegalArgumentException("Saved answer file differs from baseline report: " + id);
            }
            cases.add(result);
        }
        if (cases.stream().map(row -> row.testCase().id()).distinct().count() != cases.size()) {
            throw new IllegalArgumentException("Duplicate saved case IDs");
        }
        Capture capture = new Capture(report.getParent(), List.copyOf(cases), Map.copyOf(before));
        verifyUnchanged(capture);
        return capture;
    }

    public static void verifyUnchanged(Capture capture) throws IOException {
        if (!capture.originalFileHashes().equals(hashes(capture.directory()))) {
            throw new IllegalStateException("Original saved answers/reports changed");
        }
    }

    public static void requireSeparateOutput(Capture capture, Path output) {
        if (output.toAbsolutePath().normalize().startsWith(capture.directory())) {
            throw new IllegalArgumentException("Replay output must be outside the original capture directory");
        }
    }

    private static Map<String, String> hashes(Path directory) throws IOException {
        List<Path> paths;
        try (var files = Files.list(directory)) {
            paths = files.filter(Files::isRegularFile).sorted().toList();
        }
        Map<String, String> hashes = new LinkedHashMap<>();
        for (Path path : paths) {
            try {
                hashes.put(path.getFileName().toString(), HexFormat.of().formatHex(
                        MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))));
            } catch (NoSuchAlgorithmException impossible) {
                throw new IllegalStateException(impossible);
            }
        }
        return hashes;
    }
}
