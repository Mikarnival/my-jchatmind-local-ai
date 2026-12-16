package com.mika.jchatmind.rag;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PgVectorUnitTest {
    static final EmbeddingConfiguration CONFIG = new EmbeddingConfiguration("nomic-embed-text", "section", "search_document: ");

    static float[] vector(float first, float second) {
        float[] vector = new float[768];
        vector[0] = first;
        vector[1] = second;
        return vector;
    }

    static EmbeddedChunk embedded(String id, float first, float second) {
        String content = "Paid 😀";
        return new EmbeddedChunk(new Chunk(id, "TEST-DOC", content, "test.md", 2,
                2 + content.length(), List.of("PY-01", "quote'comma,")), vector(first, second));
    }

    @Test
    void vectorRoundTripAndValidation() {
        var vector = vector(0.5f, -0.5f);
        assertArrayEquals(vector, PgVectorCodec.decode(PgVectorCodec.encode(vector)));
        assertThrows(IllegalArgumentException.class, () -> PgVectorCodec.encode(new float[3]));
        assertThrows(IllegalArgumentException.class, () -> PgVectorCodec.encode(new float[768]));
        vector[4] = Float.NaN;
        assertThrows(IllegalArgumentException.class, () -> PgVectorCodec.encode(vector));
    }

    @Test
    void rejectsInvalidVectorBeforeDatabaseInteraction() {
        var jdbc = mock(JdbcTemplate.class);
        var tx = mock(TransactionTemplate.class);
        var repo = new PgVectorRepository(jdbc, tx);
        var item = new EmbeddedChunk(embedded("bad", 1, 0).chunk(), new float[]{1, 0});
        assertThrows(IllegalArgumentException.class, () -> repo.save(item, CONFIG));
        verifyNoInteractions(jdbc, tx);
    }

    @Test
    void validatesRetrievalOptionsAndPropagatesDatabaseFailure() {
        assertThrows(IllegalArgumentException.class, () -> new RetrievalOptions(0, null, null));
        assertThrows(IllegalArgumentException.class, () -> new RetrievalOptions(1, Double.NaN, null));
        assertThrows(IllegalArgumentException.class, () -> new RetrievalOptions(1, 1.1, null));
        assertThrows(IllegalArgumentException.class, () -> new RetrievalOptions(1, null, " "));
        var jdbc = mock(JdbcTemplate.class);
        when(jdbc.queryForObject(anyString(), eq(Long.class))).thenThrow(new DataAccessResourceFailureException("offline"));
        assertThrows(DataAccessResourceFailureException.class,
                () -> new PgVectorRepository(jdbc, mock(TransactionTemplate.class)).count());
    }

    @Test
    void indexingPrefixesEmbeddingsButPreservesStoredContent(@TempDir Path directory) throws Exception {
        Files.writeString(directory.resolve("test.md"), "# Test\n\nDocument ID: TEST\n\n## AB-01 — One\nBody\n");
        var embeddings = mock(EmbeddingService.class);
        var repository = mock(PgVectorRepository.class);
        when(embeddings.embed(anyList())).thenReturn(List.of(vector(1, 0)));
        var service = new IndexingService(new DocumentLoader(), new SectionBasedChunker(), embeddings, repository, CONFIG);
        var result = service.index(directory);
        assertEquals(1, result.documents());
        assertEquals(1, result.chunks());
        verify(embeddings).embed(List.of("search_document: # Test\n\n## AB-01 — One\nBody\n"));
        verify(repository).saveAll(argThat(items -> items.size() == 1
                && !items.get(0).chunk().content().startsWith("search_document:")), eq(CONFIG));
    }

    @Test
    void retrievalPrefixesQueryAndRejectsMismatchedModel() {
        var embeddings = mock(EmbeddingService.class);
        var repository = mock(PgVectorRepository.class);
        float[] vector = vector(1, 0);
        when(embeddings.embed("search_query: Which contracts?")).thenReturn(vector);
        var service = new RetrievalService(embeddings, repository, CONFIG);
        var options = new RetrievalOptions(3, 0.6, null);
        service.retrieve("Which contracts?", options);
        verify(embeddings).embed("search_query: Which contracts?");
        verify(repository).search(vector, CONFIG, options);
        assertThrows(IllegalArgumentException.class, () -> service.retrieve("question",
                new EmbeddingConfiguration("other-model", "section", "search_document: "), options));
        assertThrows(IllegalArgumentException.class, () -> service.retrieve(" ", options));
        verifyNoMoreInteractions(embeddings);
    }
}
