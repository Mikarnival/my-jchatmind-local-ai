package com.mika.jchatmind.rag;

import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

@Repository
@Profile("rag-pgvector")
public class PgVectorRepository {
    private static final String FIELDS = "id, document_id, content, source, start_offset, end_offset, section_ids";
    private static final String STORED_FIELDS = FIELDS
            + ", embedding::text AS vector_text, embedding_model, chunking_configuration, embedding_prefix";
    private static final String UPSERT = """
            INSERT INTO billing_chunks
              (id, document_id, content, source, start_offset, end_offset, section_ids,
               embedding, embedding_model, chunking_configuration, embedding_prefix)
            VALUES (?, ?, ?, ?, ?, ?, ?, CAST(? AS vector), ?, ?, ?)
            ON CONFLICT (id) DO UPDATE SET
              document_id = EXCLUDED.document_id, content = EXCLUDED.content, source = EXCLUDED.source,
              start_offset = EXCLUDED.start_offset, end_offset = EXCLUDED.end_offset,
              section_ids = EXCLUDED.section_ids, embedding = EXCLUDED.embedding
            WHERE billing_chunks.embedding_model = EXCLUDED.embedding_model
              AND billing_chunks.chunking_configuration = EXCLUDED.chunking_configuration
              AND billing_chunks.embedding_prefix = EXCLUDED.embedding_prefix
            """;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;

    public PgVectorRepository(JdbcTemplate jdbc, TransactionTemplate transactions) {
        this.jdbc = jdbc;
        this.transactions = transactions;
    }

    public void save(EmbeddedChunk chunk, EmbeddingConfiguration configuration) {
        saveAll(List.of(chunk), configuration);
    }

    /** Atomic batch: a compatibility conflict rolls back every write in this call. */
    public void saveAll(List<EmbeddedChunk> chunks, EmbeddingConfiguration configuration) {
        if (configuration == null || chunks == null) {
            throw new IllegalArgumentException("Chunks and configuration are required");
        }
        List<String> vectors = new ArrayList<>();
        for (EmbeddedChunk embedded : chunks) {
            Chunk chunk = embedded.chunk();
            if (chunk.id() == null || chunk.id().isBlank() || chunk.documentId() == null
                    || chunk.documentId().isBlank() || chunk.source() == null || chunk.content() == null
                    || chunk.startOffset() < 0 || chunk.endOffset() <= chunk.startOffset()
                    || chunk.endOffset() - chunk.startOffset() != chunk.content().length()) {
                throw new IllegalArgumentException("Invalid chunk provenance or UTF-16 offsets");
            }
            vectors.add(PgVectorCodec.encode(embedded.embedding()));
        }
        transactions.executeWithoutResult(status -> {
            for (int i = 0; i < chunks.size(); i++) {
                saveRow(chunks.get(i).chunk(), vectors.get(i), configuration);
            }
        });
    }

    private void saveRow(Chunk chunk, String vector, EmbeddingConfiguration configuration) {
        Integer changed = jdbc.execute((ConnectionCallback<Integer>) connection -> {
            Array sections = connection.createArrayOf("text", chunk.sectionIds().toArray(String[]::new));
            try (var statement = connection.prepareStatement(UPSERT)) {
                statement.setString(1, chunk.id());
                statement.setString(2, chunk.documentId());
                statement.setString(3, chunk.content());
                statement.setString(4, chunk.source());
                statement.setInt(5, chunk.startOffset());
                statement.setInt(6, chunk.endOffset());
                statement.setArray(7, sections);
                statement.setString(8, vector);
                statement.setString(9, configuration.model());
                statement.setString(10, configuration.chunkingConfiguration());
                statement.setString(11, configuration.prefix());
                return statement.executeUpdate();
            } finally {
                sections.free();
            }
        });
        if (changed == null || changed != 1) {
            throw new IllegalStateException("Existing chunk has incompatible model, prefix or chunking configuration: " + chunk.id());
        }
    }

    public Optional<StoredChunk> findById(String id) {
        return jdbc.query("SELECT " + STORED_FIELDS + " FROM billing_chunks WHERE id = ?",
                this::storedChunk, id).stream().findFirst();
    }

    public long count() {
        return jdbc.queryForObject("SELECT count(*) FROM billing_chunks", Long.class);
    }

    public long count(EmbeddingConfiguration configuration) {
        return jdbc.queryForObject("SELECT count(*) FROM billing_chunks WHERE embedding_model = ? "
                        + "AND chunking_configuration = ? AND embedding_prefix = ?", Long.class,
                configuration.model(), configuration.chunkingConfiguration(), configuration.prefix());
    }

    public List<StoredChunk> findByDocumentId(String documentId) {
        return jdbc.query("SELECT " + STORED_FIELDS + " FROM billing_chunks WHERE document_id = ? ORDER BY id",
                this::storedChunk, documentId);
    }

    public List<StoredChunk> findByChunkingConfiguration(String configuration) {
        return jdbc.query("SELECT " + STORED_FIELDS + " FROM billing_chunks WHERE chunking_configuration = ? ORDER BY id",
                this::storedChunk, configuration);
    }

    /** Distance, threshold, ordering and LIMIT are all evaluated by PostgreSQL. */
    public List<RetrievalResult> search(float[] query, EmbeddingConfiguration configuration, RetrievalOptions options) {
        String sql = "SELECT " + FIELDS + ", 1 - distance AS similarity FROM (SELECT " + FIELDS
                + ", embedding <=> CAST(? AS vector) AS distance FROM billing_chunks "
                + "WHERE embedding_model = ? AND chunking_configuration = ? AND embedding_prefix = ?"
                + (options.documentId() == null ? "" : " AND document_id = ?")
                + ") scored WHERE distance <= ? ORDER BY distance, id LIMIT ?";
        List<Object> parameters = new ArrayList<>(List.of(PgVectorCodec.encode(query), configuration.model(),
                configuration.chunkingConfiguration(), configuration.prefix()));
        if (options.documentId() != null) {
            parameters.add(options.documentId());
        }
        parameters.add(options.minimumSimilarity() == null ? 2.0 : 1 - options.minimumSimilarity());
        parameters.add(options.topK());
        return jdbc.query(sql, (row, number) -> new RetrievalResult(chunk(row), row.getDouble("similarity")),
                parameters.toArray());
    }

    private StoredChunk storedChunk(ResultSet row, int number) throws SQLException {
        return new StoredChunk(new EmbeddedChunk(chunk(row), PgVectorCodec.decode(row.getString("vector_text"))),
                new EmbeddingConfiguration(row.getString("embedding_model"),
                        row.getString("chunking_configuration"), row.getString("embedding_prefix")));
    }

    private Chunk chunk(ResultSet row) throws SQLException {
        Array sections = row.getArray("section_ids");
        try {
            return new Chunk(row.getString("id"), row.getString("document_id"), row.getString("content"),
                    row.getString("source"), row.getInt("start_offset"), row.getInt("end_offset"),
                    Arrays.asList((String[]) sections.getArray()));
        } finally {
            sections.free();
        }
    }
}
