package com.mika.jchatmind.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.mika.jchatmind.web.validation.NonBlankText;
import jakarta.validation.constraints.Size;

/** Shared single-turn input for general chat and the existing BillingAgent. No model override. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ChatRequest(
        @NonBlankText(message = "message must not be blank")
        @Size(max = 8000, message = "message must contain at most 8000 characters") String message) {}
