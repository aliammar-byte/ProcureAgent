CREATE TABLE suppliers (
    id uuid PRIMARY KEY,
    organization_id uuid NOT NULL REFERENCES organizations(id),
    legal_name text NOT NULL,
    trading_name text,
    contact_email text NOT NULL,
    category text NOT NULL,
    country_code char(2) NOT NULL,
    status text NOT NULL CHECK (status IN ('PENDING_REVIEW','ACTIVE','SUSPENDED','REJECTED','ARCHIVED')),
    risk_status text NOT NULL DEFAULT 'UNKNOWN' CHECK (risk_status IN ('UNKNOWN','REVIEW_REQUIRED','ASSESSED')),
    version bigint NOT NULL DEFAULT 0,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (organization_id, id),
    UNIQUE (organization_id, legal_name)
);
CREATE INDEX suppliers_tenant_status_idx ON suppliers (organization_id, status, legal_name);

CREATE TABLE supplier_documents (
    id uuid PRIMARY KEY,
    organization_id uuid NOT NULL,
    supplier_id uuid NOT NULL,
    document_type text NOT NULL,
    filename text NOT NULL,
    content_type text NOT NULL CHECK (content_type = 'application/pdf'),
    content_sha256 char(64) NOT NULL,
    content bytea NOT NULL,
    expires_on date NOT NULL,
    reviewed_at timestamptz,
    reviewer_id uuid REFERENCES app_users(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (organization_id, supplier_id) REFERENCES suppliers (organization_id, id)
);
CREATE INDEX supplier_documents_tenant_supplier_idx ON supplier_documents (organization_id, supplier_id, document_type, expires_on);

CREATE TABLE supplier_status_history (
    id uuid PRIMARY KEY,
    organization_id uuid NOT NULL,
    supplier_id uuid NOT NULL,
    actor_id uuid NOT NULL REFERENCES app_users(id),
    from_status text NOT NULL,
    to_status text NOT NULL,
    reason text NOT NULL,
    changed_at timestamptz NOT NULL DEFAULT now(),
    FOREIGN KEY (organization_id, supplier_id) REFERENCES suppliers (organization_id, id)
);
