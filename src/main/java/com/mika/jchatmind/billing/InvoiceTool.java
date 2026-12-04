package com.mika.jchatmind.billing;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

@Component
public class InvoiceTool {

    private final BillingClient billingClient;

    public InvoiceTool(BillingClient billingClient) {
        this.billingClient = billingClient;
    }

    @Tool(
            name = "getInvoice",
            description = "Retrieve a telecom invoice by its invoice ID. " +
                    "Use this tool when the user asks for an invoice's " +
                    "amount, status, customer, plan or billing period."
    )
    public InvoiceDto getInvoice(
            @ToolParam(
                    description = "The exact invoice ID, for example INV-1002"
            )
            String invoiceId
    ) {
        return billingClient.getInvoice(invoiceId);
    }
}
