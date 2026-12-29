CREATE TABLE organizations (
    id uuid PRIMARY KEY,
    name text NOT NULL,
    base_currency varchar(3) NOT NULL,
    timezone text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE app_users (
    id uuid PRIMARY KEY,
    email text NOT NULL UNIQUE,
    password_hash text NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE memberships (
    organization_id uuid NOT NULL REFERENCES organizations(id),
    user_id uuid NOT NULL REFERENCES app_users(id),
    role text NOT NULL CHECK (role IN ('OWNER','PROCUREMENT_MANAGER','REQUESTER','APPROVER','FINANCE_OFFICER','RECEIVING_OFFICER','AUDITOR')),
    active boolean NOT NULL DEFAULT true,
    PRIMARY KEY (organization_id, user_id, role)
);

CREATE TABLE budgets (
    id uuid PRIMARY KEY,
    organization_id uuid NOT NULL REFERENCES organizations(id),
    cost_center text NOT NULL,
    fiscal_period text NOT NULL,
    currency varchar(3) NOT NULL,
    allocated numeric(20,4) NOT NULL CHECK (allocated >= 0),
    adjustments numeric(20,4) NOT NULL DEFAULT 0,
    reservations numeric(20,4) NOT NULL DEFAULT 0 CHECK (reservations >= 0),
    commitments numeric(20,4) NOT NULL DEFAULT 0 CHECK (commitments >= 0),
    recognized numeric(20,4) NOT NULL DEFAULT 0 CHECK (recognized >= 0),
    version bigint NOT NULL DEFAULT 0,
    UNIQUE (organization_id, cost_center, fiscal_period, currency),
    CHECK (allocated + adjustments - reservations - commitments - recognized >= 0)
);

CREATE TABLE requisitions (
    id uuid PRIMARY KEY,
    organization_id uuid NOT NULL REFERENCES organizations(id),
    reference text NOT NULL,
    requester_id uuid NOT NULL REFERENCES app_users(id),
    budget_id uuid REFERENCES budgets(id),
    justification text NOT NULL,
    currency varchar(3) NOT NULL,
    status text NOT NULL CHECK (status IN ('DRAFT','SUBMITTED','UNDER_REVIEW','SOURCING','EVALUATION','PENDING_APPROVAL','APPROVED','REJECTED','RETURNED_FOR_REVISION','ORDERED','CANCELLED','CLOSED')),
    version bigint NOT NULL DEFAULT 0,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (organization_id, reference)
);

CREATE TABLE requisition_lines (
    id uuid PRIMARY KEY,
    organization_id uuid NOT NULL,
    requisition_id uuid NOT NULL REFERENCES requisitions(id),
    description text NOT NULL,
    quantity numeric(20,4) NOT NULL CHECK (quantity > 0),
    unit text NOT NULL,
    estimated_unit_cost numeric(20,4) NOT NULL CHECK (estimated_unit_cost >= 0)
);

CREATE INDEX requisitions_tenant_status_idx ON requisitions (organization_id, status, created_at DESC);
CREATE INDEX requisition_lines_tenant_requisition_idx ON requisition_lines (organization_id, requisition_id);

CREATE TABLE audit_events (
    id uuid PRIMARY KEY,
    organization_id uuid NOT NULL REFERENCES organizations(id),
    actor_id uuid,
    action text NOT NULL,
    resource_type text NOT NULL,
    resource_id uuid NOT NULL,
    occurred_at timestamptz NOT NULL DEFAULT now(),
    details jsonb NOT NULL DEFAULT '{}'::jsonb
);

CREATE TABLE outbox_events (
    id uuid PRIMARY KEY,
    organization_id uuid NOT NULL REFERENCES organizations(id),
    aggregate_type text NOT NULL,
    aggregate_id uuid NOT NULL,
    aggregate_version bigint NOT NULL,
    event_type text NOT NULL,
    schema_version integer NOT NULL,
    payload jsonb NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    published_at timestamptz
);

CREATE INDEX outbox_unpublished_idx ON outbox_events (created_at) WHERE published_at IS NULL;
