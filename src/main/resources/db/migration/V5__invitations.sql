CREATE TABLE organization_invitations (
    id uuid PRIMARY KEY,
    organization_id uuid NOT NULL REFERENCES organizations(id),
    email text NOT NULL,
    role text NOT NULL CHECK (role IN ('OWNER','PROCUREMENT_MANAGER','REQUESTER','APPROVER','FINANCE_OFFICER','RECEIVING_OFFICER','AUDITOR')),
    token_hash char(64) NOT NULL UNIQUE,
    invited_by uuid NOT NULL REFERENCES app_users(id),
    expires_at timestamptz NOT NULL,
    accepted_at timestamptz,
    revoked_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX invitations_tenant_email_idx ON organization_invitations (organization_id, lower(email), expires_at);
