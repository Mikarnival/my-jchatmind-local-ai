# Configured plan amounts

Document ID: BILLING-PL
Version: 1.0
Classification: implemented configuration and system limitations
Source revision: `893d633820e5a4a9199ebdde42eb049c80614c5e`
Sources: [data.py](https://github.com/Mikarnival/telecom-billing-playwright-tests/blob/893d633820e5a4a9199ebdde42eb049c80614c5e/app/backend/data.py) (`PLAN_AMOUNTS`, `create_billing_run`); [app.js](https://github.com/Mikarnival/telecom-billing-playwright-tests/blob/893d633820e5a4a9199ebdde42eb049c80614c5e/app/frontend/app.js) (`formatAmount`).

## PL-01 — Mock plan amount table

Monthly invoice generation uses a fixed mapping from plan name to amount. These are configured simulation values, not verified commercial tariffs or a promise about a customer's current invoice.

| Exact plan name | Configured amount |
| --- | ---: |
| 5G Unlimited | 89.00 |
| Fiber Business | 249.00 |
| Business Mobile | 399.00 |

An eligible contract using `5G Unlimited` receives amount 89.00 when a new invoice is generated. A `Fiber Business` contract receives 249.00. The calculation does not inspect usage, customer type, activation date, or discounts. It looks up the plan name directly.

For example, changing a customer from Private to Business would not by itself select a different price: this implementation's amount mapping is keyed by contract plan. Invoice eligibility still depends on the separate checks in `BR-02`.

The table explains generation behavior at the pinned source revision. To answer a question about a specific invoice's actual amount, retrieve that invoice through the existing Billing API tool rather than substituting a value from the table.

## PL-02 — Unknown plans and currency boundaries

Plan lookup uses the exact string key. There is no normalization or fallback price. A plan not found in the mapping causes that contract to be skipped during generation. For example, `fiber business` is not the configured key `Fiber Business`. Successful contract creation does not guarantee a recognized billing plan.

The invoice records do not contain a currency field. The frontend displays amounts with a euro symbol through its formatting function, but that presentation choice does not supply currency metadata in the API response. An answer grounded in backend invoice data should state the numeric amount without assuming EUR or another currency.

The simulation also does not define whether amounts include tax. It provides no VAT rate, tax calculation, discount schedule, or proration formula. A fixed amount must not be described as tax-inclusive or prorated without an additional approved source.
