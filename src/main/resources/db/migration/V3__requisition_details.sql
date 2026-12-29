ALTER TABLE requisitions
    ADD COLUMN department text,
    ADD COLUMN cost_center text,
    ADD COLUMN category text,
    ADD COLUMN required_delivery_date date,
    ADD COLUMN procurement_method text CHECK (procurement_method IN ('DIRECT','COMPETITIVE')),
    ADD COLUMN priority text CHECK (priority IN ('LOW','NORMAL','HIGH'));

ALTER TABLE requisition_lines ADD COLUMN specifications text;

CREATE TABLE idempotency_records (
    organization_id uuid NOT NULL REFERENCES organizations(id),
    actor_id uuid NOT NULL REFERENCES app_users(id),
    operation text NOT NULL,
    idempotency_key text NOT NULL,
    request_hash char(64) NOT NULL,
    resource_id uuid NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (organization_id, actor_id, operation, idempotency_key)
);
