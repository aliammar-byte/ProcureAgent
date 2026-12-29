# Testing status

Eight domain unit tests pass in the Java 25 Docker build with zero failures, zero errors, and zero skipped tests. Three cover mixed tax rates and discounts, tax inclusive fractional quantity, and invalid quantities or rates. Three cover allowed and disallowed requisition transitions. Two cover readable and forged PDF content. The application starts with PostgreSQL 17, Flyway migrations v1–v5 succeed, and `GET /actuator/health` returns `UP`.

`./scripts/verify-auth.ps1` checks registration, login, wrong password, duplicate email, logout revocation, same-tenant access, cross-tenant denial, idempotent requisition creation, conflicting idempotency keys, invalid line rejection, submission, and duplicate submission. `./scripts/verify-membership.ps1` checks invitation recipient binding, replay rejection, final owner protection, and access loss after member removal. `./scripts/verify-supplier.ps1` checks eligibility gating, PDF upload and exact download bytes, cross-tenant download denial, review, activation, and suspension. One frontend test checks bearer forwarding and clearing an expired session; type checking, production build, and dependency audit pass.

Critical missing coverage includes authorization, tenant isolation, migrations, budget concurrency, approvals, outbox delivery, invoices, AI tool boundaries, and browser flows.
