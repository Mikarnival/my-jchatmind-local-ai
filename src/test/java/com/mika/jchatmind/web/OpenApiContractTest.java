package com.mika.jchatmind.web;

import com.mika.jchatmind.web.dto.*;
import com.mika.jchatmind.web.error.ApiErrorCode;
import jakarta.validation.constraints.Size;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** Uses the YAML parser already provided by Spring Boot; no OpenAPI runtime/framework dependency. */
class OpenApiContractTest {
    private static Map<?, ?> contract;
    @BeforeAll static void read() throws Exception {
        try (var reader = Files.newBufferedReader(Path.of("docs/api/openapi.yaml"), StandardCharsets.UTF_8)) {
            contract = new Yaml().load(reader);
        }
    }
    private Map<?, ?> schema(String name) { return (Map<?, ?>) ((Map<?, ?>) ((Map<?, ?>) contract.get("components")).get("schemas")).get(name); }
    private Map<?, ?> properties(String name) { return (Map<?, ?>) schema(name).get("properties"); }

    @Test void definesOnlyTheSixAgreedBusinessPathsAndResolvesEveryLocalReference() {
        assertEquals("3.0.3", contract.get("openapi"));
        assertEquals(Set.of("/api/chat", "/api/rag/query", "/api/billing/ask", "/api/system/status", "/api/models", "/api/dashboard/summary"),
                ((Map<?, ?>) contract.get("paths")).keySet());
        verifyReferences(contract);
    }
    private void verifyReferences(Object node) {
        if (node instanceof Map<?, ?> map) {
            if (map.get("$ref") instanceof String reference) {
                assertTrue(reference.startsWith("#/"));
                Object resolved = contract;
                for (String segment : reference.substring(2).split("/")) {
                    resolved = ((Map<?, ?>) resolved).get(segment);
                    assertNotNull(resolved, "Unresolved reference: " + reference);
                }
            }
            map.values().forEach(this::verifyReferences);
        } else if (node instanceof List<?> list) list.forEach(this::verifyReferences);
    }

    @Test void recordFieldsMatchThePublishedSchemasIncludingNullableMetadata() {
        Map<String, Class<?>> records = Map.ofEntries(
                Map.entry("ChatRequest", ChatRequest.class), Map.entry("RagQueryRequest", RagQueryRequest.class),
                Map.entry("ChatResponse", ChatResponse.class), Map.entry("RagQueryResponse", RagQueryResponse.class),
                Map.entry("RetrievedChunk", RagQueryResponse.RetrievedChunk.class), Map.entry("SuppliedSource", RagQueryResponse.SuppliedSource.class),
                Map.entry("SystemStatusResponse", SystemStatusResponse.class), Map.entry("ComponentStatus", SystemStatusResponse.ComponentStatus.class),
                Map.entry("ModelsResponse", ModelsResponse.class), Map.entry("DashboardMetric", DashboardMetric.class),
                Map.entry("MetricSource", DashboardMetric.Source.class), Map.entry("DashboardSummaryResponse", DashboardSummaryResponse.class),
                Map.entry("KnowledgeBaseSummary", DashboardSummaryResponse.KnowledgeBase.class),
                Map.entry("EvaluationSummary", DashboardSummaryResponse.Evaluation.class),
                Map.entry("PerformanceSummary", DashboardSummaryResponse.Performance.class));
        records.forEach((name, record) -> assertEquals(properties(name).keySet(), Arrays.stream(record.getRecordComponents())
                .map(java.lang.reflect.RecordComponent::getName).collect(Collectors.toSet()), name));
        assertEquals(true, ((Map<?, ?>) properties("DashboardMetric").get("value")).get("nullable"));
        assertEquals(true, ((Map<?, ?>) properties("MetricSource").get("measuredAt")).get("nullable"));
    }

    @Test void publishedMessageLimitsDefaultsAndErrorCodesMatchJava() throws Exception {
        int actualLimit = ChatRequest.class.getDeclaredField("message").getAnnotation(Size.class).max();
        assertEquals(actualLimit, ((Map<?, ?>) properties("ChatRequest").get("message")).get("maxLength"));
        assertEquals(actualLimit, ((Map<?, ?>) properties("RagQueryRequest").get("question")).get("maxLength"));
        var k = (Map<?, ?>) properties("RagQueryRequest").get("topK");
        assertEquals(new RagQueryRequest("Question", null, null, null).topK(), k.get("default"));
        var publishedCodes = (List<?>) ((Map<?, ?>) properties("ApiProblem").get("code")).get("enum");
        assertEquals(Arrays.stream(ApiErrorCode.values()).map(Enum::name).toList(), publishedCodes);
    }

