# Requirements and test coverage

| Requirement | Evidence | Status |
| --- | --- | --- |
| Partial receipt, rejected items, replacement delivery | `scripts/verify-rfq.py` | Passed locally |
| Receipt tenant and supplier authorization | `scripts/verify-rfq.py` | Passed locally |
| Receipt idempotency and conflicting replay | `scripts/verify-rfq.py` | Passed locally |
| Concurrent receipt quantity limits | `scripts/verify-rfq.py` | Passed locally |
| Invalid receipt lines and mandatory reason | `scripts/verify-rfq.py` | Passed locally |
| Receipt audit, outbox and transaction rollback | `scripts/verify-rfq.py` | Passed locally |
| Migration V12 | `.github/workflows/ci.yml` | CI assertion added, pending remote CI |
| Exact-match partial invoices, duplicate prevention, tenant denial, concurrency and rollback | `scripts/verify-rfq.py`, `InvoiceMatchingTest` | Passed locally |
| Amount-based credit note, budget reversal, replay, concurrency and rollback | `scripts/verify-rfq.py` | Passed locally |
| Finance invoice and credit screen | Frontend type check and build | Browser test outstanding |
| Invoice discrepancies, tolerances, credits and full lifecycle | No complete end-to-end tests | Incomplete |
| Messaging, AI, RAG, caching, demo and deployment | No complete end-to-end tests | Incomplete |
