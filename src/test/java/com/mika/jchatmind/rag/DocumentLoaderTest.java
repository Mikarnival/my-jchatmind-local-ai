package com.mika.jchatmind.rag;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class DocumentLoaderTest {

    @TempDir
    Path directory;

    private final DocumentLoader loader = new DocumentLoader();

    @Test
    void loadsUtf8AndSeparatesProvenanceWithoutChangingBody() throws IOException {
        String body = "## EX-01 — Payment\r\n\r\nÜber payment.\r\n\r\n"
                + "- First item\r\n\r\n| Plan | Amount |\r\n| --- | --- |\r\n"
                + "| Test | 89.00 |\r\n\r\nSources: body text must remain.\r\n";
        Path file = write("example.md", "# Example\r\n\r\n"
                + "Document ID: TEST-EX\r\nVersion: 1.0\r\n"
                + "Classification: implemented behavior\r\n"
                + "Source revision: `abc123`\r\n"
                + "Sources: [data.py](https://example.test/data.py)\r\n\r\n" + body);

        Document document = loader.load(file);

        assertEquals("TEST-EX", document.id());
        assertEquals(file.toString(), document.source());
        assertEquals("# Example\r\n\r\n" + body, document.content());
        assertEquals(Map.of("version", "1.0", "classification", "implemented behavior",
                "sourceRevision", "abc123", "sources",
                "[data.py](https://example.test/data.py)"), document.metadata());
        assertThrows(UnsupportedOperationException.class,
                () -> document.metadata().put("version", "changed"));
    }

    @Test
    void loadsMarkdownInFilenameOrderAndIgnoresOtherFilesAndSubdirectories() throws IOException {
        write("02-second.MD", "# Second\n\nSecond paragraph.\n");
        write("01-first.md", "# First\n\nFirst paragraph.\n");
        write("notes.txt", "Not indexed");
        Files.createDirectory(directory.resolve("nested.md"));

        List<Document> documents = loader.loadDirectory(directory);

        assertEquals(List.of("01-first.md", "02-second.MD"),
                documents.stream().map(Document::id).toList());
        assertEquals("# First\n\nFirst paragraph.\n", documents.get(0).content());
        assertTrue(documents.get(0).metadata().isEmpty());
    }

    @Test
    void rejectsEmptyAndWhitespaceOnlyDocuments() throws IOException {
        assertThrows(IllegalArgumentException.class, () -> loader.load(write("empty.md", "")));
        assertThrows(IllegalArgumentException.class, () -> loader.load(write("blank.md", " \n\t")));
    }

    @Test
    void propagatesMissingFileAndDirectoryErrors() {
        assertThrows(NoSuchFileException.class, () -> loader.load(directory.resolve("missing.md")));
        assertThrows(NoSuchFileException.class,
                () -> loader.loadDirectory(directory.resolve("missing")));
    }

    @Test
    void rejectsUnsupportedSingleFileAndAllowsEmptyDirectory() throws IOException {
        Path file = write("notes.txt", "Notes");
        assertThrows(IllegalArgumentException.class, () -> loader.load(file));
        assertEquals(List.of(), loader.loadDirectory(directory));
    }

    @Test
    void rejectsBlankExplicitDocumentId() throws IOException {
        Path file = write("invalid.md", "# Invalid\n\nDocument ID: \n\n## Body\nText\n");
        assertThrows(IllegalArgumentException.class, () -> loader.load(file));
    }

    @Test
    void loadsAndPrintsActualBillingKnowledge() throws IOException {
        List<Document> documents = loader.loadDirectory(
                Path.of("src/main/resources/knowledge/billing"));
        assertEquals(List.of("BILLING-CL", "BILLING-BR", "BILLING-PL", "BILLING-PY", "BILLING-SC"),
                documents.stream().map(Document::id).toList());
        for (Document document : documents) {
            assertEquals("893d633820e5a4a9199ebdde42eb049c80614c5e",
                    document.metadata().get("sourceRevision"));
            assertTrue(document.metadata().get("sources").contains("https://github.com/"));
            assertFalse(document.content().contains("Document ID:"));
            assertTrue(document.content().contains("## "));
            String preview = document.content().replaceAll("\\s+", " ");
            preview = preview.substring(0, Math.min(100, preview.length()));
            System.out.printf("%s | %s | %d chars | %s%n", document.id(),
                    Path.of(document.source()).getFileName(), document.content().length(), preview);
        }
    }

    private Path write(String name, String content) throws IOException {
        return Files.writeString(directory.resolve(name), content, StandardCharsets.UTF_8);
    }
}
