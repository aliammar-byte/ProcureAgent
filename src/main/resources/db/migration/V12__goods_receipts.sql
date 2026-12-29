CREATE TABLE goods_receipts (
 id uuid PRIMARY KEY,
 organization_id uuid NOT NULL,
 purchase_order_id uuid NOT NULL,
 operation_key text NOT NULL CHECK(length(operation_key) BETWEEN 8 AND 128),
 delivery_reference text NOT NULL CHECK(length(trim(delivery_reference)) BETWEEN 1 AND 200),
 received_by uuid NOT NULL REFERENCES app_users(id),
 received_at timestamptz NOT NULL DEFAULT now(),
 UNIQUE(organization_id,id),
 UNIQUE(organization_id,id,purchase_order_id),
 UNIQUE(organization_id,operation_key),
 FOREIGN KEY(organization_id,purchase_order_id) REFERENCES purchase_orders(organization_id,id)
);
CREATE TABLE goods_receipt_lines (
 organization_id uuid NOT NULL,
 receipt_id uuid NOT NULL,
 purchase_order_id uuid NOT NULL,
 purchase_order_line_id uuid NOT NULL,
 accepted_quantity numeric(20,4) NOT NULL CHECK(accepted_quantity>=0),
 rejected_quantity numeric(20,4) NOT NULL CHECK(rejected_quantity>=0),
 rejection_reason text,
 CHECK(accepted_quantity+rejected_quantity>0),
 CHECK(rejected_quantity=0 OR (rejection_reason IS NOT NULL AND length(trim(rejection_reason))>0)),
 PRIMARY KEY(organization_id,receipt_id,purchase_order_line_id),
 FOREIGN KEY(organization_id,receipt_id,purchase_order_id) REFERENCES goods_receipts(organization_id,id,purchase_order_id),
 FOREIGN KEY(organization_id,purchase_order_id,purchase_order_line_id) REFERENCES purchase_order_lines(organization_id,purchase_order_id,id)
);
CREATE INDEX goods_receipt_order_idx ON goods_receipts(organization_id,purchase_order_id);
CREATE INDEX goods_receipt_line_order_idx ON goods_receipt_lines(organization_id,purchase_order_id,purchase_order_line_id);