    @Test void schemaNodesHaveOnlyTheSupportedOpenApiKeywordsAndValidRequiredFields() {
        var schemas = (Map<?, ?>) ((Map<?, ?>) contract.get("components")).get("schemas");
        schemas.forEach((name, value) -> verifySchemaShape((Map<?, ?>) value, name.toString()));
    }
    private void verifySchemaShape(Map<?, ?> schema, String path) {
        var keywords = Set.of("$ref", "type", "format", "description", "required", "properties", "enum", "nullable",
                "minimum", "maximum", "default", "minLength", "maxLength", "pattern", "items", "additionalProperties", "allOf");
        assertTrue(keywords.containsAll(schema.keySet()), () -> "Unexpected schema key at " + path + ": " + schema.keySet());
        if (schema.get("properties") instanceof Map<?, ?> properties) {
            if (schema.get("required") instanceof List<?> required) assertTrue(properties.keySet().containsAll(required), path);
            properties.forEach((name, value) -> verifySchemaShape((Map<?, ?>) value, path + "." + name));
        }
        if (schema.get("items") instanceof Map<?, ?> items) verifySchemaShape(items, path + "[]");
        if (schema.get("allOf") instanceof List<?> parts) parts.forEach(part -> verifySchemaShape((Map<?, ?>) part, path + ".allOf"));
    }

    private Map<?, ?> resolve(Map<?, ?> node) {
        if (!(node.get("$ref") instanceof String ref)) return node;
        Object value = contract;
        for (String segment : ref.substring(2).split("/")) value = ((Map<?, ?>) value).get(segment);
        return (Map<?, ?>) value;
    }

    @Test void eachOperationHasIndependentMethodsMediaAndStatusRequirements() {
        assertOperations(contract);
    }
    private void assertOperations(Map<?, ?> document) {
        var paths = (Map<?, ?>) document.get("paths");
        for (String path : List.of("/api/chat", "/api/rag/query", "/api/billing/ask", "/api/system/status", "/api/models", "/api/dashboard/summary")) {
            boolean post = List.of("/api/chat", "/api/rag/query", "/api/billing/ask").contains(path);
            var item = (Map<?, ?>) paths.get(path);
            assertEquals(Set.of(post ? "post" : "get"), item.keySet(), path);
            var operation = (Map<?, ?>) item.get(post ? "post" : "get");
            var responses = (Map<?, ?>) operation.get("responses");
            Set<String> statuses = post ? (path.equals("/api/billing/ask") ? Set.of("200", "400", "404", "405", "415", "500", "502", "503", "504")
                    : Set.of("200", "400", "405", "415", "500", "502", "503", "504"))
                    : (path.equals("/api/models") ? Set.of("200", "405", "500", "502", "503", "504") : Set.of("200", "405", "500"));
            assertEquals(statuses, responses.keySet(), path);
            if (post) {
                var body = resolve((Map<?, ?>) operation.get("requestBody"));
                assertEquals(true, body.get("required"), path);
                var content = (Map<?, ?>) body.get("content");
                assertEquals(Set.of("application/json"), content.keySet(), path);
                assertEquals("#/components/schemas/" + (path.equals("/api/rag/query") ? "RagQueryRequest" : "ChatRequest"),
                        ((Map<?, ?>) ((Map<?, ?>) content.get("application/json")).get("schema")).get("$ref"));
            } else assertNull(operation.get("requestBody"), path);
            responses.forEach((code, raw) -> {
                var response = resolve((Map<?, ?>) raw);
                var headers = (Map<?, ?>) response.get("headers");
                assertNotNull(headers.get("X-Request-Id"), path + code);
                if (code.equals("405")) assertNotNull(headers.get("Allow"));
                var content = (Map<?, ?>) response.get("content");
                String media = code.equals("200") ? "application/json" : "application/problem+json";
                assertEquals(Set.of(media), content.keySet(), path + code);
                String expected = code.equals("200") ? switch (path) {
                    case "/api/chat", "/api/billing/ask" -> "ChatResponse";
                    case "/api/rag/query" -> "RagQueryResponse";
                    case "/api/system/status" -> "SystemStatusResponse";
                    case "/api/models" -> "ModelsResponse";
                    default -> "DashboardSummaryResponse";
                } : "ApiProblem";
                assertEquals("#/components/schemas/" + expected, ((Map<?, ?>) ((Map<?, ?>) content.get(media)).get("schema")).get("$ref"));
            });
        }
    }

