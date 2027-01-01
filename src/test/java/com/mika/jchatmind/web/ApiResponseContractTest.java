package com.mika.jchatmind.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.mika.jchatmind.rag.*;
import com.mika.jchatmind.web.dto.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import jakarta.validation.Validation;
import java.nio.file.Files;
import java.nio.file.Path;

import java.time.Instant;
import java.util.List;

import static com.mika.jchatmind.web.dto.DashboardMetric.*;
import static org.junit.jupiter.api.Assertions.*;

class ApiResponseContractTest {
    private final ObjectMapper mapper = new ObjectMapper().findAndRegisterModules().disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
    private final Source report = new Source(SourceType.HISTORICAL_REPORT, "agent-quality-legacy", null, null);

    @Test void ragProjectionPreservesRankingsAndActualPackedSourcesWithoutPrivateInternals() throws Exception {
        var first = new Chunk("C1", "BILLING-BR", "Active contracts", "C:\\private\\knowledge.md", 0, 16, List.of("BR-02"));
        var second = new Chunk("C2", "BILLING-SC", "Scope limitations", "C:\\private\\other.md", 0, 17, List.of("SC-01"));
        var hits = List.of(new RetrievalResult(first, 0.9), new RetrievalResult(second, 0.8));
        int firstEntry = new ContextBuilder(12000).build(hits.subList(0, 1)).text().length();
        var context = new ContextBuilder(firstEntry).build(hits);
        var answer = new RagAnswer("Which contracts?", "Active contracts [S1] [S99]", hits, context,
                new RagPromptBuilder.RagPrompt("PRIVATE_SYSTEM_PROMPT", "PRIVATE_USER_PROMPT"),
                List.of("S1"), List.of("S99"), 1.5, 2.5, false);
        var response = RagQueryResponse.from("request", "configured-model", answer);
        assertEquals(List.of("C1", "C2"), response.retrievedChunks().stream().map(RagQueryResponse.RetrievedChunk::chunkId).toList());
        assertEquals(2, response.retrievedChunks().get(1).rank());
        assertEquals(List.of("S1"), response.sources().stream().map(RagQueryResponse.SuppliedSource::id).toList());
        assertEquals(List.of("C2"), response.omittedChunkIds());
        assertEquals(List.of("S99"), response.invalidCitationIds());
        assertEquals(1.5, response.retrievalMillis());
        assertEquals(2.5, response.generationMillis());
        assertEquals(context.text().length(), response.contextCharacters());
        String json = mapper.writeValueAsString(response);
        assertFalse(json.contains("PRIVATE_"));
        assertFalse(json.contains("private"));
        assertFalse(json.contains("Scope limitations"));
        assertFalse(mapper.readTree(json).has("prompt"));
        assertThrows(UnsupportedOperationException.class, () -> response.sources().clear());
    }

    @Test void anEmptyContextPreservesSkippedGenerationRatherThanInventingSources() {
        var context = new ContextBuilder(12000).build(List.of());
        var answer = new RagAnswer("Question", RagService.INSUFFICIENT_CONTEXT, List.of(), context,
                new RagPromptBuilder().build("Question", context), List.of(), List.of(), 1, 0, true);
        var response = RagQueryResponse.from("id", "configured-model", answer);
        assertTrue(response.generationSkipped());
        assertTrue(response.sources().isEmpty());
        assertEquals(0, response.generationMillis());
    }

    @Test void unavailableMetricsAreNullWithReasonsAndNoInventedHistoricalTimestamp() throws Exception {
        var metric = new DashboardMetric(null, Unit.RATIO, Availability.NO_DATA, "REPORT_MISSING", null, null, null, report);
        var json = mapper.readTree(mapper.writeValueAsString(metric));
        assertTrue(json.get("value").isNull());
        assertEquals("NO_DATA", json.get("availability").asText());
        assertTrue(json.at("/source/measuredAt").isNull());
        assertTrue(json.at("/source/runId").isNull());
        assertThrows(IllegalArgumentException.class, () -> new DashboardMetric(0.0, Unit.RATIO, Availability.NO_DATA, "REPORT_MISSING", null, null, null, report));
        assertThrows(IllegalArgumentException.class, () -> new DashboardMetric(null, Unit.RATIO, Availability.NOT_AVAILABLE, null, null, null, null, report));
    }

