package com.mika.jchatmind.billing;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BillingAgentToolAvailabilityTest {

    @Test
    void shouldNotEnableToolsForGeneralQuestion() {
        assertFalse(
                BillingAgent.containsInvoiceId(
                        "What is an invoice?"
                )
        );
    }

    @Test
    void shouldEnableToolsForSpecificInvoice() {
        assertTrue(
                BillingAgent.containsInvoiceId(
                        "What is the amount of INV-1002?"
                )
        );
    }

    @Test
    void shouldEnableToolsForComparison() {
        assertTrue(
                BillingAgent.containsInvoiceId(
                        "Compare INV-1001 and INV-1002."
                )
        );
    }

    @Test
    void shouldNotEnableToolsWithoutInvoiceId() {
        assertFalse(
                BillingAgent.containsInvoiceId(
                        "Compare my May and June bills."
                )
        );
    }
}