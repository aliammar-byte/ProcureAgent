CREATE UNIQUE INDEX app_users_email_normalized_idx ON app_users (lower(email));

CREATE TABLE auth_sessions (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app_users(id) ON DELETE CASCADE,
    token_hash char(64) NOT NULL UNIQUE,
    expires_at timestamptz NOT NULL,
    revoked_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX auth_sessions_user_active_idx ON auth_sessions (user_id, expires_at) WHERE revoked_at IS NULL;

ALTER TABLE budgets ADD CONSTRAINT budgets_tenant_id_unique UNIQUE (organization_id, id);
ALTER TABLE requisitions ADD CONSTRAINT requisitions_tenant_id_unique UNIQUE (organization_id, id);
ALTER TABLE requisitions DROP CONSTRAINT requisitions_budget_id_fkey;
ALTER TABLE requisitions ADD CONSTRAINT requisitions_tenant_budget_fk
    FOREIGN KEY (organization_id, budget_id) REFERENCES budgets (organization_id, id);
ALTER TABLE requisition_lines DROP CONSTRAINT requisition_lines_requisition_id_fkey;
ALTER TABLE requisition_lines ADD CONSTRAINT requisition_lines_tenant_requisition_fk
    FOREIGN KEY (organization_id, requisition_id) REFERENCES requisitions (organization_id, id);
