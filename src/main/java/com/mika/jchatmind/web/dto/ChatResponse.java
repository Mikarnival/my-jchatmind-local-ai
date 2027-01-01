package com.mika.jchatmind.web.dto;

/** Also used for BillingAgent replies; no fabricated tool trace or shared conversation ID. */
public record ChatResponse(String requestId, String answer, String model, double durationMillis) {}
