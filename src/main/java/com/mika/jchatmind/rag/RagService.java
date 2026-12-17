package com.mika.jchatmind.rag;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.regex.Pattern;

@Service
@Profile("rag-pgvector")
public class RagService {
    public static final String INSUFFICIENT_CONTEXT =
            "The available billing documentation is insufficient to answer this question.";
    // The prompt reserves square brackets for citations. Report unknown labels, even non-S labels.
    private static final Pattern CITATION = Pattern.compile("\\[([^\\[\\]\\r\\n]+)\\]");
    private final RetrievalService retrieval;
    private final ContextBuilder contexts;
    private final RagPromptBuilder prompts;
    private final ChatClient chat;

    public RagService(RetrievalService retrieval, ContextBuilder contexts, RagPromptBuilder prompts,
                      @Qualifier("llama3.1:8b") ChatClient chat) {
        this.retrieval = retrieval;
        this.contexts = contexts;
        this.prompts = prompts;
        this.chat = chat;
    }

    public RagAnswer answer(String question, RetrievalOptions options) {
        if (question == null || question.isBlank() || options == null) {
            throw new IllegalArgumentException("Question and retrieval options are required");
        }
        long start = System.nanoTime();
        var results = retrieval.retrieve(question, options);
        double retrievalMillis = elapsed(start);
        var context = contexts.build(results);
        var prompt = prompts.build(question, context);
        if (context.sources().isEmpty()) {
            return new RagAnswer(question, INSUFFICIENT_CONTEXT, results, context, prompt,
                    java.util.List.of(), java.util.List.of(), retrievalMillis, 0, true);
        }

        start = System.nanoTime();
        // Literal messages avoid interpreting braces in retrieved text as template variables.
        String answer = chat.prompt(new Prompt(java.util.List.of(
                new SystemMessage(prompt.system()), new UserMessage(prompt.user())))).call().content();
        double generationMillis = elapsed(start);
        if (answer == null || answer.isBlank()) {
            throw new IllegalStateException("Chat model returned an empty RAG answer");
        }
        var available = context.sources().stream().map(ContextBuilder.Source::id).toList();
        var cited = new LinkedHashSet<String>();
        var invalid = new LinkedHashSet<String>();
        var matcher = CITATION.matcher(answer);
        while (matcher.find()) {
            String id = matcher.group(1);
            if (available.contains(id)) {
                cited.add(id);
            } else {
                invalid.add(id);
            }
        }
        return new RagAnswer(question, answer, results, context, prompt,
                new ArrayList<>(cited), new ArrayList<>(invalid), retrievalMillis, generationMillis, false);
    }

    private static double elapsed(long start) {
        return (System.nanoTime() - start) / 1_000_000.0;
    }
}
