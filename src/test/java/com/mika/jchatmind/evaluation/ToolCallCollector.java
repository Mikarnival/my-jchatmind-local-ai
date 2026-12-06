package com.mika.jchatmind.evaluation;

import com.mika.jchatmind.billing.InvoiceTool;

import java.util.Arrays;
import java.util.List;

import static org.mockito.Mockito.mockingDetails;

final class ToolCallCollector {

    private ToolCallCollector() {}

    static List<ToolCall> collect(InvoiceTool invoiceTool) {
        return mockingDetails(invoiceTool)
                        .getInvocations()
                        .stream()
                        .filter(invocation -> {
                            String name = invocation
                                    .getMethod()
                                    .getName();

                            return name.equals("getInvoice")
                                    || name.equals("compareInvoices");
                        })
                        .map(invocation -> new ToolCall(
                                invocation.getMethod().getName(),
                                Arrays.stream(
                                                invocation.getArguments()
                                        )
                                        .map(String::valueOf)
                                        .toList()
                        ))
                        .toList();
    }
}
