package com.mika.jchatmind.rag;

import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import java.util.Arrays;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class EmbeddingServiceTest {
    @Test
    void rejectsInvalidInputsBeforeCallingModel() {
        var model = mock(EmbeddingModel.class);
        var service = new EmbeddingService(model);
        assertThrows(IllegalArgumentException.class, () -> service.embed((String) null));
        assertThrows(IllegalArgumentException.class, () -> service.embed(" \n"));
        assertThrows(IllegalArgumentException.class, () -> service.embed((List<String>) null));
        assertThrows(IllegalArgumentException.class, () -> service.embed(List.of()));
        assertThrows(IllegalArgumentException.class, () -> service.embed(Arrays.asList("valid", null)));
        verifyNoInteractions(model);
    }

    @Test
    void embeddedChunkDefensivelyCopiesVector() {
        var chunk = new Chunk("c", "d", "text", "test.md", 0, 4, List.of());
        float[] vector = {1, 2};
        var embedded = new EmbeddedChunk(chunk, vector);
        vector[0] = 9;
        embedded.embedding()[1] = 9;
        assertArrayEquals(new float[]{1, 2}, embedded.embedding());
        assertSame(chunk, embedded.chunk());
    }
}
