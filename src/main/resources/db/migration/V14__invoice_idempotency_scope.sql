ALTER TABLE supplier_invoices DROP CONSTRAINT supplier_invoices_organization_id_operation_key_key;
ALTER TABLE supplier_invoices ADD CONSTRAINT supplier_invoices_actor_operation_unique
    UNIQUE (organization_id,created_by,operation_key);
CREATE UNIQUE INDEX supplier_invoices_number_normalized_idx
    ON supplier_invoices (organization_id,supplier_id,lower(invoice_number));
