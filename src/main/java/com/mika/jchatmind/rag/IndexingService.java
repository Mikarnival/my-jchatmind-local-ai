package com.mika.jchatmind.rag;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

@Service
@Profile("rag-pgvector")
public class IndexingService {
    private final DocumentLoader loader;
    private final ChunkingStrategy chunker;
    private final EmbeddingService embeddings;
    private final PgVectorRepository repository;
    private final EmbeddingConfiguration configuration;

    public IndexingService(DocumentLoader loader, ChunkingStrategy chunker, EmbeddingService embeddings,
                           PgVectorRepository repository, EmbeddingConfiguration configuration) {
        this.loader = loader;
        this.chunker = chunker;
        this.embeddings = embeddings;
        this.repository = repository;
        this.configuration = configuration;
    }

    public record IndexingResult(int documents, int chunks, int dimensions, long matchingRows) {}

    public IndexingResult index(Path directory) throws IOException {
        List<Document> documents = loader.loadDirectory(directory);
        List<Chunk> chunks = documents.stream().flatMap(document -> chunker.chunk(document).stream()).toList();
        if (chunks.isEmpty()) {
            return new IndexingResult(documents.size(), 0, 0, repository.count(configuration));
        }
        List<float[]> vectors = embeddings.embed(chunks.stream()
                .map(chunk -> configuration.prefix() + chunk.content()).toList());
        if (vectors.size() != chunks.size()) {
            throw new IllegalStateException("Embedding response count does not match chunk count");
        }
        List<EmbeddedChunk> embedded = new ArrayList<>();
        for (int i = 0; i < chunks.size(); i++) {
            PgVectorCodec.encode(vectors.get(i));
            embedded.add(new EmbeddedChunk(chunks.get(i), vectors.get(i)));
        }
        repository.saveAll(embedded, configuration);
        return new IndexingResult(documents.size(), chunks.size(), vectors.get(0).length, repository.count(configuration));
    }
}
