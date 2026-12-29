ALTER TABLE memberships DROP CONSTRAINT memberships_role_check;
ALTER TABLE memberships ADD CONSTRAINT memberships_role_check
    CHECK (role IN ('OWNER','PROCUREMENT_MANAGER','REQUESTER','APPROVER','FINANCE_OFFICER','RECEIVING_OFFICER','AUDITOR','SUPPLIER'));
ALTER TABLE organization_invitations DROP CONSTRAINT organization_invitations_role_check;
ALTER TABLE organization_invitations ADD CONSTRAINT organization_invitations_role_check
    CHECK (role IN ('OWNER','PROCUREMENT_MANAGER','REQUESTER','APPROVER','FINANCE_OFFICER','RECEIVING_OFFICER','AUDITOR','SUPPLIER'));
ALTER TABLE organization_invitations ADD COLUMN supplier_id uuid;
ALTER TABLE organization_invitations ADD CONSTRAINT invitations_supplier_scope_fk
    FOREIGN KEY (organization_id,supplier_id) REFERENCES suppliers (organization_id,id);
ALTER TABLE organization_invitations ADD CONSTRAINT supplier_invitation_role_check
    CHECK ((role='SUPPLIER' AND supplier_id IS NOT NULL) OR (role<>'SUPPLIER' AND supplier_id IS NULL));

CREATE TABLE supplier_accounts (
    organization_id uuid NOT NULL,
    supplier_id uuid NOT NULL,
    user_id uuid NOT NULL REFERENCES app_users(id),
    PRIMARY KEY (organization_id,supplier_id,user_id),
    FOREIGN KEY (organization_id,supplier_id) REFERENCES suppliers (organization_id,id)
);
CREATE INDEX supplier_accounts_user_idx ON supplier_accounts (organization_id,user_id,supplier_id);
