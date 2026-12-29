CREATE TABLE budget_allocations (
    organization_id uuid NOT NULL,
    requisition_id uuid NOT NULL,
    budget_id uuid NOT NULL,
    reserved numeric(20,4) NOT NULL DEFAULT 0 CHECK (reserved >= 0),
    committed numeric(20,4) NOT NULL DEFAULT 0 CHECK (committed >= 0),
    recognized numeric(20,4) NOT NULL DEFAULT 0 CHECK (recognized >= 0),
    version bigint NOT NULL DEFAULT 0,
    PRIMARY KEY (organization_id,requisition_id),
    UNIQUE (organization_id,requisition_id,budget_id),
    FOREIGN KEY (organization_id,requisition_id) REFERENCES requisitions(organization_id,id),
    FOREIGN KEY (organization_id,budget_id) REFERENCES budgets(organization_id,id)
);
CREATE TABLE budget_movements (
    id uuid PRIMARY KEY,
    organization_id uuid NOT NULL,
    requisition_id uuid NOT NULL,
    budget_id uuid NOT NULL,
    operation_key text NOT NULL CHECK (length(operation_key) BETWEEN 8 AND 128),
    movement_type text NOT NULL CHECK (movement_type IN ('RESERVE','RELEASE','COMMIT','RECOGNIZE','CREDIT')),
    amount numeric(20,4) NOT NULL CHECK (amount > 0),
    actor_id uuid NOT NULL REFERENCES app_users(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (organization_id,operation_key),
    FOREIGN KEY (organization_id,requisition_id,budget_id)
        REFERENCES budget_allocations(organization_id,requisition_id,budget_id)
);
CREATE INDEX budget_movements_budget_idx ON budget_movements(organization_id,budget_id,created_at);
