package com.mika.jchatmind.rag;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;

import java.nio.file.Path;

@Configuration
@Profile("rag-pgvector")
public class RagPgVectorConfiguration {
    @Bean
    DocumentLoader documentLoader() {
        return new DocumentLoader();
    }

    @Bean
    ChunkingStrategy ragChunkingStrategy() {
        return new SectionBasedChunker();
    }

    @Bean
    EmbeddingConfiguration ragEmbeddingConfiguration(
            @Value("${spring.ai.ollama.embedding.options.model}") String model,
            @Value("${rag.pgvector.chunking-configuration}") String chunking,
            @Value("${rag.pgvector.document-prefix}") String prefix) {
        if (!"section".equals(chunking)) {
            throw new IllegalArgumentException("This indexing profile uses the section chunker");
        }
        return new EmbeddingConfiguration(model, chunking, prefix);
    }

    /** Explicit CLI only. Ordinary application startup never ingests documents. */
    @Bean
    @ConditionalOnProperty(name = "rag.command")
    ApplicationRunner ragCommand(IndexingService indexing, RetrievalService retrieval, RagService rag,
                                 Environment environment, ConfigurableApplicationContext context) {
        return args -> {
            try {
                switch (environment.getRequiredProperty("rag.command")) {
                    case "index" -> System.out.println(indexing.index(Path.of(environment.getProperty(
                            "rag.knowledge-path", "src/main/resources/knowledge/billing"))));
                    case "query" -> {
                        var options = new RetrievalOptions(environment.getProperty("rag.top-k", Integer.class, 3),
                                environment.getProperty("rag.threshold", Double.class),
                                environment.getProperty("rag.document-id"));
                        var results = retrieval.retrieve(environment.getRequiredProperty("rag.query"), options);
                        for (int i = 0; i < results.size(); i++) {
                            var result = results.get(i);
                            String preview = result.chunk().content().replaceAll("\\s+", " ");
                            System.out.printf(java.util.Locale.ROOT, "%d | %s | %s | %.6f | %s%n", i + 1,
                                    result.chunk().id(), result.chunk().sectionIds(), result.similarity(),
                                    preview.substring(0, Math.min(160, preview.length())));
                        }
                        System.out.println("Retrieved: " + results.size());
                    }
                    case "answer" -> {
                        var options = new RetrievalOptions(environment.getProperty("rag.top-k", Integer.class, 3),
                                environment.getProperty("rag.threshold", Double.class),
                                environment.getProperty("rag.document-id"));
                        var answer = rag.answer(environment.getRequiredProperty("rag.query"), options);
                        System.out.println("Question: " + answer.question());
                        System.out.println("Retrieval options: " + options);
                        for (var result : answer.retrievalResults()) {
                            System.out.printf(java.util.Locale.ROOT, "Retrieved: %s | %s | %.6f%n",
                                    result.chunk().id(), result.chunk().sectionIds(), result.similarity());
                        }
                        System.out.println("Supplied sources: " + answer.context().sources());
                        System.out.println("Context characters: " + answer.context().text().length()
                                + "/" + answer.context().characterLimit());
                        System.out.println("Omitted chunks: " + answer.context().omittedChunkIds());
                        System.out.println("Context:\n" + answer.context().text());
                        System.out.println("Answer:\n" + answer.answer());
                        System.out.println("Model-cited sources: " + answer.citedSourceIds());
                        System.out.println("Invalid citation IDs: " + answer.invalidCitationIds());
                        System.out.println("Generation skipped: " + answer.generationSkipped());
                        System.out.printf(java.util.Locale.ROOT, "Retrieval: %.2f ms; generation: %.2f ms%n",
                                answer.retrievalMillis(), answer.generationMillis());
                        if (environment.getProperty("rag.debug-prompt", Boolean.class, false)) {
                            System.out.println("SYSTEM PROMPT:\n" + answer.prompt().system());
                            System.out.println("USER PROMPT:\n" + answer.prompt().user());
                        }
                    }
                    default -> throw new IllegalArgumentException("rag.command must be index, query or answer");
                }
            } finally {
                context.close();
            }
        };
    }
}
