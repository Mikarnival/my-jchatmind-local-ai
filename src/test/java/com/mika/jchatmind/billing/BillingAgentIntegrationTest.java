
package com.mika.jchatmind.billing;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringBootTest
@EnabledIfEnvironmentVariable(
        named = "RUN_BILLING_AGENT_TESTS",
        matches = "true"
)
class BillingAgentIntegrationTest {

    @Autowired
    private BillingAgent billingAgent;

    @MockitoSpyBean
    private InvoiceTool invoiceTool;

    @Test
    void shouldCallInvoiceToolForBillingQuestion() {

        // Arrange
        String question =
                "Look up invoice INV-1002 using the invoice tool. " +
                        "What is its amount and payment status?";

        // Act
        String answer = billingAgent.chat(question);

        // Assert: final response
        assertNotNull(answer);
        assertFalse(answer.isBlank());

        // Assert: tool invocation
        verify(invoiceTool, times(1))
                .getInvoice("INV-1002");

        System.out.println("Agent answer: " + answer);
    }

    @Test
    void shouldNotCallInvoiceToolForGeneralQuestion() {

        // Arrange
        String question = "What is an invoice?";

        // Act
        String answer = billingAgent.chat(question);

        // Assert: final response
        assertNotNull(answer);
        assertFalse(answer.isBlank());

        // Assert: no tool invocation
        verify(invoiceTool, never())
                .getInvoice(anyString());

        System.out.println("General answer: " + answer);
    }

    @Test
    void shouldUseComparisonToolForTwoInvoices() {

        // Arrange
        String question = """
            Compare invoice INV-1001 and invoice INV-1002.
            What is the difference between their amounts?
            """;

        // Act
        String answer = billingAgent.chat(question);

        // Assert: final answer
        assertNotNull(answer);
        assertFalse(answer.isBlank());

        // Assert: correct tool and arguments
        verify(invoiceTool, times(1))
                .compareInvoices("INV-1001", "INV-1002");

        // Assert: no direct getInvoice tool call
        verify(invoiceTool, never())
                .getInvoice(anyString());

        System.out.println("Comparison answer: " + answer);
    }

}
