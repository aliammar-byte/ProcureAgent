# Architecture and implementation status

The target architecture is a modular monolith with PostgreSQL as the transactional source of truth. Business changes and outbox events must commit together. Event publishers and consumers will treat delivery as at least once and deduplicate effects by event ID.

The implemented slices include browser pages, tenant-aware authentication, invitations, requisition creation and submission, supplier registration document review, financial calculation, and five migrations. Supplier PDFs are stored in PostgreSQL bytea for the current local slice. No external AI, Kafka publisher, Redis, or vector retrieval is implemented. No production sizing claim is justified yet.

```mermaid
flowchart TD
  Browser --> API
  API --> Authorization
  Authorization --> Procurement
  Procurement --> Finance
  Procurement --> Postgres
  Finance --> Postgres
  Postgres --> Outbox
  Outbox -. planned .-> Worker
```

Cross-tenant foreign keys and row access policies need to be designed before tenant data is accepted. The current migration is incomplete for production use.
