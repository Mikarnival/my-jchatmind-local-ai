# Monthly billing

Document ID: BILLING-BR
Version: 1.0
Classification: implemented behavior with explicit limitations
Source revision: `893d633820e5a4a9199ebdde42eb049c80614c5e`
Sources: [main.py](https://github.com/Mikarnival/telecom-billing-playwright-tests/blob/893d633820e5a4a9199ebdde42eb049c80614c5e/app/backend/main.py) (`BillingRunRequest`, `is_valid_billing_period`, `add_billing_run`); [data.py](https://github.com/Mikarnival/telecom-billing-playwright-tests/blob/893d633820e5a4a9199ebdde42eb049c80614c5e/app/backend/data.py) (`create_billing_run`, `get_billing_run_by_period`).

## BR-01 — Billing period validation

A billing period identifies the month requested by the caller. The API expects a string in `YYYY-MM` format: four digits, a hyphen, and two digits. The month must be between 01 and 12. It does not derive the period from the current date.

| Input | Result | Reason |
| --- | --- | --- |
| `2026-06` | Accepted | Correct structure and valid month |
| `2026-13` | HTTP 400 | Month outside the accepted range |
| `2026-6` | HTTP 400 | Month must contain two digits |
| `2026/06` | HTTP 400 | Separator does not match |

The request model requires a strict string. Missing fields or non-string values fail request validation, normally with HTTP 422, before the explicit format check. The implementation does not restrict past or future billing periods and does not define a commercial calendar-year policy.

## BR-02 — Contract eligibility and skipped records

For a new billing period, the backend iterates through contracts and applies these checks:

1. The contract status must equal `Active`.
2. The plan must have an amount in `PLAN_AMOUNTS`.
3. No invoice may already exist for the same contract and billing period.
4. The referenced customer must exist.

Draft contracts and other non-Active contracts are skipped. Unknown plans, missing customers, and existing contract-period invoices are also skipped. The backend does not check the customer's status; customer existence and contract activation are distinct requirements.

For example, an Active contract for `Fiber Business` with an existing customer can generate an invoice for `2026-06` if that contract has no invoice for June. An otherwise identical Draft contract cannot. An Active contract with an unconfigured plan is skipped rather than assigned a default price.

Skipped records do not make the run fail. The implementation does not provide a per-contract rejection report. A run can finish with an empty list of generated invoice IDs, so completion alone is not evidence that every contract was billed.

## BR-03 — Generated invoice and run records

A generated invoice copies the customer ID and name, contract ID, and plan. Its amount comes from the configured plan mapping, and its billing period is the requested period. Every generated invoice starts with status `Unpaid`; payment is a separate operation.

| Field | Generation rule |
| --- | --- |
| Invoice ID | `INV-` + period without hyphen + `-` + contract ID |
| Amount | Configured amount for the contract's plan |
| Status | Unpaid |
| Billing period | Caller-supplied validated period |
| Billing run ID | `BR-` + billing period |

For contract `CON-5001` and period `2026-06`, the generated invoice ID is `INV-202606-CON-5001`, and the run ID is `BR-2026-06`. This generated ID shape differs from the short invoice IDs in the initial fixtures.

The run stores its ID, period, generated invoice IDs, and status `Completed`. It does not store a payment due date, currency, tax breakdown, or usage calculation. It can be Completed even when no invoices were created.

## BR-04 — Duplicate prevention and repeated runs

Duplicate handling operates at two levels. Before generating invoices, the backend looks for a run with ID `BR-<period>`. If it exists, the backend returns that existing run's information with a message explaining that no duplicate invoices were created. It does not iterate through contracts again.

For a new run, it separately checks whether an invoice already exists for each contract-period pair. Such invoices are skipped even if they were not created by a recorded billing run. For example, the seeded invoices for May 2026 can prevent invoice generation for those contracts when a May run is first recorded.

Consider a June run followed by activation of another contract. Repeating the June run returns the original run; it does not add an invoice for the newly activated contract. Billing a different, unprocessed period applies the normal eligibility checks again.

This behavior prevents sequential repeat generation within the in-memory simulation. It is not a database uniqueness constraint or a guarantee against concurrent requests. There is no catch-up billing operation for a completed period.
