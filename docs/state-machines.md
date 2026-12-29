# Requisition state machine

`RequisitionStatus` defines allowed transitions. Application services must additionally check actor permission, tenant, financial snapshot, approval validity, and record an audit event before a transition is persisted. There is no transition API yet.

```mermaid
flowchart LR
  DRAFT --> SUBMITTED --> UNDER_REVIEW --> SOURCING --> EVALUATION --> PENDING_APPROVAL --> APPROVED --> ORDERED --> CLOSED
  UNDER_REVIEW --> REJECTED
  PENDING_APPROVAL --> REJECTED
  SUBMITTED --> RETURNED_FOR_REVISION --> SUBMITTED
  PENDING_APPROVAL --> RETURNED_FOR_REVISION
  ORDERED --> CANCELLED
```

Other allowed cancellation and return transitions are defined in the enum. Cancellation is terminal.
