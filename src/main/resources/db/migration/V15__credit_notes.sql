CREATE TABLE invoice_credit_notes (
    id uuid PRIMARY KEY,
    organization_id uuid NOT NULL,
    purchase_order_id uuid NOT NULL,
    invoice_id uuid NOT NULL,
    credit_number text NOT NULL CHECK (length(trim(credit_number)) BETWEEN 1 AND 120),
    amount numeric(20,4) NOT NULL CHECK (amount > 0),
    reason text NOT NULL CHECK (length(trim(reason)) BETWEEN 1 AND 4000),
    operation_key text NOT NULL CHECK (length(operation_key) BETWEEN 8 AND 128),
    created_by uuid NOT NULL REFERENCES app_users(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (organization_id, created_by, operation_key),
    FOREIGN KEY (organization_id, invoice_id, purchase_order_id)
        REFERENCES supplier_invoices (organization_id, id, purchase_order_id)
);
CREATE UNIQUE INDEX invoice_credit_notes_number_idx
    ON invoice_credit_notes (organization_id, invoice_id, lower(credit_number));
CREATE INDEX invoice_credit_notes_invoice_idx ON invoice_credit_notes (organization_id, invoice_id);
