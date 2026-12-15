package com.mika.jchatmind.rag;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CosineSimilarityTest {
    @Test
    void identicalVectors() {
        assertEquals(1, CosineSimilarity.calculate(new float[]{1, 2}, new float[]{1, 2}), 1e-12);
    }

    @Test
    void oppositeVectors() {
        assertEquals(-1, CosineSimilarity.calculate(new float[]{1, 2}, new float[]{-1, -2}), 1e-12);
    }

    @Test
    void orthogonalVectors() {
        assertEquals(0, CosineSimilarity.calculate(new float[]{1, 0}, new float[]{0, 1}), 1e-12);
    }

    @Test
    void proportionalVectorsAndMagnitude() {
        assertEquals(1, CosineSimilarity.calculate(new float[]{3, 4}, new float[]{6, 8}), 1e-12);
        assertEquals(5, CosineSimilarity.magnitude(new float[]{3, 4}), 1e-12);
    }

    @Test
    void rejectsEmptyAndZeroVectors() {
        assertThrows(IllegalArgumentException.class, () -> CosineSimilarity.calculate(new float[0], new float[0]));
        assertThrows(IllegalArgumentException.class, () -> CosineSimilarity.calculate(new float[]{0, 0}, new float[]{1, 2}));
    }

    @Test
    void rejectsIncompatibleAndInvalidVectors() {
        assertThrows(IllegalArgumentException.class, () -> CosineSimilarity.calculate(new float[]{1}, new float[]{1, 2}));
        assertThrows(IllegalArgumentException.class, () -> CosineSimilarity.magnitude(null));
        assertThrows(IllegalArgumentException.class, () -> CosineSimilarity.magnitude(new float[]{Float.NaN}));
        assertThrows(IllegalArgumentException.class, () -> CosineSimilarity.magnitude(new float[]{Float.POSITIVE_INFINITY}));
    }
}
