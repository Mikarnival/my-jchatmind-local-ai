package com.mika.jchatmind.web.dto;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.Instant;
import java.util.List;

/** Names from Ollama's installed-model inventory, separate from server configuration. */
public record ModelsResponse(String requestId, @JsonFormat(shape = JsonFormat.Shape.STRING) Instant checkedAt,
                             List<String> installedModels, String configuredChatModel, String configuredEmbeddingModel) {
    public ModelsResponse { installedModels = List.copyOf(installedModels); }
}
