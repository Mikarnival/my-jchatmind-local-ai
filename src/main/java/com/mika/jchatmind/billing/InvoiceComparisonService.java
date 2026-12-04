package com.mika.jchatmind.billing;

import org.springframework.stereotype.Service;

import java.math.BigDecimal;

@Service
public class InvoiceComparisonService {

    private final BillingClient billingClient;

    public InvoiceComparisonService(
            BillingClient billingClient
    ) {
        this.billingClient = billingClient;
    }

    public InvoiceComparison compare(
            String firstInvoiceId,
            String secondInvoiceId
    ) {

        // 1. Validate input
        if (firstInvoiceId == null ||
                firstInvoiceId.isBlank() ||
                secondInvoiceId == null ||
                secondInvoiceId.isBlank()) {

            throw new IllegalArgumentException(
                    "Both invoice IDs must be provided"
            );
        }

        // 2. Retrieve invoices
        InvoiceDto firstInvoice =
                billingClient.getInvoice(firstInvoiceId);

        InvoiceDto secondInvoice =
                billingClient.getInvoice(secondInvoiceId);

        // 3. Calculate amount difference
        BigDecimal difference =
                secondInvoice.amount()
                        .subtract(firstInvoice.amount());

        // 4. Build result
        return new InvoiceComparison(
                firstInvoice,
                secondInvoice,
                difference
        );
    }
}