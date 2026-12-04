package com.mika.jchatmind.billing;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class InvoiceToolTest {

    @Test
    void shouldDelegateInvoiceLookupToBillingClient() {

        // Arrange
        BillingClient billingClient =
                mock(BillingClient.class);

        InvoiceDto expectedInvoice = new InvoiceDto(
                "INV-1002",
                "CUST-002",
                "Beta Telecom",
                "CON-5002",
                "Fiber Business",
                new BigDecimal("249.00"),
                "Unpaid",
                "2026-05"
        );

        when(billingClient.getInvoice("INV-1002"))
                .thenReturn(expectedInvoice);

        InvoiceTool invoiceTool =
                new InvoiceTool(billingClient);

        // Act
        InvoiceDto actual =
                invoiceTool.getInvoice("INV-1002");

        // Assert
        assertEquals(expectedInvoice, actual);

        verify(billingClient).getInvoice("INV-1002");
    }
}
