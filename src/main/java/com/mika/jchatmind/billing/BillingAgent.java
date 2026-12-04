package com.mika.jchatmind.billing;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

@Service
public class BillingAgent {

    private final ChatClient chatClient;
    private final InvoiceTool invoiceTool;

    public BillingAgent(
            @Qualifier("llama3.1:8b") ChatClient chatClient,
            InvoiceTool invoiceTool
    ) {
        this.chatClient = chatClient;
        this.invoiceTool = invoiceTool;
    }

    public String chat(String userInput) {

        if (userInput == null || userInput.isBlank()) {
            throw new IllegalArgumentException(
                    "User input must not be blank"
            );
        }

        return chatClient.prompt()
                .system("""
                        You are a telecom billing assistant.
                        Use the getInvoice tool when you need
                        invoice data.
                        Do not invent invoice amounts or statuses.
                        If the user asks a general question,
                        answer without calling the tool.
                        """)
                .user(userInput)
                .tools(invoiceTool)
                .call()
                .content();
    }
}
