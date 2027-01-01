package com.mika.jchatmind.web.dto;

import com.mika.jchatmind.rag.RagAnswer;

import java.util.ArrayList;
import java.util.List;

/** Deliberately excludes prompt text, raw context, chunk content and local filesystem paths. */
public record RagQueryResponse(String requestId, String answer, String model,
                               List<RetrievedChunk> retrievedChunks, List<SuppliedSource> sources,
                               List<String> citedSourceIds, List<String> invalidCitationIds,
                               List<String> omittedChunkIds, int contextCharacters, int contextCharacterLimit,
                               boolean generationSkipped, double retrievalMillis, double generationMillis) {
    public RagQueryResponse {
        retrievedChunks = List.copyOf(retrievedChunks);
        sources = List.copyOf(sources);
        citedSourceIds = List.copyOf(citedSourceIds);
        invalidCitationIds = List.copyOf(invalidCitationIds);
        omittedChunkIds = List.copyOf(omittedChunkIds);
    }

    public record RetrievedChunk(int rank, String chunkId, String documentId, List<String> sectionIds, double similarity) {
        public RetrievedChunk { sectionIds = List.copyOf(sectionIds); }
    }
    public record SuppliedSource(String id, String chunkId, String documentId, List<String> sectionIds) {
        public SuppliedSource { sectionIds = List.copyOf(sectionIds); }
    }

    public static RagQueryResponse from(String requestId, String model, RagAnswer answer) {
        List<RetrievedChunk> retrieved = new ArrayList<>();
        for (int i = 0; i < answer.retrievalResults().size(); i++) {
            var hit = answer.retrievalResults().get(i);
            retrieved.add(new RetrievedChunk(i + 1, hit.chunk().id(), hit.chunk().documentId(),
                    hit.chunk().sectionIds(), hit.similarity()));
        }
        var supplied = answer.context().sources().stream().map(source ->
                new SuppliedSource(source.id(), source.chunkId(), source.documentId(), source.sectionIds())).toList();
        return new RagQueryResponse(requestId, answer.answer(), model, retrieved, supplied,
                answer.citedSourceIds(), answer.invalidCitationIds(), answer.context().omittedChunkIds(),
                answer.context().text().length(), answer.context().characterLimit(), answer.generationSkipped(),
                answer.retrievalMillis(), answer.generationMillis());
    }
}
