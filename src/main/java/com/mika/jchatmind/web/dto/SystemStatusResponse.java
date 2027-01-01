package com.mika.jchatmind.web.dto;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.Instant;
import java.util.List;

/** UP for a model means installed/available, not necessarily loaded or generating successfully. */
public record SystemStatusResponse(String requestId, OverallStatus status,
                                   @JsonFormat(shape = JsonFormat.Shape.STRING) Instant checkedAt,
                                   List<ComponentStatus> components) {
    public SystemStatusResponse { components = List.copyOf(components); }

    public enum OverallStatus { UP, DEGRADED }
    public enum Component { OLLAMA, POSTGRESQL, PGVECTOR, BILLING_API, CHAT_MODEL, EMBEDDING_MODEL }
    public enum Availability { UP, DOWN, DISABLED, NOT_CONFIGURED, UNKNOWN }
    public record ComponentStatus(Component component, Availability status, String reason, String model) {}
}
