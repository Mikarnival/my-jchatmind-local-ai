package com.mika.jchatmind.billing;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@EnabledIfEnvironmentVariable(
        named = "RUN_BILLING_INTEGRATION_TESTS",
        matches = "true"
)
class BillingClientIntegrationTest {

    @Autowired
    private BillingClient billingClient;

    @Test
    void shouldRetrieveInvoiceFromFastApi() {

        InvoiceDto invoice =
                billingClient.getInvoice("INV-1002");

        assertNotNull(invoice);

        assertEquals("INV-1002", invoice.invoiceId());
        assertEquals("Beta Telecom", invoice.customerName());
        assertEquals("Fiber Business", invoice.plan());

        assertEquals(
                0,
                new BigDecimal("249.00")
                        .compareTo(invoice.amount())
        );

        assertEquals("Unpaid", invoice.status());
        assertEquals("2026-05", invoice.billingPeriod());
    }
}
