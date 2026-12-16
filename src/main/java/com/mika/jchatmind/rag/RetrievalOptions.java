package com.mika.jchatmind.rag;

/** Null threshold means no similarity cutoff; null documentId means all documents. */
public record RetrievalOptions(int topK, Double minimumSimilarity, String documentId) {
    public RetrievalOptions {
        if (topK <= 0) {
            throw new IllegalArgumentException("Top-K must be positive");
        }
        if (minimumSimilarity != null && (!Double.isFinite(minimumSimilarity)
                || minimumSimilarity < -1 || minimumSimilarity > 1)) {
            throw new IllegalArgumentException("Similarity threshold must be in [-1, 1]");
        }
        if (documentId != null && documentId.isBlank()) {
            throw new IllegalArgumentException("Document ID must not be blank");
        }
    }
}
