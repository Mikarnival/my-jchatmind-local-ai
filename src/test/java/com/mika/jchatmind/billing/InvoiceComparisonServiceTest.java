package com.mika.jchatmind.billing;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class InvoiceComparisonServiceTest {

    @Test
    void shouldCalculateInvoiceAmountDifference() {

        // Arrange
        BillingClient billingClient =
                mock(BillingClient.class);

        InvoiceDto firstInvoice = createInvoice(
                "INV-1001", "Alice Mobile", "89.00"
        );

        InvoiceDto secondInvoice = createInvoice(
                "INV-1002", "Beta Telecom", "249.00"
        );

        when(billingClient.getInvoice("INV-1001"))
                .thenReturn(firstInvoice);

        when(billingClient.getInvoice("INV-1002"))
                .thenReturn(secondInvoice);

        InvoiceComparisonService service =
                new InvoiceComparisonService(billingClient);

        // Act
        InvoiceComparison result = service.compare(
                "INV-1001", "INV-1002"
        );

        // Assert
        assertEquals(firstInvoice, result.firstInvoice());
        assertEquals(secondInvoice, result.secondInvoice());

        assertEquals(
                0,
                new BigDecimal("160.00")
                        .compareTo(result.amountDifference())
        );

        verify(billingClient).getInvoice("INV-1001");
        verify(billingClient).getInvoice("INV-1002");
        verifyNoMoreInteractions(billingClient);
    }

    @Test
    void shouldReturnNegativeDifference() {

        // Arrange
        BillingClient billingClient =
                mock(BillingClient.class);

        when(billingClient.getInvoice("INV-1002"))
                .thenReturn(createInvoice(
                        "INV-1002", "Beta Telecom", "249.00"
                ));

        when(billingClient.getInvoice("INV-1001"))
                .thenReturn(createInvoice(
                        "INV-1001", "Alice Mobile", "89.00"
                ));

        InvoiceComparisonService service =
                new InvoiceComparisonService(billingClient);

        // Act
        InvoiceComparison result = service.compare(
                "INV-1002", "INV-1001"
        );

        // Assert
        assertEquals(
                0,
                new BigDecimal("-160.00")
                        .compareTo(result.amountDifference())
        );
    }

    @Test
    void shouldRejectBlankInvoiceId() {

        // Arrange
        BillingClient billingClient =
                mock(BillingClient.class);

        InvoiceComparisonService service =
                new InvoiceComparisonService(billingClient);

        // Act + Assert
        assertThrows(
                IllegalArgumentException.class,
                () -> service.compare(" ", "INV-1002")
        );

        verifyNoInteractions(billingClient);
    }

    private InvoiceDto createInvoice(
            String invoiceId,
            String customerName,
            String amount
    ) {
        return new InvoiceDto(
                invoiceId,
                "CUST-TEST",
                customerName,
                "CON-TEST",
                "Test Plan",
                new BigDecimal(amount),
                "Unpaid",
                "2026-05"
        );
    }
}
