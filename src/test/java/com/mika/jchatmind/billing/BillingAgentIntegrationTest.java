package com.mika.jchatmind.billing;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@EnabledIfEnvironmentVariable(
        named = "RUN_BILLING_AGENT_TESTS",
        matches = "true"
)
class BillingAgentIntegrationTest {

    @Autowired
    private BillingAgent billingAgent;

    @Test
    void shouldAnswerUsingInvoiceData() {

        String answer = billingAgent.chat(
                "Look up invoice INV-1002. " +
                        "What is its amount and payment status?"
        );

        System.out.println("Agent answer: " + answer);

        assertNotNull(answer);
        assertFalse(answer.isBlank());
    }

    @Test
    void shouldAnswerGeneralQuestion() {

        String answer = billingAgent.chat(
                "What is an invoice?"
        );

        System.out.println("General answer: " + answer);

        assertNotNull(answer);
        assertFalse(answer.isBlank());
    }
}