    @Test void explicitRequestTypesRequiredNullabilityAndBounds() {
        assertEquals(List.of("message"), schema("ChatRequest").get("required"));
        assertEquals(List.of("question"), schema("RagQueryRequest").get("required"));
        for (String[] pair : new String[][]{{"ChatRequest", "message"}, {"RagQueryRequest", "question"}}) {
            var property = (Map<?, ?>) properties(pair[0]).get(pair[1]);
            assertEquals("string", property.get("type"));
            assertNotEquals(true, property.get("nullable"));
            assertEquals(1, property.get("minLength"));
            assertEquals(8000, property.get("maxLength"));
        }
        assertTopK(contract);
        var threshold = (Map<?, ?>) properties("RagQueryRequest").get("minimumSimilarity");
        assertEquals("number", threshold.get("type")); assertEquals("double", threshold.get("format"));
        assertEquals(true, threshold.get("nullable")); assertEquals(-1, threshold.get("minimum")); assertEquals(1, threshold.get("maximum"));
        var id = (Map<?, ?>) properties("RagQueryRequest").get("documentId");
        assertEquals("string", id.get("type")); assertEquals(true, id.get("nullable")); assertEquals(128, id.get("maxLength"));
        assertFalse(id.containsKey("pattern"), "Java Unicode categories must not be published as an OpenAPI 3.0.3 pattern");
    }

    @Test void portableDocumentIdSchemaAllowsSupportedExamplesAndLeavesUnicodeRulesToRuntime() {
        var id = (Map<?, ?>) properties("RagQueryRequest").get("documentId");
        // This deliberately checks only the published portable subset, not Java regex or a full schema validator.
        assertEquals(Set.of("type", "nullable", "maxLength", "description"), id.keySet());
        for (Object value : new Object[]{null, "policy.md", "BILLING-BR", "政策 文档.md", "a".repeat(128)}) {
            assertTrue(portableDocumentIdAccepts(id, value), "Supported public ID: " + value);
        }
        assertFalse(portableDocumentIdAccepts(id, 123));
        assertFalse(portableDocumentIdAccepts(id, "a".repeat(129)));
        // Portable schema intentionally underconstrains these; HTTP validation still rejects them.
        assertTrue(portableDocumentIdAccepts(id, ""));
        assertTrue(portableDocumentIdAccepts(id, "../private"));
    }

    private boolean portableDocumentIdAccepts(Map<?, ?> schema, Object value) {
        if (value == null) return Boolean.TRUE.equals(schema.get("nullable"));
        return "string".equals(schema.get("type")) && value instanceof String text
                && text.codePointCount(0, text.length()) <= ((Number) schema.get("maxLength")).intValue();
    }
    private void assertTopK(Map<?, ?> document) {
        var schemas = (Map<?, ?>) ((Map<?, ?>) document.get("components")).get("schemas");
        var property = (Map<?, ?>) ((Map<?, ?>) ((Map<?, ?>) schemas.get("RagQueryRequest")).get("properties")).get("topK");
        assertEquals("integer", property.get("type")); assertEquals(true, property.get("nullable"));
        assertEquals(1, property.get("minimum")); assertEquals(20, property.get("maximum")); assertEquals(3, property.get("default"));
    }