    @Test void distinguishesRealZeroFromUndefinedRatiosAndRejectsNonFiniteScores() {
        var zero = new DashboardMetric(0.0, Unit.RATIO, Availability.AVAILABLE, null, 0L, 4L, null, report);
        assertEquals(0.0, zero.value());
        var undefined = new DashboardMetric(null, Unit.RATIO, Availability.NOT_APPLICABLE, "NO_ELIGIBLE_CASES", 0L, 0L, null, report);
        assertNull(undefined.value());
        assertThrows(IllegalArgumentException.class, () -> new DashboardMetric(1.0, Unit.RATIO, Availability.AVAILABLE, null, 0L, 0L, null, report));
        assertThrows(IllegalArgumentException.class, () -> new DashboardMetric(0.5, Unit.RATIO, Availability.AVAILABLE, null, 1L, 4L, null, report));
        for (double value : new double[]{Double.NaN, Double.POSITIVE_INFINITY, -1}) {
            assertThrows(IllegalArgumentException.class, () -> new DashboardMetric(value, Unit.COUNT, Availability.AVAILABLE, null, null, null, null, report));
        }
    }

    @Test void latencyMeansRequireSamplesAndCanRetainHistoricalProvenance() throws Exception {
        Instant measured = Instant.parse("2026-01-02T03:04:05Z");
        var source = new Source(SourceType.HISTORICAL_REPORT, "rag-generation-v1", "run-1", measured);
        var metric = new DashboardMetric(25.0, Unit.MILLISECONDS, Availability.AVAILABLE, null, null, null, 16L, source);
        assertEquals("2026-01-02T03:04:05Z", mapper.readTree(mapper.writeValueAsString(metric)).at("/source/measuredAt").asText());
        assertThrows(IllegalArgumentException.class, () -> new DashboardMetric(0.0, Unit.MILLISECONDS, Availability.AVAILABLE, null, null, null, 0L, source));
        assertThrows(IllegalArgumentException.class, () -> new DashboardMetric(1.5, Unit.COUNT, Availability.AVAILABLE, null, null, null, null, source));
    }

    @Test void statusAndModelInventoryKeepMissingAndConfiguredStatesDistinct() throws Exception {
        Instant now = Instant.parse("2026-01-02T03:04:05Z");
        var status = new SystemStatusResponse("id", SystemStatusResponse.OverallStatus.DEGRADED, now,
                List.of(new SystemStatusResponse.ComponentStatus(SystemStatusResponse.Component.OLLAMA,
                        SystemStatusResponse.Availability.DOWN, "CONNECTION_FAILED", null)));
        var json = mapper.readTree(mapper.writeValueAsString(status));
        assertEquals("DEGRADED", json.get("status").asText());
        assertEquals("2026-01-02T03:04:05Z", json.get("checkedAt").asText());
        var models = new ModelsResponse("id", now, List.of(), "llama3.1:8b", "nomic-embed-text");
        assertTrue(models.installedModels().isEmpty());
        assertEquals("llama3.1:8b", models.configuredChatModel());
    }

    @Test void logicalReferencesRejectPrivatePathsAndAnActualEmptyKnowledgeDirectoryCanHaveZero() {
        for (String reference : new String[]{"C:\\private\\report.json", "/private/report.json", "../report", ""}) {
            assertThrows(IllegalArgumentException.class, () -> new Source(SourceType.HISTORICAL_REPORT, reference, null, null));
        }
        var files = new Source(SourceType.KNOWLEDGE_FILES, "knowledge-billing", null, null);
        var count = new DashboardMetric(0.0, Unit.COUNT, Availability.AVAILABLE, null, null, null, null, files);
        assertEquals(0.0, count.value());
        assertEquals(Availability.AVAILABLE, count.availability());
    }

