CREATE TABLE rfq_awards (
    organization_id uuid NOT NULL,
    rfq_id uuid NOT NULL,
    quotation_id uuid NOT NULL,
    quotation_version integer NOT NULL,
    selected_by uuid NOT NULL REFERENCES app_users(id),
    rationale text NOT NULL CHECK (length(trim(rationale)) >= 10),
    selected_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (organization_id,rfq_id),
    FOREIGN KEY (organization_id,rfq_id,quotation_id,quotation_version)
        REFERENCES quotation_versions(organization_id,rfq_id,quotation_id,version)
);
