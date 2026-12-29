CREATE TABLE rfqs (
    id uuid PRIMARY KEY,
    organization_id uuid NOT NULL REFERENCES organizations(id),
    requisition_id uuid NOT NULL,
    status text NOT NULL CHECK (status IN ('DRAFT','OPEN','CLOSED','EVALUATING','AWARDED','CANCELLED')),
    submission_deadline timestamptz NOT NULL,
    currency char(3) NOT NULL,
    allow_partial boolean NOT NULL DEFAULT false,
    commercial_terms text NOT NULL,
    created_by uuid NOT NULL REFERENCES app_users(id),
    version bigint NOT NULL DEFAULT 0,
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (organization_id,id),
    UNIQUE (organization_id,requisition_id),
    FOREIGN KEY (organization_id,requisition_id) REFERENCES requisitions (organization_id,id)
);

CREATE TABLE rfq_lines (
    id uuid PRIMARY KEY,
    organization_id uuid NOT NULL,
    rfq_id uuid NOT NULL,
    requisition_line_id uuid NOT NULL REFERENCES requisition_lines(id),
    description text NOT NULL,
    specifications text,
    quantity numeric(20,4) NOT NULL CHECK (quantity>0),
    unit text NOT NULL,
    UNIQUE (organization_id,rfq_id,id),
    FOREIGN KEY (organization_id,rfq_id) REFERENCES rfqs (organization_id,id)
);

CREATE TABLE rfq_supplier_invitations (
    organization_id uuid NOT NULL,
    rfq_id uuid NOT NULL,
    supplier_id uuid NOT NULL,
    invited_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (organization_id,rfq_id,supplier_id),
    FOREIGN KEY (organization_id,rfq_id) REFERENCES rfqs (organization_id,id),
    FOREIGN KEY (organization_id,supplier_id) REFERENCES suppliers (organization_id,id)
);

CREATE TABLE quotations (
    id uuid PRIMARY KEY,
    organization_id uuid NOT NULL,
    rfq_id uuid NOT NULL,
    supplier_id uuid NOT NULL,
    status text NOT NULL CHECK (status IN ('DRAFT','SUBMITTED','SUPERSEDED','WITHDRAWN','EXPIRED','ACCEPTED','REJECTED')),
    current_version integer NOT NULL CHECK (current_version>0),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (organization_id,rfq_id,id),
    UNIQUE (organization_id,rfq_id,supplier_id),
    FOREIGN KEY (organization_id,rfq_id,supplier_id)
        REFERENCES rfq_supplier_invitations (organization_id,rfq_id,supplier_id)
);

CREATE TABLE quotation_versions (
    id uuid PRIMARY KEY,
    organization_id uuid NOT NULL,
    rfq_id uuid NOT NULL,
    quotation_id uuid NOT NULL,
    version integer NOT NULL CHECK (version>0),
    currency char(3) NOT NULL,
    total numeric(20,4) NOT NULL CHECK (total>=0),
    valid_until date NOT NULL,
    delivery_days integer NOT NULL CHECK (delivery_days>0),
    payment_terms text NOT NULL,
    submitted_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (organization_id,rfq_id,quotation_id,version),
    FOREIGN KEY (organization_id,rfq_id,quotation_id) REFERENCES quotations (organization_id,rfq_id,id)
);

CREATE TABLE quotation_version_lines (
    id uuid PRIMARY KEY,
    organization_id uuid NOT NULL,
    rfq_id uuid NOT NULL,
    quotation_id uuid NOT NULL,
    quotation_version integer NOT NULL,
    rfq_line_id uuid NOT NULL,
    quantity numeric(20,4) NOT NULL CHECK (quantity>0),
    unit_price numeric(20,4) NOT NULL CHECK (unit_price>=0),
    discount_rate numeric(8,6) NOT NULL CHECK (discount_rate>=0 AND discount_rate<=1),
    tax_rate numeric(8,6) NOT NULL CHECK (tax_rate>=0 AND tax_rate<=1),
    tax_inclusive boolean NOT NULL,
    UNIQUE (organization_id,rfq_id,quotation_id,quotation_version,rfq_line_id),
    FOREIGN KEY (organization_id,rfq_id,quotation_id,quotation_version)
        REFERENCES quotation_versions (organization_id,rfq_id,quotation_id,version),
    FOREIGN KEY (organization_id,rfq_id,rfq_line_id) REFERENCES rfq_lines (organization_id,rfq_id,id)
);

CREATE INDEX rfqs_tenant_status_idx ON rfqs (organization_id,status,submission_deadline);
CREATE INDEX quotation_versions_latest_idx ON quotation_versions (organization_id,rfq_id,quotation_id,version DESC);
