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

        InvoiceComparisonService comparisonService =
                mock(InvoiceComparisonService.class);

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

        InvoiceTool invoiceTool = new InvoiceTool(
                billingClient,
                comparisonService
        );

        // Act
        InvoiceDto actual =
                invoiceTool.getInvoice("INV-1002");

        // Assert
        assertEquals(expectedInvoice, actual);

        verify(billingClient).getInvoice("INV-1002");
        verifyNoInteractions(comparisonService);
    }

    @Test
    void shouldDelegateComparisonToService() {

        // Arrange
        BillingClient billingClient =
                mock(BillingClient.class);

        InvoiceComparisonService comparisonService =
                mock(InvoiceComparisonService.class);

        InvoiceComparison expected =
                mock(InvoiceComparison.class);

        when(comparisonService.compare(
                "INV-1001", "INV-1002"
        )).thenReturn(expected);

        InvoiceTool invoiceTool = new InvoiceTool(
                billingClient,
                comparisonService
        );

        // Act
        InvoiceComparison actual =
                invoiceTool.compareInvoices(
                        "INV-1001", "INV-1002"
                );

        // Assert
        assertSame(expected, actual);

        verify(comparisonService, times(1))
                .compare("INV-1001", "INV-1002");

        verifyNoInteractions(billingClient);
    }
}