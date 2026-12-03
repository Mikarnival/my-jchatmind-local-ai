package com.mika.jchatmind.billing;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

@Component
public class BillingClient {

    private final RestClient restClient;

    public BillingClient(
            RestClient.Builder builder,
            @Value("${billing.api.base-url}") String baseUrl
    ) {
        this.restClient = builder
                .baseUrl(baseUrl)
                .build();
    }

    public InvoiceDto getInvoice(String invoiceId) {

        if (invoiceId == null || invoiceId.isBlank()) {
            throw new IllegalArgumentException(
                    "Invoice ID must not be blank"
            );
        }

        InvoiceDto invoice = restClient.get()
                .uri("/api/invoices/{invoiceId}", invoiceId)
                .retrieve()
                .body(InvoiceDto.class);

        if (invoice == null) {
            throw new IllegalStateException(
                    "Billing API returned an empty response"
            );
        }

        return invoice;
    }
}
