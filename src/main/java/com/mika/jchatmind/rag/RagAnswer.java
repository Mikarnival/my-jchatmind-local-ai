package com.mika.jchatmind.rag;

import java.util.List;

/** Cited IDs are model-reported references, not verified support for its claims. */
public record RagAnswer(String question, String answer, List<RetrievalResult> retrievalResults,
                        ContextBuilder.Context context, RagPromptBuilder.RagPrompt prompt,
                        List<String> citedSourceIds, List<String> invalidCitationIds,
                        double retrievalMillis, double generationMillis, boolean generationSkipped) {
    public RagAnswer {
        retrievalResults = List.copyOf(retrievalResults);
        citedSourceIds = List.copyOf(citedSourceIds);
        invalidCitationIds = List.copyOf(invalidCitationIds);
    }
}
