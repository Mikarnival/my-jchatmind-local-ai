package com.mika.jchatmind.billing;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.math.BigDecimal;

public record InvoiceDto(
        @JsonProperty("invoice_id")
        String invoiceId,

        @JsonProperty("customer_id")
        String customerId,

        @JsonProperty("customer_name")
        String customerName,

        @JsonProperty("contract_id")
        String contractId,

        String plan,

        BigDecimal amount,

        String status,

        @JsonProperty("billing_period")
        String billingPeriod
) {}
