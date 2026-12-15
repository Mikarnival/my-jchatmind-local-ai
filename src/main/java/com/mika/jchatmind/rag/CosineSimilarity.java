package com.mika.jchatmind.rag;

/** Manual vector mathematics, accumulating float products in double precision. */
public final class CosineSimilarity {
    private CosineSimilarity() {}

    public static double magnitude(float[] vector) {
        validate(vector);
        double squared = 0;
        for (float value : vector) {
            squared += (double) value * value;
        }
        return Math.sqrt(squared);
    }

    public static double calculate(float[] first, float[] second) {
        double firstMagnitude = magnitude(first);
        double secondMagnitude = magnitude(second);
        if (first.length != second.length) {
            throw new IllegalArgumentException("Vector dimensions must match");
        }
        if (firstMagnitude == 0 || secondMagnitude == 0) {
            throw new IllegalArgumentException("Cosine similarity is undefined for zero vectors");
        }
        double dot = 0;
        for (int i = 0; i < first.length; i++) {
            dot += (double) first[i] * second[i];
        }
        // Floating-point rounding can otherwise produce values slightly outside [-1, 1].
        return Math.max(-1, Math.min(1, dot / (firstMagnitude * secondMagnitude)));
    }

    private static void validate(float[] vector) {
        if (vector == null || vector.length == 0) {
            throw new IllegalArgumentException("Vector must not be null or empty");
        }
        for (float value : vector) {
            if (!Float.isFinite(value)) {
                throw new IllegalArgumentException("Vector values must be finite");
            }
        }
    }
}
