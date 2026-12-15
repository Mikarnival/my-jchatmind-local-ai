# Scope and limitations of the billing simulation

Document ID: BILLING-SC
Version: 1.0
Classification: system limitations and knowledge boundaries
Source revision: `893d633820e5a4a9199ebdde42eb049c80614c5e`
Sources: [main.py](https://github.com/Mikarnival/telecom-billing-playwright-tests/blob/893d633820e5a4a9199ebdde42eb049c80614c5e/app/backend/main.py) (available routes and request models); [data.py](https://github.com/Mikarnival/telecom-billing-playwright-tests/blob/893d633820e5a4a9199ebdde42eb049c80614c5e/app/backend/data.py) (in-memory state and billing functions).

## SC-01 — Commercial policies that are not specified

This implementation simulates a small part of telecom billing. It does not provide a complete commercial policy manual. The absence of a rule means the system cannot establish that policy; it does not mean every real telecom provider omits it.

| Topic | What the inspected implementation establishes |
| --- | --- |
| Payment deadline or grace period | No number of days is specified |
| Late fees and dunning | No fee formula or reminder schedule is specified |
| Mid-month activation | No proration formula is specified |
| Tax and VAT | No rate or tax treatment is specified |
| Refunds and disputes | No workflow or entitlement is specified |
| Cancellation and suspension | No commercial conditions or charges are specified |

For a question such as “How many days do I have to pay?”, the grounded answer is that the simulation does not specify a deadline. An Overdue fixture is not evidence of a 14-day or 30-day payment term. Likewise, a fixed plan amount does not establish whether tax is included.

For a mixed question, answer the supported part and identify the gap. For example, the system can explain that a generated invoice starts Unpaid while also stating that a late-fee policy is unspecified. Do not fill missing policies with general telecom assumptions.

## SC-02 — In-memory operation and completion limits

Customers, contracts, invoices, and billing runs are held in process-local Python lists initialized from fixture data. Resetting the test data restores deep copies of those initial records, and restarting the process recreates initial state. These records are not a durable billing ledger.

Monthly runs are marked Completed after processing, even if every contract was skipped. The generated invoice list may therefore be empty. Skipping a Draft contract is expected behavior; skipping an unknown plan or missing customer does not produce a detailed failure report either.

Duplicate detection uses list searches. The source does not provide database transactions or unique constraints, so sequential duplicate prevention must not be presented as a guarantee for concurrent requests or distributed deployments. Customer and contract creation also do not reject duplicate IDs.

These limitations explain the simulation's behavior and help design experiments. They do not establish production reliability, accounting compliance, or commercial billing guarantees.

## SC-03 — Stable knowledge and current invoice facts

The knowledge documents describe rules at a pinned source revision. Current invoice facts belong to the Billing API. An invoice's amount, payment status, customer association, and billing period should be obtained from the existing lookup tool when answering about a specific invoice.

For example, a stored explanation that Overdue maps to High Risk can be combined with a fresh invoice lookup. A static document must not be used to assert that a particular invoice is still Overdue after it has been paid. Configured plan amounts explain generation; they do not replace retrieval of the actual invoice.

Invoice comparison is already performed by the Java comparison service as second amount minus first amount. Keep that calculation in the existing tool rather than asking retrieval to calculate or recover current amounts. The knowledge base is also not a source for unrelated topics such as recipes.