    @Test void responseFieldTypesRequiredAndNullabilityAreFixed() {
        Map<String, String> fields = Map.ofEntries(
                Map.entry("ChatResponse", "requestId:string answer:string model:string durationMillis:number"),
                Map.entry("RetrievedChunk", "rank:integer chunkId:string documentId:string sectionIds:array similarity:number"),
                Map.entry("SuppliedSource", "id:string chunkId:string documentId:string sectionIds:array"),
                Map.entry("RagQueryResponse", "requestId:string answer:string model:string retrievedChunks:array sources:array citedSourceIds:array invalidCitationIds:array omittedChunkIds:array contextCharacters:integer contextCharacterLimit:integer generationSkipped:boolean retrievalMillis:number generationMillis:number"),
                Map.entry("ComponentStatus", "component:string status:string reason:string? model:string?"),
                Map.entry("SystemStatusResponse", "requestId:string status:string checkedAt:string components:array"),
                Map.entry("ModelsResponse", "requestId:string checkedAt:string installedModels:array configuredChatModel:string configuredEmbeddingModel:string"),
                Map.entry("MetricSource", "type:string reference:string runId:string? measuredAt:string?"),
                Map.entry("DashboardMetric", "value:number? unit:string availability:string reason:string? numerator:integer? denominator:integer? sampleCount:integer? source:@MetricSource"),
                Map.entry("KnowledgeBaseSummary", "documentCount:@KnowledgeFileCount indexedDocumentCount:@DatabaseCount chunkCount:@DatabaseCount embeddingDimensions:@DatabaseDimensions"),
                Map.entry("EvaluationSummary", "toolExactMatch:@HistoricalRatio requiredFactMatch:@HistoricalRatio currencyCompliance:@HistoricalRatio overallPassRate:@HistoricalRatio"),
                Map.entry("PerformanceSummary", "retrievalLatency:@HistoricalLatency generationLatency:@HistoricalLatency judgeLatency:@HistoricalLatency"),
                Map.entry("DashboardSummaryResponse", "requestId:string observedAt:string knowledgeBase:@KnowledgeBaseSummary evaluation:@EvaluationSummary performance:@PerformanceSummary"),
                Map.entry("FieldViolation", "field:string message:string"),
                Map.entry("ApiProblem", "type:string title:string status:integer detail:string instance:string code:string requestId:string errors:array"));
        fields.forEach((name, signature) -> {
            var expected = new java.util.HashSet<String>();
            for (String entry : signature.split(" ")) {
                String[] pair = entry.split(":"); expected.add(pair[0]);
                var property = (Map<?, ?>) properties(name).get(pair[0]);
                assertNotNull(property, name + entry);
                boolean nullable = pair[1].endsWith("?");
                String type = pair[1].replace("?", "");
                if (type.startsWith("@")) assertEquals("#/components/schemas/" + type.substring(1), property.get("$ref"));
                else assertEquals(type, property.get("type"), name + entry);
                assertEquals(nullable, Boolean.TRUE.equals(property.get("nullable")), name + entry);
            }
            assertEquals(expected, properties(name).keySet(), name);
            assertEquals(expected, Set.copyOf((List<?>) schema(name).get("required")), name);
        });
        for (var entry : Map.of("KnowledgeFileCount", List.of("COUNT", "KNOWLEDGE_FILES"), "DatabaseCount", List.of("COUNT", "DATABASE"),
                "DatabaseDimensions", List.of("DIMENSIONS", "DATABASE"), "HistoricalRatio", List.of("RATIO", "HISTORICAL_REPORT"),
                "HistoricalLatency", List.of("MILLISECONDS", "HISTORICAL_REPORT")).entrySet()) {
            var parts = (List<?>) schema(entry.getKey()).get("allOf");
            var props = (Map<?, ?>) ((Map<?, ?>) parts.get(1)).get("properties");
            assertEquals(List.of(entry.getValue().get(0)), ((Map<?, ?>) props.get("unit")).get("enum"));
            var sources = (List<?>) ((Map<?, ?>) props.get("source")).get("allOf");
            assertEquals(List.of(entry.getValue().get(1)), ((Map<?, ?>) ((Map<?, ?>) ((Map<?, ?>) sources.get(1)).get("properties")).get("type")).get("enum"));
        }
    }

    @Test void contractChecksRejectTopKMethodAndMediaMutations() {
        String yaml = new Yaml().dump(contract);
        assertThrows(AssertionError.class, () -> assertTopK(new Yaml().load(yaml.replace("maximum: 20", "maximum: 21")))) ;
        @SuppressWarnings("unchecked") var methodMutation = (Map<String, Object>) new Yaml().load(yaml);
        @SuppressWarnings("unchecked") var path = (Map<String, Object>) ((Map<?, ?>) methodMutation.get("paths")).get("/api/chat");
        path.put("get", path.remove("post"));
        assertThrows(AssertionError.class, () -> assertOperations(methodMutation));
        @SuppressWarnings("unchecked") var mediaMutation = (Map<String, Object>) new Yaml().load(yaml);
        var responses = (Map<?, ?>) ((Map<?, ?>) ((Map<?, ?>) ((Map<?, ?>) mediaMutation.get("paths")).get("/api/chat")).get("post")).get("responses");
        responses.remove("415");
        assertThrows(AssertionError.class, () -> assertOperations(mediaMutation));
        var statuses = Arrays.stream(ApiErrorCode.values()).collect(Collectors.toMap(Enum::name, code -> code.status().value()));
        assertErrorStatuses(statuses);
        statuses.put("DEPENDENCY_UNAVAILABLE", 502);
        assertThrows(AssertionError.class, () -> assertErrorStatuses(statuses));
    }

