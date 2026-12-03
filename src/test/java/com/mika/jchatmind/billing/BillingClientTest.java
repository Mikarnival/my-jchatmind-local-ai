package com.mika.jchatmind.billing;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class BillingClientTest {

    @Test
    void shouldGetInvoice() {

        RestClient.Builder builder = RestClient.builder();

        MockRestServiceServer server =
                MockRestServiceServer.bindTo(builder).build();

        BillingClient client = new BillingClient(
                builder,
                "http://localhost:8000"
        );

        String json = """
                {
                  "invoice_id": "INV-1002",
                  "customer_id": "CUST-002",
                  "customer_name": "Beta Telecom",
                  "contract_id": "CON-5002",
                  "plan": "Fiber Business",
                  "amount": 249.0,
                  "status": "Unpaid",
                  "billing_period": "2026-05"
                }
                """;

        server.expect(requestTo(
                        "http://localhost:8000/api/invoices/INV-1002"
                )).andExpect(method(org.springframework.http.HttpMethod.GET))
                .andRespond(withSuccess(json, MediaType.APPLICATION_JSON));

        InvoiceDto invoice = client.getInvoice("INV-1002");

        assertEquals("INV-1002", invoice.invoiceId());
        assertEquals("CUST-002", invoice.customerId());
        assertEquals("Beta Telecom", invoice.customerName());
        assertEquals("CON-5002", invoice.contractId());
        assertEquals("Fiber Business", invoice.plan());
        assertEquals(0,
                new BigDecimal("249.00").compareTo(invoice.amount()));
        assertEquals("Unpaid", invoice.status());
        assertEquals("2026-05", invoice.billingPeriod());

        server.verify();
    }

    @Test
    void shouldThrowExceptionForUnknownInvoice() {

        RestClient.Builder builder = RestClient.builder();

        MockRestServiceServer server =
                MockRestServiceServer.bindTo(builder).build();

        BillingClient client = new BillingClient(
                builder,
                "http://localhost:8000"
        );

        server.expect(requestTo(
                "http://localhost:8000/api/invoices/INV-9999"
        )).andRespond(
                withStatus(org.springframework.http.HttpStatus.NOT_FOUND)
        );

        assertThrows(
                HttpClientErrorException.NotFound.class,
                () -> client.getInvoice("INV-9999")
        );

        server.verify();
    }
}
