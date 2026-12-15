# Contract lifecycle

Document ID: BILLING-CL
Version: 1.0
Classification: implemented behavior with explicit limitations
Source revision: `893d633820e5a4a9199ebdde42eb049c80614c5e`
Sources: [data.py](https://github.com/Mikarnival/telecom-billing-playwright-tests/blob/893d633820e5a4a9199ebdde42eb049c80614c5e/app/backend/data.py) (`create_customer`, `create_contract`, `activate_contract`); [main.py](https://github.com/Mikarnival/telecom-billing-playwright-tests/blob/893d633820e5a4a9199ebdde42eb049c80614c5e/app/backend/main.py) (customer and contract endpoints).

## CL-01 — Customer prerequisites and contract creation

The simulation represents customers separately from contracts. A customer holds an ID, a name, a customer type, and a status. Creating a customer assigns status `Active`. A contract references a customer ID and contains its own contract ID, plan name, and status. Customer status and contract status are separate fields; an Active customer does not automatically make a new contract Active.

Contract creation looks up the supplied customer ID. If the customer does not exist, the API returns HTTP 404. If the customer exists, the contract is appended with status `Draft`. The creation operation assigns Draft rather than accepting a requested lifecycle status from the caller.

| Operation | Prerequisite | Assigned status |
| --- | --- | --- |
| Create customer | Expected customer fields supplied | Active |
| Create contract | Referenced customer exists | Draft |

For example, creating a contract for an existing business customer with the plan `Fiber Business` produces a Draft contract. That contract is not eligible for monthly invoice generation until it becomes Active. The plan name alone does not determine lifecycle eligibility.

Creation currently does not reject duplicate customer or contract IDs. Contract creation also does not validate the plan against configured billing amounts. These are implementation limitations, not recommendations for commercial contract management. A contract can therefore be created successfully and still be skipped by monthly billing because its plan is unknown.

## CL-02 — Contract activation and lifecycle boundaries

Activation finds an existing contract and sets its status to `Active`. An unknown contract returns HTTP 404. Calling activation for an already Active contract leaves it Active; the backend does not enforce a Draft-only transition guard.

The intended learning workflow is:

1. Create a customer, or use an existing customer.
2. Create a Draft contract referencing that customer.
3. Activate the contract.
4. Run billing for a period that has not already been completed.

Activation itself does not create an invoice. Monthly billing is a separate operation with additional checks described in `BR-02`. Activating a contract after a period has already been processed does not cause a repeated run for that period to generate more invoices; see `BR-04`.

The implementation provides no cancellation, suspension, or reactivation policy. It also does not model an activation date or effective date for pricing. Do not infer proration, backdated charges, or a commercial service entitlement from this simplified status change.
