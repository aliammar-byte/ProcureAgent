CREATE TABLE approval_policies (
 organization_id uuid NOT NULL REFERENCES organizations(id),
 currency varchar(3) NOT NULL,
 finance_threshold numeric(20,4) NOT NULL CHECK (finance_threshold >= 0),
 version bigint NOT NULL DEFAULT 0,
 PRIMARY KEY (organization_id,currency)
);
CREATE TABLE approval_workflows (
 id uuid PRIMARY KEY,
 organization_id uuid NOT NULL,
 requisition_id uuid NOT NULL,
 requisition_version bigint NOT NULL,
 budget_id uuid NOT NULL,
 allocation_version bigint NOT NULL,
 amount numeric(20,4) NOT NULL CHECK (amount > 0),
 policy_version bigint NOT NULL,
 requires_finance boolean NOT NULL,
 status text NOT NULL CHECK (status IN ('PENDING','APPROVED','REJECTED','STALE')),
 created_at timestamptz NOT NULL DEFAULT now(),
 UNIQUE (organization_id,id),
 FOREIGN KEY (organization_id,requisition_id,budget_id) REFERENCES budget_allocations(organization_id,requisition_id,budget_id)
);
CREATE UNIQUE INDEX approval_one_pending ON approval_workflows(organization_id,requisition_id) WHERE status='PENDING';
CREATE TABLE approval_decisions (
 organization_id uuid NOT NULL,
 workflow_id uuid NOT NULL,
 step integer NOT NULL CHECK (step IN (1,2)),
 actor_id uuid NOT NULL REFERENCES app_users(id),
 decision text NOT NULL CHECK (decision IN ('APPROVE','REJECT')),
 rationale text NOT NULL CHECK (length(trim(rationale)) BETWEEN 10 AND 4000),
 decided_at timestamptz NOT NULL DEFAULT now(),
 PRIMARY KEY (organization_id,workflow_id,step),
 UNIQUE (organization_id,workflow_id,actor_id),
 FOREIGN KEY (organization_id,workflow_id) REFERENCES approval_workflows(organization_id,id)
);
