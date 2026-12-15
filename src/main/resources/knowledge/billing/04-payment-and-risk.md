# Payment status and displayed risk

Document ID: BILLING-PY
Version: 1.0
Classification: implemented backend behavior and frontend display behavior
Source revision: `893d633820e5a4a9199ebdde42eb049c80614c5e`
Sources: [data.py](https://github.com/Mikarnival/telecom-billing-playwright-tests/blob/893d633820e5a4a9199ebdde42eb049c80614c5e/app/backend/data.py) (`mark_invoice_as_paid`, initial invoices); [main.py](https://github.com/Mikarnival/telecom-billing-playwright-tests/blob/893d633820e5a4a9199ebdde42eb049c80614c5e/app/backend/main.py) (`pay_invoice`); [app.js](https://github.com/Mikarnival/telecom-billing-playwright-tests/blob/893d633820e5a4a9199ebdde42eb049c80614c5e/app/frontend/app.js) (`getInvoiceRisk`, `renderInvoices`).

## PY-01 — Marking an invoice as paid

The payment endpoint finds the invoice and assigns its status to `Paid`. It returns the updated invoice. If the invoice does not exist, the API returns HTTP 404. This update also works for an invoice currently marked `Overdue`; there is no separate overdue-payment path.

Calling the endpoint for an already Paid invoice leaves it Paid. The frontend disables the payment button for Paid rows, but the backend operation itself does not reject repeated calls. UI button availability and backend validation are different responsibilities.

For example, an Overdue invoice becomes Paid after a successful mark-as-paid request. Its amount is unchanged. The operation does not calculate a late fee, record a payment transaction, contact a bank, or verify settlement. It is a simulated status update rather than an implementation of money transfer.

The initial fixtures include Paid, Unpaid, and Overdue invoices. Newly generated invoices start Unpaid. There is no scheduled operation that compares dates and automatically changes an invoice to Overdue, and there is no due-date field from which to calculate that transition.

## PY-02 — Frontend risk badge mapping

The frontend derives a display label from the invoice status:

| Invoice status | Displayed risk label |
| --- | --- |
| Paid | Low Risk |
| Unpaid | Medium Risk |
| Overdue | High Risk |
| Any other value | Unknown Risk |

This is a deterministic UI mapping. The backend does not calculate a risk score, predict default, or evaluate a customer's creditworthiness. The invoice amount and customer type do not participate in this function.

For example, an invoice with status Overdue displays High Risk regardless of its amount. After that invoice is marked Paid and refreshed in the UI, the mapping produces Low Risk. The badge follows the invoice status; it is not an independent financial assessment.

The frontend checks exact status strings. An unexpected value uses Unknown Risk. This fallback does not establish a new supported invoice lifecycle state, and the mapping should not be used to infer a late-fee or debt-collection policy.
