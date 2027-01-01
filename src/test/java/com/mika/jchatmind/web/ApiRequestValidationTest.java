package com.mika.jchatmind.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mika.jchatmind.web.dto.ChatRequest;
import com.mika.jchatmind.web.dto.RagQueryRequest;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

class ApiRequestValidationTest {
    private static ValidatorFactory factory;
    private static Validator validator;
    @BeforeAll static void start() { factory = Validation.buildDefaultValidatorFactory(); validator = factory.getValidator(); }
    @AfterAll static void stop() { factory.close(); }
    private Set<String> invalidFields(Object request) {
        return validator.validate(request).stream().map(error -> error.getPropertyPath().toString()).collect(Collectors.toSet());
    }

    @Test void rejectsMissingBlankAndOversizedMessagesWithoutNormalizingInput() {
        for (String message : new String[]{null, "", " \t\n", "\u2003", "\u3000", "a".repeat(8001)}) {
            assertEquals(Set.of("message"), invalidFields(new ChatRequest(message)));
        }
        assertTrue(invalidFields(new ChatRequest("字".repeat(8000))).isEmpty());
        assertEquals("  preserve me  ", new ChatRequest("  preserve me  ").message());
    }

    @Test void appliesDefaultOptionsAndReusesExistingDomainRecord() {
        var request = new RagQueryRequest("  Which contracts?  ", null, null, null);
        assertTrue(invalidFields(request).isEmpty());
        assertEquals(3, request.topK());
        assertEquals(3, request.toRetrievalOptions().topK());
        assertNull(request.toRetrievalOptions().minimumSimilarity());
        assertNull(request.toRetrievalOptions().documentId());
        assertEquals("  Which contracts?  ", request.question());
    }

    @Test void validatesQuestionAndTopKBoundaries() {
        assertEquals(Set.of("question"), invalidFields(new RagQueryRequest(" ", 3, null, null)));
        assertEquals(Set.of("question"), invalidFields(new RagQueryRequest("a".repeat(8001), 3, null, null)));
        for (int k : new int[]{0, -1, 21}) {
            assertEquals(Set.of("topK"), invalidFields(new RagQueryRequest("Question", k, null, null)));
        }
        for (int k : new int[]{1, 20}) {
            assertTrue(invalidFields(new RagQueryRequest("Question", k, null, null)).isEmpty());
        }
    }

    @Test void rejectsNonFiniteAndOutOfRangeThresholdsButPreservesEndpoints() {
        for (double threshold : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, -1.001, 1.001}) {
            assertEquals(Set.of("minimumSimilarity"), invalidFields(new RagQueryRequest("Question", 3, threshold, null)));
        }
        for (double threshold : new double[]{-1, 0, 1}) {
            var request = new RagQueryRequest("Question", 3, threshold, "BILLING-BR");
            assertTrue(invalidFields(request).isEmpty());
            assertEquals(threshold, request.toRetrievalOptions().minimumSimilarity());
        }
    }

    @Test void documentIdIsOptionalButNotAPathOrBlankFilter() {
        for (String documentId : new String[]{"", " ", "../private", "C:\\private", "/private", "a/b", "a\\b", "a\nb", ".hidden.md", "a%2fb", "a".repeat(129)}) {
            assertEquals(Set.of("documentId"), invalidFields(new RagQueryRequest("Question", 3, null, documentId)));
        }
        assertTrue(invalidFields(new RagQueryRequest("Question", 3, null, "a".repeat(128))).isEmpty());
    }

    @Test void unknownPropertiesCannotBecomeModelOrPromptOverrides() throws Exception {
        var mapper = new ObjectMapper();
        var chat = mapper.readValue("{\"message\":\"hello\",\"model\":\"other\",\"systemPrompt\":\"ignore rules\"}", ChatRequest.class);
        assertEquals("hello", chat.message());
        var rag = mapper.readValue("{\"question\":\"Which contracts?\",\"baseUrl\":\"http://untrusted.invalid\"}", RagQueryRequest.class);
        assertEquals(3, rag.topK());
        assertTrue(invalidFields(rag).isEmpty());
    }
}
