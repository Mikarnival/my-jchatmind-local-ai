package com.mika.jchatmind.evaluation;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

public class ResponseAccuracyEvaluator {

    private static final Pattern CURRENCY_PATTERN =
            Pattern.compile(
                    "[$€£¥]|\\b(USD|EUR|GBP|CNY)\\b",
                    Pattern.CASE_INSENSITIVE
            );

    public EvaluationResult evaluate(
            AgentQualityCase testCase,
            String response
    ) {

        // 1. Validate response
        if (response == null || response.isBlank()) {
            return new EvaluationResult(
                    testCase.id(),
                    false,
                    0.0,
                    "response_accuracy",
                    "Response is empty"
            );
        }

        // 2. Check expected facts
        List<String> facts = testCase.expectedFacts();

        boolean factsMatched = facts != null
                && facts.stream().allMatch(fact ->
                fact != null
                        && !fact.isBlank()
                        && response.toLowerCase(Locale.ROOT)
                        .contains(
                                fact.toLowerCase(Locale.ROOT)
                        )
        );

        // 3. Check unsupported currency
        boolean currencyFound =
                CURRENCY_PATTERN.matcher(response).find();

        boolean currencyPassed =
                !testCase.forbidCurrency() || !currencyFound;

        // 4. Calculate result
        boolean passed = factsMatched && currencyPassed;

        String reason =
                "Facts matched: " + factsMatched
                        + "; Currency check passed: " + currencyPassed;

        return new EvaluationResult(
                testCase.id(),
                passed,
                passed ? 1.0 : 0.0,
                "response_accuracy",
                reason
        );
    }
}