# Business rules

Financial totals are computed by `FinancialCalculator` using `BigDecimal`; callers must not supply authoritative totals. Input quantities must be positive. Unit prices, shipping, discounts, and tax rates must be nonnegative. Rates are fractions from zero through one.

Budget availability is intended to equal allocation plus approved adjustments minus active reservations, outstanding commitments, and recognized expenditure. The first migration enforces a nonnegative aggregate balance, but no transactional reservation service exists yet.

No procurement workflow or authorization invariant is claimed as implemented. The next vertical slice must add tenant-scoped persistence and tests before exposing mutation APIs.
