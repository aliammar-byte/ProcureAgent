# ProcureAgent AI

ProcureAgent AI is an in-progress procurement platform for organizations that need auditable purchasing workflows and supplier intelligence.

## Problem and approach

Procurement decisions combine policy, supplier eligibility, budgets, approvals, delivery, and invoices. The project is being built as a modular Java application with deterministic business rules and PostgreSQL persistence. This checkout currently contains the foundation only; it is not ready for users or production deployment.

## Implemented features

- Spring Boot application with registration, login, revocable sessions, organization invitations, roles, and membership-scoped access.
- Flyway schema for organizations, users, memberships, invitations, budgets, requisitions, suppliers, audit events, an event outbox, and idempotency records.
- Decimal financial calculation for line and order discounts, tax inclusive and exclusive prices, and shipping.
- Tenant-scoped requisition draft, list, detail, and submission APIs with idempotent creation and outbox recording.
- Supplier onboarding, PDF registration document review, eligibility-gated activation, and suspension.
- Finance users can approve exact-match partial invoices against purchase orders and accepted receipts, with transactional budget recognition.
- Finance users can record credit notes against approved invoices with an auditable budget reversal.
- Vue interface for registration, login, organization selection, member invitations, requisitions, suppliers, and exact-match invoices and credits.
- Domain and frontend tests for calculations, lifecycle transitions, PDF validation, and session handling.

## Technology stack

| Technology | Purpose |
| --- | --- |
| Java 25 | Current LTS runtime for enterprise Java work |
| Spring Boot 4.2 | Mainstream application framework and operational tooling |
| PostgreSQL 17 | Relational transactions and numeric financial data |
| Flyway | Repeatable schema migration |
| Maven | Standard Java build and dependency management |
| Docker Compose | Reproducible local database and application startup |
| Vue 3 and TypeScript | Reactive user interface with checked API contracts |
| Vite | Fast frontend development and static builds |
| Apache PDFBox | Parse and validate supplier registration PDFs before storage |

## Architecture

```mermaid
flowchart LR
  Browser --> Vue[Vue frontend]
  Vue --> API[Spring Boot API]
  API --> Domain[Domain services]
  Domain --> DB[(PostgreSQL)]
  DB --> Outbox[Outbox table]
```

Requisition submission writes an outbox row in its database transaction. No publisher or consumer is implemented yet.

## Prerequisites

- Java JDK 25 and Maven 3.9.11, or Docker Engine with Compose v2. Node.js 24 and npm 11 for the frontend.
- Available ports 8080 and 5432.

## Getting started

The intended Docker startup command is:

```powershell
docker compose up --build
```

This command was verified locally. It built the image, ran eight backend unit tests, started PostgreSQL and the API, applied Flyway migrations v1–v5, and returned `UP` from `GET /actuator/health`. Stop the local stack with `docker compose down`.

Start the frontend in another terminal:

```powershell
cd frontend
npm ci
npm run dev
```

For a host build, start PostgreSQL from `docker-compose.yml`, set the environment variables below, then run `mvn verify` and `mvn spring-boot:run`.

## Configuration

Copy `.env.example` for local configuration. Do not use its sample password outside local development.

| Variable | Purpose | Example | Required |
| --- | --- | --- | --- |
| `DATABASE_URL` | JDBC PostgreSQL URL | `jdbc:postgresql://localhost:5432/procureagent` | Yes |
| `DATABASE_USER` | Database account | `procureagent` | Yes |
| `DATABASE_PASSWORD` | Database password | `change-this-local-password` | Yes |
| `PORT` | HTTP port | `8080` | No |
| `FRONTEND_ORIGIN` | Allowed browser origin for the API | `http://localhost:5173` | No |

The frontend accepts `VITE_API_BASE_URL`; see [frontend/README.md](frontend/README.md).

## Usage

`GET /actuator/health`, `POST /api/auth/register`, and `POST /api/auth/login` are public. Registration accepts email, a password of at least 12 characters, organization name, ISO currency code, and timezone. The response contains a bearer token. Authenticated endpoints include `POST /api/auth/logout`, `GET /api/organizations`, invitation and membership routes, requisition routes, and supplier routes under `/api/organizations/{organizationId}`. Creating a requisition requires an `Idempotency-Key` header. Supplier activation requires a reviewed, unexpired registration PDF. Run `./scripts/verify-auth.ps1`, `./scripts/verify-membership.ps1`, and `./scripts/verify-supplier.ps1` against the local stack for concrete API flows.

## Testing

Run `mvn verify` for backend unit tests and packaging. The container build ran Maven verification successfully: eight tests, zero failures, zero errors, zero skipped. Run `npm run typecheck`, `npm test`, `npm run build`, and `npm audit --audit-level=moderate` in `frontend`. The frontend has one passing test. All three local workflow scripts passed. There is no configured formatter or linter yet. Host Maven was unavailable; verification used the Java 25 Docker build image.

## Deployment

`Dockerfile` defines a multi-stage image build and non-root runtime. `docker-compose.yml` was verified for local startup. Production hosting, resource measurements, and zero-cost compatibility remain unverified.

## Project structure

```text
src/main/java/       Application, security, financial, and requisition domain code
src/main/resources/  Runtime configuration and Flyway migration
src/test/java/       Domain unit tests
frontend/            Vue application and frontend tests
scripts/             Local API verification
docs/                Architecture, rules, and delivery status
Dockerfile           Container build
docker-compose.yml   Local PostgreSQL and API
```

## Roadmap and known limitations

The remaining work includes full organization settings, supplier portal and performance data, RFQs, budget reservations, approvals, orders, receipts, invoices, Kafka, AI, RAG, most analytics, a public demo, and end-to-end tests. Session storage is used for the browser bearer token; a secure cookie design, rate limiting, and CSRF review are required before production use. See `IMPLEMENTATION_STATUS.md` for section-by-section progress.

Invoice approval currently requires exact unit prices and fully accepted quantities. The API does not yet support discrepancy review, configurable tolerances, or invoice drafts. The finance invoice screen accepts invoice and credit inputs and shows recorded credits. Each invoice line uses the purchase order's tax and discount snapshot. Cumulative line rounding keeps partial invoices aligned with the original order calculation. Credit notes reduce recognized expenditure without restoring invoice quantity or purchase commitments.

## License and author

Copyright 2026 Ali Ammar. No license has been granted yet.
