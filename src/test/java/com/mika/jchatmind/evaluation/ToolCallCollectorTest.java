package com.mika.jchatmind.evaluation;

import com.mika.jchatmind.billing.InvoiceTool;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class ToolCallCollectorTest {

    @Test
    void shouldCollectNoCallsWhenToolWasNotInvoked() {
        InvoiceTool invoiceTool = mock(InvoiceTool.class);

        assertEquals(List.of(), ToolCallCollector.collect(invoiceTool));
    }

    @Test
    void shouldCollectSingleInvoiceLookup() {
        InvoiceTool invoiceTool = mock(InvoiceTool.class);
        invoiceTool.getInvoice("INV-1002");

        assertEquals(
                List.of(new ToolCall("getInvoice", List.of("INV-1002"))),
                ToolCallCollector.collect(invoiceTool)
        );
    }

    @Test
    void shouldCollectComparisonWithArgumentOrder() {
        InvoiceTool invoiceTool = mock(InvoiceTool.class);
        invoiceTool.compareInvoices("INV-1002", "INV-1001");

        assertEquals(
                List.of(new ToolCall(
                        "compareInvoices", List.of("INV-1002", "INV-1001")
                )),
                ToolCallCollector.collect(invoiceTool)
        );
    }

    @Test
    void shouldPreserveMultipleCallsInInvocationOrder() {
        InvoiceTool invoiceTool = mock(InvoiceTool.class);
        invoiceTool.getInvoice("INV-1002");
        invoiceTool.compareInvoices("INV-1001", "INV-1002");
        invoiceTool.getInvoice("INV-1001");

        assertEquals(
                List.of(
                        new ToolCall("getInvoice", List.of("INV-1002")),
                        new ToolCall("compareInvoices", List.of("INV-1001", "INV-1002")),
                        new ToolCall("getInvoice", List.of("INV-1001"))
                ),
                ToolCallCollector.collect(invoiceTool)
        );
    }

    @Test
    void shouldPreserveRepeatedCalls() {
        InvoiceTool invoiceTool = mock(InvoiceTool.class);
        invoiceTool.getInvoice("INV-1002");
        invoiceTool.getInvoice("INV-1002");
        ToolCall call = new ToolCall("getInvoice", List.of("INV-1002"));

        assertEquals(List.of(call, call), ToolCallCollector.collect(invoiceTool));
    }

    @Test
    void shouldNotClearInvocationRecords() {
        InvoiceTool invoiceTool = mock(InvoiceTool.class);
        invoiceTool.getInvoice("INV-1002");
        List<ToolCall> expected = List.of(
                new ToolCall("getInvoice", List.of("INV-1002"))
        );

        assertEquals(expected, ToolCallCollector.collect(invoiceTool));
        assertEquals(expected, ToolCallCollector.collect(invoiceTool));
        verify(invoiceTool, times(1)).getInvoice("INV-1002");
    }
}
