package com.mika.jchatmind.billing;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.util.regex.Pattern;

@Service
public class BillingAgent {

    private static final Pattern INVOICE_ID_PATTERN =
            Pattern.compile("\\bINV-\\d+\\b",
                    Pattern.CASE_INSENSITIVE);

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

        var request = chatClient.prompt()
                .system("""
                        You are a telecom billing assistant.

                        Available tools:
                        - getInvoice: retrieve one specific invoice.
                        - compareInvoices: compare two specific invoices.

                        For one invoice, use getInvoice.
                        To compare two invoices, use compareInvoices.

                        Never invent invoice IDs, amounts,
                        statuses or currencies.
                        If currency is missing, do not assume one.

                        Answer general questions without tools.
                        """)
                .user(userInput);

        // Only expose tools if the request contains an invoice ID
        if (containsInvoiceId(userInput)) {
            request.tools(invoiceTool);
        }

        return request.call().content();
    }

    static boolean containsInvoiceId(String input) {
        return input != null &&
                INVOICE_ID_PATTERN.matcher(input).find();
    }
}