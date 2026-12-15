package com.mika.jchatmind.rag;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Loads filesystem Markdown files; no Spring context or model is required. */
public class DocumentLoader {

    // The corpus uses a title, a blank line, then a contiguous provenance block.
    private static final Pattern HEADER = Pattern.compile(
            "\\A(# [^\\r\\n]*\\R\\R)"
                    + "((?:(?:Document ID|Version|Classification|Source revision|Sources):[^\\r\\n]*(?:\\R|$))+)"
                    + "(?:\\R)?"
    );

    /** Plain Markdown without a provenance block uses its filename as its ID. */
    public Document load(Path path) throws IOException {
        if (!isMarkdown(path)) {
            throw new IllegalArgumentException("Not a Markdown file: " + path);
        }
        String raw = Files.readString(path, StandardCharsets.UTF_8);
        if (raw.isBlank()) {
            throw new IllegalArgumentException("Document is empty: " + path);
        }

        String id = path.getFileName().toString();
        String content = raw;
        Map<String, String> metadata = new HashMap<>();
        var header = HEADER.matcher(raw);
        if (header.find()) {
            for (String line : header.group(2).split("\\R")) {
                int colon = line.indexOf(':');
                String key = line.substring(0, colon);
                String value = line.substring(colon + 1).strip();
                switch (key) {
                    case "Document ID" -> {
                        if (value.isBlank()) {
                            throw new IllegalArgumentException("Document ID is blank: " + path);
                        }
                        id = value;
                    }
                    case "Version" -> metadata.put("version", value);
                    case "Classification" -> metadata.put("classification", value);
                    case "Source revision" -> metadata.put(
                            "sourceRevision", value.replace("`", ""));
                    case "Sources" -> metadata.put("sources", value);
                    default -> throw new IllegalStateException("Unexpected header key: " + key);
                }
            }
            // Keep the original title and body, including their line endings.
            content = header.group(1) + raw.substring(header.end());
        }
        return new Document(id, content, path.toString(), metadata);
    }

    /** Loads immediate regular .md files, sorted by filename; does not recurse. */
    public List<Document> loadDirectory(Path directory) throws IOException {
        List<Path> paths;
        try (var entries = Files.list(directory)) {
            paths = entries.filter(Files::isRegularFile)
                    .filter(DocumentLoader::isMarkdown)
                    .sorted((first, second) -> first.getFileName().toString()
                            .compareTo(second.getFileName().toString()))
                    .toList();
        }
        List<Document> documents = new ArrayList<>();
        for (Path path : paths) {
            documents.add(load(path));
        }
        return List.copyOf(documents);
    }

    private static boolean isMarkdown(Path path) {
        return path.getFileName() != null
                && path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".md");
    }
}
