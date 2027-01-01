package com.mika.jchatmind.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mika.jchatmind.web.dto.*;
import com.mika.jchatmind.web.error.*;
import jakarta.validation.Valid;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Boot's MVC slice loads the application's web configuration, without AI/JDBC/services. */
@WebMvcTest(controllers = ApiMvcConfigurationTest.Fixture.class,
        excludeFilters = @ComponentScan.Filter(type = FilterType.REGEX, pattern = "com\\.mika\\.jchatmind\\.(billing|rag|config)\\..*"))
@Import(ApiMvcConfigurationTest.Fixture.class)
@ActiveProfiles("api-mvc-test-fixture")
class ApiMvcConfigurationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired Fixture fixture;
    @BeforeEach void reset() { fixture.calls.set(0); }

    @RestController
    @Profile("api-mvc-test-fixture")
    static class Fixture {
        final AtomicInteger calls = new AtomicInteger();
        @PostMapping(value = {"/api/_mvc/chat", "/api/_mvc/billing"}, consumes = "application/json")
        ChatRequest chat(@Valid @RequestBody ChatRequest input) { calls.incrementAndGet(); return input; }
        @PostMapping(value = "/api/_mvc/rag", consumes = "application/json")
        RagQueryRequest rag(@Valid @RequestBody RagQueryRequest input) { calls.incrementAndGet(); return input; }
        @GetMapping("/api/_mvc/failure/{code}") void failure(@PathVariable ApiErrorCode code) { throw new ApiException(code); }
        @PostMapping("/outside/message") ChatRequest outside(@Valid @RequestBody ChatRequest input) { return input; }
        @PostMapping("/api/_mvc/other") Map<String, String> other(@RequestBody Map<String, String> input) { return input; }
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"message\":123}", "{\"message\":true}", "{\"message\":[]}", "{\"message\":{}}", "{\"message\":\"ok\"} {}"})
    void rejectsChatTypeCoercionAndTrailingJsonBeforeDelegate(String json) throws Exception {
        for (String route : new String[]{"chat", "billing"}) {
            mvc.perform(post("/api/_mvc/" + route).contentType("application/json").content(json))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
        }
        assertEquals(0, fixture.calls.get());
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"topK\":20.9", "\"topK\":\"5\"", "\"topK\":\"\"", "\"topK\":true", "\"minimumSimilarity\":\"0.8\"", "\"documentId\":123", "\"question\":true", "\"question\":42"})
    void rejectsRagCoercionBeforeDelegate(String member) throws Exception {
        String json = member.startsWith("\"question\"") ? "{" + member + "}" : "{\"question\":\"ok\"," + member + "}";
        mvc.perform(post("/api/_mvc/rag").contentType("application/json").content(json))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
        assertEquals(0, fixture.calls.get());
    }

    @Test void defaultsUnknownFieldsAndValidTextSurvive() throws Exception {
        for (String extra : new String[]{"", ",\"topK\":null,\"minimumSimilarity\":null,\"documentId\":null"}) {
            mvc.perform(post("/api/_mvc/rag").contentType("application/json").content("{\"question\":\"  ok　\",\"unknown\":{}" + extra + "}"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.topK").value(3)).andExpect(jsonPath("$.question").value("  ok　"));
        }
        // The global mapper and unrelated DTOs retain their existing coercion settings.
        assertEquals("42", mapper.readValue("{\"message\":42}", ChatRequest.class).message());
        assertEquals(5, mapper.readValue("{\"question\":\"ok\",\"topK\":\"5\"}", RagQueryRequest.class).topK());
        assertEquals("ok", mapper.readValue("{\"message\":\"ok\"} {}", ChatRequest.class).message());
        mvc.perform(post("/api/_mvc/other").contentType("application/json").content("{\"value\":42}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.value").value("42"));
        for (String documentId : new String[]{"policy.md", "政策 文档.md"}) {
            mvc.perform(post("/api/_mvc/rag").contentType("application/json").content(mapper.writeValueAsString(Map.of("question", "ok", "documentId", documentId))))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.documentId").value(documentId));
        }
    }

    @Test void missingAndNullTextRemainValidationErrorsAndNullBodyIsMalformed() throws Exception {
        for (String route : new String[]{"chat", "billing", "rag"}) {
            String field = route.equals("rag") ? "question" : "message";
            for (String json : new String[]{"{}", "{\"" + field + "\":null}"}) {
                mvc.perform(post("/api/_mvc/" + route).contentType("application/json").content(json))
                        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
            }
            mvc.perform(post("/api/_mvc/" + route).contentType("application/json").content("null"))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
        }
        assertEquals(0, fixture.calls.get());
    }

    @Test void unicodeBlankMatchesDomainSemanticsAndPreservesValidWhitespace() throws Exception {
        for (String text : new String[]{"", " \t\n", "\u2003", "\u3000"}) {
            for (String route : new String[]{"chat", "billing", "rag"}) {
                String field = route.equals("rag") ? "question" : "message";
                mvc.perform(post("/api/_mvc/" + route).contentType("application/json").content(mapper.writeValueAsString(Map.of(field, text))))
                        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
            }
        }
        assertEquals(0, fixture.calls.get());
        mvc.perform(post("/api/_mvc/chat").contentType("application/json").content("{\"message\":\"　valid　\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.message").value("　valid　"));
    }

    @Test void frameworkErrorsAreApiOnlyAndPreserveAllowAndMediaType() throws Exception {
        for (String route : new String[]{"chat", "billing", "rag"}) {
            mvc.perform(post("/api/_mvc/" + route).contentType("text/plain").content("text"))
                    .andExpect(status().isUnsupportedMediaType()).andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                    .andExpect(header().exists("X-Request-Id")).andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
            mvc.perform(get("/api/_mvc/" + route)).andExpect(status().isMethodNotAllowed())
                    .andExpect(header().string("Allow", org.hamcrest.Matchers.containsString("POST")))
                    .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
        }
        mvc.perform(get("/api/_mvc/missing")).andExpect(status().isNotFound())
                .andExpect(header().exists("X-Request-Id")).andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
        mvc.perform(get("/outside/missing")).andExpect(status().isNotFound()).andExpect(header().doesNotExist("X-Request-Id"))
                .andExpect(jsonPath("$.code").doesNotExist());
        mvc.perform(get("/outside/message")).andExpect(status().isMethodNotAllowed()).andExpect(header().doesNotExist("X-Request-Id"))
                .andExpect(jsonPath("$.code").doesNotExist());
    }
}
