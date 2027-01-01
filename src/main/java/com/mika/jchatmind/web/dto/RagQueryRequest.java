package com.mika.jchatmind.web.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.mika.jchatmind.rag.RetrievalOptions;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import com.mika.jchatmind.web.validation.NonBlankText;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

@JsonIgnoreProperties(ignoreUnknown = true)
public record RagQueryRequest(
        @NonBlankText(message = "question must not be blank")
        @Size(max = 8000, message = "question must contain at most 8000 characters") String question,
        @Min(value = 1, message = "topK must be at least 1")
        @Max(value = 20, message = "topK must be at most 20") Integer topK,
        @DecimalMin(value = "-1.0", message = "minimumSimilarity must be at least -1")
        @DecimalMax(value = "1.0", message = "minimumSimilarity must be at most 1") Double minimumSimilarity,
        @Size(max = 128, message = "documentId must contain at most 128 UTF-16 code units")
        @Pattern(regexp = "[\\p{L}\\p{N}][\\p{L}\\p{N} ._-]{0,127}",
                message = "documentId must start with a letter or digit and contain only letters, digits, spaces, dots, underscores or hyphens")
        String documentId) {

    public RagQueryRequest {
        if (topK == null) topK = 3;
    }

    /** HTTP validation bounds are separate from the existing domain options. Text/prefixes are not rewritten. */
    public RetrievalOptions toRetrievalOptions() {
        return new RetrievalOptions(topK, minimumSimilarity, documentId);
    }
}
