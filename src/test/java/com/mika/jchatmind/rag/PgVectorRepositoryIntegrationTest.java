package com.mika.jchatmind.rag;

import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

import static com.mika.jchatmind.rag.PgVectorUnitTest.*;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "RUN_PGVECTOR_TESTS", matches = "true")
class PgVectorRepositoryIntegrationTest {
    private static String schema;
    private static JdbcTemplate admin;
    private static JdbcTemplate jdbc;
    private static PgVectorRepository repository;

    static DriverManagerDataSource dataSource(String url) {
        return new DriverManagerDataSource(url, System.getenv("RAG_DB_USERNAME"), System.getenv("RAG_DB_PASSWORD"));
    }

    @BeforeAll
    static void createIsolatedSchema() {
        String url = System.getenv().getOrDefault("RAG_DB_URL", "jdbc:postgresql://localhost:5433/jchatmind_rag");
        admin = new JdbcTemplate(dataSource(url));
        schema = "rag_test_" + UUID.randomUUID().toString().replace("-", "");
        admin.execute("CREATE SCHEMA " + schema); // Identifier is generated locally, never user input.
        var source = dataSource(url + (url.contains("?") ? "&" : "?") + "currentSchema=" + schema + ",public");
        new ResourceDatabasePopulator(new ClassPathResource("db/rag-schema.sql")).execute(source);
        jdbc = new JdbcTemplate(source);
        repository = new PgVectorRepository(jdbc, new TransactionTemplate(new DataSourceTransactionManager(source)));
    }

    @BeforeEach
    void clearOnlyIsolatedTable() {
        jdbc.execute("TRUNCATE TABLE " + schema + ".billing_chunks");
    }

    @AfterAll
    static void removeOnlyCreatedSchema() {
        if (schema != null && schema.matches("rag_test_[a-f0-9]{32}")) {
            admin.execute("DROP SCHEMA " + schema + " CASCADE");
        }
    }

    @Test
    void mapsFieldsUpsertsAndPersistsAcrossConnections() {
        var original = embedded("a", 1, 0);
        repository.save(original, CONFIG);
        var timestamp = jdbc.queryForObject("SELECT created_at FROM billing_chunks WHERE id = 'a'", java.time.OffsetDateTime.class);
        repository.save(original, CONFIG);
        assertEquals(1, repository.count());
        assertEquals(timestamp, jdbc.queryForObject("SELECT created_at FROM billing_chunks WHERE id = 'a'", java.time.OffsetDateTime.class));
        var reread = new PgVectorRepository(new JdbcTemplate(jdbc.getDataSource()),
                new TransactionTemplate(new DataSourceTransactionManager(jdbc.getDataSource()))).findById("a").orElseThrow();
        assertEquals(original.chunk(), reread.embeddedChunk().chunk());
        assertArrayEquals(original.embedding(), reread.embeddedChunk().embedding());
        assertEquals(CONFIG, reread.configuration());
        assertEquals(1, repository.findByDocumentId("TEST-DOC").size());
        assertEquals(1, repository.findByChunkingConfiguration("section").size());
        assertTrue(repository.findById("missing").isEmpty());
    }

    @Test
    void refusesIncompatibleOverwriteAndRollsBackWholeBatch() {
        repository.save(embedded("a", 1, 0), CONFIG);
        for (var incompatible : List.of(new EmbeddingConfiguration("other", "section", CONFIG.prefix()),
                new EmbeddingConfiguration(CONFIG.model(), "other", CONFIG.prefix()),
                new EmbeddingConfiguration(CONFIG.model(), "section", "different: "))) {
            assertThrows(IllegalStateException.class, () -> repository.saveAll(
                    List.of(embedded("new", 0, 1), embedded("a", 0, 1)), incompatible));
            assertEquals(1, repository.count());
            assertArrayEquals(vector(1, 0), repository.findById("a").orElseThrow().embeddedChunk().embedding());
        }
    }

    @Test
    void ranksWithTiesTopKAndThresholdInPostgres() {
        repository.saveAll(List.of(embedded("a", 1, 0), embedded("b", 0.8f, 0.6f),
                embedded("c", 0, 1), embedded("d", -1, 0), embedded("aa", 1, 0)), CONFIG);
        var result = repository.search(vector(1, 0), CONFIG, new RetrievalOptions(3, null, null));
        assertEquals(List.of("a", "aa", "b"), result.stream().map(row -> row.chunk().id()).toList());
        assertEquals(1, result.get(0).similarity(), 1e-6);
        assertEquals(0.8, result.get(2).similarity(), 1e-6);
        assertEquals(2, repository.search(vector(1, 0), CONFIG, new RetrievalOptions(10, 0.9, null)).size());
        assertEquals(1, repository.search(vector(1, 0), CONFIG, new RetrievalOptions(1, null, null)).size());
    }

    @Test
    void filtersMetadataAndReturnsEmptyResults() {
        repository.save(embedded("a", 1, 0), CONFIG);
        assertEquals(1, repository.search(vector(1, 0), CONFIG, new RetrievalOptions(3, null, "TEST-DOC")).size());
        assertTrue(repository.search(vector(1, 0), CONFIG, new RetrievalOptions(3, null, "missing")).isEmpty());
        for (var filter : List.of(new EmbeddingConfiguration("other", "section", CONFIG.prefix()),
                new EmbeddingConfiguration(CONFIG.model(), "other", CONFIG.prefix()),
                new EmbeddingConfiguration(CONFIG.model(), "section", "different: "))) {
            assertTrue(repository.search(vector(1, 0), filter, new RetrievalOptions(3, null, null)).isEmpty());
            assertEquals(0, repository.count(filter));
        }
        assertTrue(repository.search(vector(-1, 0), CONFIG, new RetrievalOptions(3, 0.99, null)).isEmpty());
    }

    @Test
    void rejectsWrongDimensionsWithoutWriting() {
        var shortVector = new EmbeddedChunk(embedded("bad", 1, 0).chunk(), new float[]{1, 0});
        assertThrows(IllegalArgumentException.class, () -> repository.save(shortVector, CONFIG));
        assertThrows(IllegalArgumentException.class, () -> repository.search(new float[]{1}, CONFIG, new RetrievalOptions(1, null, null)));
        assertEquals(0, repository.count());
    }
}