    @Test void plainMarkdownFilenameCanRoundTripAsPublicFilter(@TempDir Path temp) throws Exception {
        try (var validation = Validation.buildDefaultValidatorFactory()) {
            for (String filename : List.of("policy.md", "政策 文档.md")) {
                var file = temp.resolve(filename);
                Files.writeString(file, "# Policy\n\nPublic policy text");
                var document = new DocumentLoader().load(file);
                var chunk = new Chunk("C1", document.id(), document.content(), document.source(), 0, document.content().length(), List.of());
                var hits = List.of(new RetrievalResult(chunk, 0.9));
                var context = new ContextBuilder(12000).build(hits);
                var answer = new RagAnswer("question", "answer", hits, context, new RagPromptBuilder().build("question", context),
                        List.of(), List.of(), 1, 2, false);
                String publicId = RagQueryResponse.from("id", "model", answer).retrievedChunks().get(0).documentId();
                var request = new RagQueryRequest("question", 3, null, publicId);
                assertTrue(validation.getValidator().validate(request).isEmpty(), filename);
                assertEquals(filename, request.toRetrievalOptions().documentId());
            }
        }
    }

    @Test void dashboardGroupsEnforceEveryFieldsUnitAndSourceIncludingUnavailableValues() {
        var files = new Source(SourceType.KNOWLEDGE_FILES, "knowledge-billing", null, null);
        var db = new Source(SourceType.DATABASE, "active-corpus", null, null);
        var fileCount = new DashboardMetric(0.0, Unit.COUNT, Availability.AVAILABLE, null, null, null, null, files);
        var count = new DashboardMetric(0.0, Unit.COUNT, Availability.AVAILABLE, null, null, null, null, db);
        var dimensions = new DashboardMetric(null, Unit.DIMENSIONS, Availability.NOT_AVAILABLE, "DB_UNAVAILABLE", null, null, null, db);
        var ratio = new DashboardMetric(null, Unit.RATIO, Availability.NO_DATA, "REPORT_MISSING", null, null, null, report);
        var latency = new DashboardMetric(null, Unit.MILLISECONDS, Availability.NOT_APPLICABLE, "NO_SAMPLES", null, null, 0L, report);
        var historicalCount = new DashboardMetric(13.0, Unit.COUNT, Availability.AVAILABLE, null, null, null, null, report);
        assertDoesNotThrow(() -> new DashboardSummaryResponse.KnowledgeBase(fileCount, count, count, dimensions));
        assertDoesNotThrow(() -> new DashboardSummaryResponse.Evaluation(ratio, ratio, ratio, ratio));
        assertDoesNotThrow(() -> new DashboardSummaryResponse.Performance(latency, latency, latency));
        DashboardMetric[] knowledge = {fileCount, count, count, dimensions};
        for (int i = 0; i < 4; i++) {
            var changed = knowledge.clone(); changed[i] = historicalCount;
            assertThrows(IllegalArgumentException.class, () -> new DashboardSummaryResponse.KnowledgeBase(changed[0], changed[1], changed[2], changed[3]));
        }
        for (int i = 0; i < 4; i++) {
            var changed = new DashboardMetric[]{ratio, ratio, ratio, ratio}; changed[i] = count;
            assertThrows(IllegalArgumentException.class, () -> new DashboardSummaryResponse.Evaluation(changed[0], changed[1], changed[2], changed[3]));
        }
        for (int i = 0; i < 3; i++) {
            var changed = new DashboardMetric[]{latency, latency, latency}; changed[i] = historicalCount;
            assertThrows(IllegalArgumentException.class, () -> new DashboardSummaryResponse.Performance(changed[0], changed[1], changed[2]));
        }
        var dbRatio = new DashboardMetric(0.0, Unit.RATIO, Availability.AVAILABLE, null, 0L, 4L, null, db);
        assertThrows(IllegalArgumentException.class, () -> new DashboardSummaryResponse.Evaluation(ratio, ratio, ratio, dbRatio));
        var dbLatency = new DashboardMetric(0.0, Unit.MILLISECONDS, Availability.AVAILABLE, null, null, null, 1L, db);
        assertThrows(IllegalArgumentException.class, () -> new DashboardSummaryResponse.Performance(dbLatency, latency, latency));
    }

    @Test void freeTextProjectionIsExplicitlyUntrustedAndNotRedacted() {
        var context = new ContextBuilder(12000).build(List.of());
        String text = "C:\\private\\knowledge.md PRIVATE_MODEL_TEXT";
        var answer = new RagAnswer("question", text, List.of(), context, new RagPromptBuilder().build("question", context),
                List.of(), List.of("PRIVATE_CITATION"), 1, 2, false);
        var response = RagQueryResponse.from("id", "model", answer);
        assertEquals(text, response.answer());
        assertEquals(List.of("PRIVATE_CITATION"), response.invalidCitationIds());
    }
}
