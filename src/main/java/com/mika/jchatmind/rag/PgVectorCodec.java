package com.mika.jchatmind.rag;

import java.util.StringJoiner;

/** PostgreSQL vector text representation; passed as a bound parameter, never SQL. */
final class PgVectorCodec {
    static final int DIMENSIONS = 768;

    private PgVectorCodec() {}

    static String encode(float[] vector) {
        if (vector == null || vector.length != DIMENSIONS) {
            throw new IllegalArgumentException("Expected a 768-dimensional embedding");
        }
        if (CosineSimilarity.magnitude(vector) == 0) {
            throw new IllegalArgumentException("Zero vectors have undefined cosine distance");
        }
        StringJoiner text = new StringJoiner(",", "[", "]");
        for (float value : vector) {
            text.add(Float.toString(value));
        }
        return text.toString();
    }

    static float[] decode(String text) {
        String[] parts = text.substring(1, text.length() - 1).split(",");
        float[] vector = new float[parts.length];
        for (int i = 0; i < parts.length; i++) {
            vector[i] = Float.parseFloat(parts[i]);
        }
        encode(vector); // Apply the same dimension and finite-value checks on reads.
        return vector;
    }
}
