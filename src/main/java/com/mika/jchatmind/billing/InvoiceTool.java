package com.mika.jchatmind.billing;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

@Component
public class InvoiceTool {

    private final BillingClient billingClient;
    private final InvoiceComparisonService comparisonService;

    public InvoiceTool(
            BillingClient billingClient,
            InvoiceComparisonService comparisonService
    ) {
        this.billingClient = billingClient;
        this.comparisonService = comparisonService;
    }

    @Tool(
            name = "getInvoice",
            description = """
        Retrieve data for one specific telecom invoice.

        Use this tool only when the user asks about a
        specific invoice and provides an exact invoice ID.

        Do not use this tool for general questions,
        definitions or explanations about invoices.

        Never invent an invoice ID.
        """
    )
    public InvoiceDto getInvoice(
            @ToolParam(
                    description = "The exact invoice ID, such as INV-1002"
            )
            String invoiceId
    ) {
        return billingClient.getInvoice(invoiceId);
    }

    @Tool(
            name = "compareInvoices",
            description = """
        Compare two specific telecom invoices.

        Use this tool only when the user provides
        two invoice IDs and asks to compare them.

        Do not invent missing invoice IDs.
        Do not use this tool for general questions.
        """
    )
    public InvoiceComparison compareInvoices(
            @ToolParam(
                    description = "The first invoice ID, such as INV-1001"
            )
            String firstInvoiceId,

            @ToolParam(
                    description = "The second invoice ID, such as INV-1002"
            )
            String secondInvoiceId
    ) {
        return comparisonService.compare(
                firstInvoiceId,
                secondInvoiceId
        );
    }
}
