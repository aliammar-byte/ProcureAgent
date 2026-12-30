# Progress

## Goods receipts

The PostgreSQL API regression in `scripts/verify-rfq.py` covers partial acceptance, rejection, replacement delivery, tenant and supplier denial, idempotency, concurrent over-receipt prevention, invalid lines, audit and outbox creation, and a forced rollback. The integration workflow checks migrations through V12. The full script passed locally against Docker Compose.

## Remaining work

Invoice matching, credit notes, complete lifecycle, resilient event consumers, document intelligence, agent workflows, Redis, comprehensive frontend coverage, security hardening, demo, and free-tier deployment verification remain incomplete. See `IMPLEMENTATION_STATUS.md` for the broader requirements.

## Invoice matching

An initial finance-only API approves exact-match invoices against order lines and accepted receipt quantities. It stores invoice snapshots and atomically moves commitments into recognized expenditure. PostgreSQL integration checks cover partial invoices, replay, duplicates, supplier and tenant denial, concurrent over-invoicing, and rollback after a forced outbox failure. Discrepancy review, tolerances, supplier submission, frontend, and complete lifecycle handling remain outstanding.

## Credit notes

Finance users can record amount-based credit notes against approved invoices. The service enforces currency precision and the remaining invoice balance, records audit and outbox entries, and reduces recognized expenditure in the same transaction. Local PostgreSQL tests cover duplicate keys, authorization, concurrent credits and rollback. Credits currently do not restore invoicable quantities or commitments, and supplier submission remains outstanding. A finance screen supports the implemented invoice and credit operations; browser verification remains outstanding.
