package com.mika.jchatmind.rag;

import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@Profile("rag-pgvector")
public class RetrievalService {
    private final EmbeddingService embeddings;
    private final PgVectorRepository repository;
    private final EmbeddingConfiguration configuration;

    public RetrievalService(EmbeddingService embeddings, PgVectorRepository repository,
                            EmbeddingConfiguration configuration) {
        this.embeddings = embeddings;
        this.repository = repository;
        this.configuration = configuration;
    }

    public List<RetrievalResult> retrieve(String question, RetrievalOptions options) {
        return retrieve(question, configuration, options);
    }

    public List<RetrievalResult> retrieve(String question, EmbeddingConfiguration filter, RetrievalOptions options) {
        if (question == null || question.isBlank() || options == null || filter == null) {
            throw new IllegalArgumentException("Question, configuration and options are required");
        }
        if (!filter.model().equals(configuration.model())) {
            throw new IllegalArgumentException("Query model must match the configured embedding model");
        }
        float[] vector = embeddings.embed("search_query: " + question);
        return repository.search(vector, filter, options);
    }
}
