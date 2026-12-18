package com.mika.jchatmind.rag;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/** Includes whole entries as a ranked prefix; never truncates original chunk content. */
@Component
@Profile("rag-pgvector")
public class ContextBuilder {
    private final int maxCharacters;

    public ContextBuilder(@Value("${rag.generation.max-context-characters:12000}") int maxCharacters) {
        if (maxCharacters <= 0) {
            throw new IllegalArgumentException("Context character limit must be positive");
        }
        this.maxCharacters = maxCharacters;
    }

    public record Source(String id, String chunkId, String documentId, List<String> sectionIds, String source) {
        public Source {
            sectionIds = List.copyOf(sectionIds);
        }
    }

    public record Context(String text, List<Source> sources, List<String> omittedChunkIds, int characterLimit) {
        public Context {
            sources = List.copyOf(sources);
            omittedChunkIds = List.copyOf(omittedChunkIds);
        }
    }

    public Context build(List<RetrievalResult> results) {
        if (results == null) {
            throw new IllegalArgumentException("Retrieval results are required");
        }
        StringBuilder text = new StringBuilder();
        List<Source> sources = new ArrayList<>();
        List<String> omitted = new ArrayList<>();
        boolean full = false;
        for (int i = 0; i < results.size(); i++) {
            Chunk chunk = results.get(i).chunk();
            String id = "S" + (i + 1);
            String entry = "=== BEGIN SOURCE " + id + " ===\n"
                    + "Chunk ID: " + chunk.id() + "\nDocument ID: " + chunk.documentId()
                    + "\nSection IDs: " + chunk.sectionIds() + "\nSource: " + chunk.source()
                    + "\nContent:\n" + chunk.content() + "\n=== END SOURCE " + id + " ===\n\n";
            if (full || entry.length() > maxCharacters - text.length()) {
                full = true; // Keep a ranked prefix; do not skip a large entry to favor lower ranks.
                omitted.add(chunk.id());
            } else {
                text.append(entry);
                sources.add(new Source(id, chunk.id(), chunk.documentId(), chunk.sectionIds(), chunk.source()));
            }
        }
        return new Context(text.toString(), sources, omitted, maxCharacters);
    }
}
