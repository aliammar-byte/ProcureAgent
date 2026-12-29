CREATE TABLE supplier_invoices (
    id uuid PRIMARY KEY,
    organization_id uuid NOT NULL,
    purchase_order_id uuid NOT NULL,
    supplier_id uuid NOT NULL,
    invoice_number text NOT NULL CHECK (length(trim(invoice_number)) BETWEEN 1 AND 120),
    operation_key text NOT NULL CHECK (length(operation_key) BETWEEN 8 AND 128),
    status text NOT NULL CHECK (status IN ('APPROVED')),
    currency varchar(3) NOT NULL,
    total numeric(20,4) NOT NULL CHECK (total > 0),
    created_by uuid NOT NULL REFERENCES app_users(id),
    created_at timestamptz NOT NULL DEFAULT now(),
    UNIQUE (organization_id,id,purchase_order_id),
    UNIQUE (organization_id,supplier_id,invoice_number),
    UNIQUE (organization_id,operation_key),
    FOREIGN KEY (organization_id,purchase_order_id) REFERENCES purchase_orders(organization_id,id),
    FOREIGN KEY (organization_id,supplier_id) REFERENCES suppliers(organization_id,id)
);

CREATE TABLE supplier_invoice_lines (
    organization_id uuid NOT NULL,
    invoice_id uuid NOT NULL,
    purchase_order_id uuid NOT NULL,
    purchase_order_line_id uuid NOT NULL,
    quantity numeric(20,4) NOT NULL CHECK (quantity > 0),
    unit_price numeric(20,4) NOT NULL CHECK (unit_price >= 0),
    line_total numeric(20,4) NOT NULL CHECK (line_total >= 0),
    PRIMARY KEY (organization_id,invoice_id,purchase_order_line_id),
    FOREIGN KEY (organization_id,invoice_id,purchase_order_id)
        REFERENCES supplier_invoices(organization_id,id,purchase_order_id),
    FOREIGN KEY (organization_id,purchase_order_id,purchase_order_line_id)
        REFERENCES purchase_order_lines(organization_id,purchase_order_id,id)
);
CREATE INDEX invoice_lines_order_idx ON supplier_invoice_lines(organization_id,purchase_order_id,purchase_order_line_id);
