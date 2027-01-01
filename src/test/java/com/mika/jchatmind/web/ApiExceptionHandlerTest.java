package com.mika.jchatmind.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mika.jchatmind.web.dto.ChatRequest;
import com.mika.jchatmind.web.error.*;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;
import org.springframework.context.annotation.Profile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.validation.beanvalidation.LocalValidatorFactoryBean;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** These fixture routes exist only in tests; no business endpoint is implemented in US-07.01. */
class ApiExceptionHandlerTest {
    private MockMvc mvc;
    private LocalValidatorFactoryBean validator;
    private final ObjectMapper mapper = new ObjectMapper();
    @BeforeEach void start() {
        validator = new LocalValidatorFactoryBean();
        validator.afterPropertiesSet();
        mvc = MockMvcBuilders.standaloneSetup(new ContractFixture()).setValidator(validator)
                .setControllerAdvice(new ApiExceptionHandler()).addFilters(new ApiRequestIdFilter()).build();
    }
    @AfterEach void stop() { validator.close(); }

    @RestController
    @Profile("api-contract-test-fixture")
    static class ContractFixture {
        @PostMapping("/api/_contract/message") Map<String, String> message(@Valid @RequestBody ChatRequest request, HttpServletRequest servlet) {
            return Map.of("message", request.message(), "requestId", ApiRequestIdFilter.getOrCreate(servlet));
        }
        @GetMapping("/api/_contract/limit") int limit(@RequestParam @Min(value = 1, message = "limit must be at least 1") int limit) { return limit; }
        @GetMapping("/api/_contract/failure/{code}") void failure(@PathVariable ApiErrorCode code) {
            throw new ApiException(code, new IllegalStateException("jdbc://PRIVATE_HOST password=PRIVATE_PASSWORD"));
        }
        @GetMapping("/api/_contract/unexpected") void unexpected() { throw new IllegalArgumentException("PRIVATE_EXCEPTION_DETAIL"); }
    }

    private void assertCorrelation(MvcResult result) throws Exception {
        String id = result.getResponse().getHeader(ApiRequestIdFilter.HEADER);
        assertNotNull(id);
        assertDoesNotThrow(() -> UUID.fromString(id));
        var json = mapper.readTree(result.getResponse().getContentAsString());
        assertEquals(id, json.get("requestId").asText());
        assertEquals("urn:uuid:" + id, json.get("instance").asText());
    }

    @Test void bodyValidationReturnsFieldErrorsWithoutRejectedValues() throws Exception {
        var result = mvc.perform(post("/api/_contract/message").contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"  \"}"))
                .andExpect(status().isBadRequest()).andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("message"))
                .andExpect(jsonPath("$.errors[0].rejectedValue").doesNotExist()).andReturn();
        assertCorrelation(result);
    }

    @Test void malformedAndMissingBodiesHaveSanitizedErrors() throws Exception {
        var malformed = mvc.perform(post("/api/_contract/message").contentType(MediaType.APPLICATION_JSON).content("{\"PRIVATE_INPUT\":"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("MALFORMED_REQUEST")).andReturn();
        assertFalse(malformed.getResponse().getContentAsString().contains("PRIVATE_INPUT"));
        assertCorrelation(malformed);
        mvc.perform(post("/api/_contract/message").contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    @Test void methodParameterValidationUsesTheSameContract() throws Exception {
        mvc.perform(get("/api/_contract/limit").param("limit", "0"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("limit"));
    }

    @ParameterizedTest
    @CsvSource({"CAPABILITY_DISABLED,503,The requested capability is not enabled.",
            "DEPENDENCY_UNAVAILABLE,503,A required service is unavailable.",
            "MODEL_UNAVAILABLE,503,The configured model is unavailable.",
            "UPSTREAM_TIMEOUT,504,A required service did not respond in time.",
            "UPSTREAM_BAD_RESPONSE,502,A required service returned an invalid response.",
            "RESOURCE_NOT_FOUND,404,The requested resource was not found."})
    void typedFailuresPreserveStatusWithoutLeakingUpstreamDetails(ApiErrorCode code, int expectedStatus, String expectedDetail) throws Exception {
        var result = mvc.perform(get("/api/_contract/failure/" + code))
                .andExpect(status().is(expectedStatus)).andExpect(jsonPath("$.status").value(expectedStatus))
                .andExpect(jsonPath("$.code").value(code.name())).andExpect(jsonPath("$.detail").value(expectedDetail)).andReturn();
        assertFalse(result.getResponse().getContentAsString().contains("PRIVATE_"));
        assertCorrelation(result);
    }

    @Test void unexpectedExceptionsAreNotMisclassifiedAsBadUserInput() throws Exception {
        var result = mvc.perform(get("/api/_contract/unexpected"))
                .andExpect(status().isInternalServerError()).andExpect(jsonPath("$.code").value("INTERNAL_ERROR")).andReturn();
        assertFalse(result.getResponse().getContentAsString().contains("PRIVATE_EXCEPTION_DETAIL"));
    }

    @Test void methodMediaTypeAndMissingRouteErrorsRemainUnified() throws Exception {
        mvc.perform(get("/api/_contract/message")).andExpect(status().isMethodNotAllowed())
                .andExpect(header().string("Allow", containsString("POST"))).andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
        mvc.perform(post("/api/_contract/message").contentType(MediaType.TEXT_PLAIN).content("text"))
                .andExpect(status().isUnsupportedMediaType()).andExpect(jsonPath("$.code").value("UNSUPPORTED_MEDIA_TYPE"));
        mvc.perform(get("/api/_contract/missing")).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    @Test void generatesServerIdsInsteadOfTrustingIncomingHeaders() throws Exception {
        var result = mvc.perform(post("/api/_contract/message").contentType(MediaType.APPLICATION_JSON)
                        .header(ApiRequestIdFilter.HEADER, "untrusted-client-value").content("{\"message\":\"hello\"}"))
                .andExpect(status().isOk()).andReturn();
        String id = result.getResponse().getHeader(ApiRequestIdFilter.HEADER);
        assertNotEquals("untrusted-client-value", id);
        assertEquals(id, mapper.readTree(result.getResponse().getContentAsString()).get("requestId").asText());
    }
}