    private void assertErrorStatuses(Map<String, Integer> actual) {
        assertEquals(Map.ofEntries(Map.entry("VALIDATION_ERROR", 400), Map.entry("MALFORMED_REQUEST", 400),
                Map.entry("RESOURCE_NOT_FOUND", 404), Map.entry("METHOD_NOT_ALLOWED", 405), Map.entry("UNSUPPORTED_MEDIA_TYPE", 415),
                Map.entry("CAPABILITY_DISABLED", 503), Map.entry("DEPENDENCY_UNAVAILABLE", 503), Map.entry("MODEL_UNAVAILABLE", 503),
                Map.entry("UPSTREAM_TIMEOUT", 504), Map.entry("UPSTREAM_BAD_RESPONSE", 502), Map.entry("HTTP_ERROR", 500), Map.entry("INTERNAL_ERROR", 500)), actual);
    }

    @Test void responseBoundsFormatsArrayItemsAndStateEnumsAreIndependent() {
        for (String pair : List.of("ChatResponse.durationMillis", "RagQueryResponse.contextCharacters", "RagQueryResponse.retrievalMillis",
                "RagQueryResponse.generationMillis", "DashboardMetric.value", "DashboardMetric.numerator", "DashboardMetric.denominator", "DashboardMetric.sampleCount")) {
            var property = property(pair); assertEquals(0, property.get("minimum"), pair);
        }
        assertEquals(1, property("RetrievedChunk.rank").get("minimum"));
        assertEquals(1, property("RagQueryResponse.contextCharacterLimit").get("minimum"));
        assertEquals(400, property("ApiProblem.status").get("minimum"));
        assertEquals(599, property("ApiProblem.status").get("maximum"));
        for (String pair : List.of("ChatResponse.requestId", "RagQueryResponse.requestId", "SystemStatusResponse.requestId", "ModelsResponse.requestId", "DashboardSummaryResponse.requestId", "ApiProblem.requestId"))
            assertEquals("uuid", property(pair).get("format"), pair);
        for (String pair : List.of("SystemStatusResponse.checkedAt", "ModelsResponse.checkedAt", "MetricSource.measuredAt", "DashboardSummaryResponse.observedAt"))
            assertEquals("date-time", property(pair).get("format"), pair);
        for (String pair : List.of("RetrievedChunk.sectionIds", "SuppliedSource.sectionIds", "RagQueryResponse.citedSourceIds", "RagQueryResponse.invalidCitationIds", "RagQueryResponse.omittedChunkIds", "ModelsResponse.installedModels"))
            assertEquals(Map.of("type", "string"), property(pair).get("items"), pair);
        for (var entry : Map.of("RagQueryResponse.retrievedChunks", "RetrievedChunk", "RagQueryResponse.sources", "SuppliedSource", "SystemStatusResponse.components", "ComponentStatus", "ApiProblem.errors", "FieldViolation").entrySet())
            assertEquals(Map.of("$ref", "#/components/schemas/" + entry.getValue()), property(entry.getKey()).get("items"));
        assertEquals(List.of("UP", "DEGRADED"), property("SystemStatusResponse.status").get("enum"));
        assertEquals(List.of("UP", "DOWN", "DISABLED", "NOT_CONFIGURED", "UNKNOWN"), property("ComponentStatus.status").get("enum"));
        assertEquals(List.of("OLLAMA", "POSTGRESQL", "PGVECTOR", "BILLING_API", "CHAT_MODEL", "EMBEDDING_MODEL"), property("ComponentStatus.component").get("enum"));
        assertEquals(List.of("AVAILABLE", "NO_DATA", "NOT_AVAILABLE", "NOT_APPLICABLE"), property("DashboardMetric.availability").get("enum"));
        assertEquals(List.of("COUNT", "DIMENSIONS", "RATIO", "MILLISECONDS"), property("DashboardMetric.unit").get("enum"));
        assertEquals(List.of("KNOWLEDGE_FILES", "DATABASE", "CONFIGURATION", "HISTORICAL_REPORT"), property("MetricSource.type").get("enum"));
        var ratioParts = (List<?>) schema("HistoricalRatio").get("allOf");
        var ratioValue = (Map<?, ?>) ((Map<?, ?>) ((Map<?, ?>) ratioParts.get(1)).get("properties")).get("value");
        assertEquals(1, ratioValue.get("maximum")); assertEquals(true, ratioValue.get("nullable"));
    }

    private Map<?, ?> property(String qualified) {
        String[] parts = qualified.split("\\."); return (Map<?, ?>) properties(parts[0]).get(parts[1]);
    }
}
