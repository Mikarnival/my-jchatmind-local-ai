package com.mika.jchatmind.rag;

import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;

/** Sends the supplied text unchanged; task prefixes are the caller's choice. */
@Service
public class EmbeddingService {
    private final EmbeddingModel model;

    public EmbeddingService(EmbeddingModel model) {
        this.model = Objects.requireNonNull(model);
    }

    public float[] embed(String text) {
        validate(text);
        return model.embed(text);
    }

    /** Validates the whole batch before sending it; output order matches input order. */
    public List<float[]> embed(List<String> texts) {
        if (texts == null || texts.isEmpty()) {
            throw new IllegalArgumentException("Texts must not be null or empty");
        }
        texts.forEach(EmbeddingService::validate);
        return model.embed(List.copyOf(texts));
    }

    private static void validate(String text) {
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("Text must not be null or blank");
        }
    }
}
