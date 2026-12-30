# ProcureAgent AI frontend

The Vue 3 interface gives organization members registration, login, invitations, requisition, and supplier flows backed by the local API.

## Problem and solution

Procurement requests need a clear place to begin and a visible status. This frontend connects to the authenticated API and shows persisted records; it does not invent metrics or workflow actions.

## Features

- Public landing, registration, and login screens.
- Organization selection and tenant-scoped requisition list.
- Requisition draft form, detail view, and submission action.
- Supplier directory, registration PDF review, activation, and suspension views.
- Organization invitation acceptance and owner member management.
- Finance invoice approval and credit note recording for existing purchase orders.
- Loading, empty, and API error states.

## Stack and architecture

Vue 3 supplies reactive UI, TypeScript checks data contracts, Vue Router controls navigation, and Vite builds static assets. These are maintained, widely used frontend tools.

```mermaid
flowchart LR
  Browser --> Vue[Vue frontend]
  Vue --> API[Spring Boot API]
  API --> DB[(PostgreSQL)]
```

## Prerequisites and start

Node.js 24 and npm 11. Start the backend with `docker compose up --build -d` from the repository root, then run:

```powershell
cd frontend
npm ci
npm run dev
```

## Configuration

Copy `.env.example` to `.env.local` if the API runs elsewhere.

| Variable | Purpose | Example | Required |
| --- | --- | --- | --- |
| `VITE_API_BASE_URL` | Backend HTTP origin | `http://localhost:8080` | No |

## Usage and testing

Open the local Vite URL, register a workspace, create a requisition, and submit it. Run `npm run typecheck`, `npm test`, and `npm run build`. No browser test or component test is present yet.

## Deployment and limitations

`npm run build` writes static assets to `dist/` for a static host. Deployment is unverified. The bearer token is stored in session storage, so a future session cookie design with CSRF protection is required before production use. Additional procurement pages and permission-aware controls remain to be built.

## Project structure

```text
src/api.ts       Typed API client
src/session.ts   Browser session state
src/router.ts    Route definitions
src/views/       Current vertical-slice pages
src/style.css    Shared responsive styles
```

Copyright 2026 Ali Ammar. No license has been granted yet.
