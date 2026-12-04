package com.mika.jchatmind.billing;

import java.math.BigDecimal;

public record InvoiceComparison(
        InvoiceDto firstInvoice,
        InvoiceDto secondInvoice,
        BigDecimal amountDifference
) {}