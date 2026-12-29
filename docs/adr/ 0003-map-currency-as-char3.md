# 0003. Store currency as CHAR(3)

Date: 2026-12-29
Status: Accepted

## Context
Currencies use ISO 4217 codes (GBP, EUR, USD), which are always exactly three letters.
Hibernate maps a Java String to VARCHAR by default. With `ddl-auto: validate`, a CHAR
column fails startup with a "wrong column type" error.

## Options considered
1. CHAR(3) with `@JdbcTypeCode(SqlTypes.CHAR)` on the field.
2. VARCHAR(3) with a CHECK constraint on length. No annotation needed, but the type says less.
3. `java.util.Currency` with an attribute converter. Strongest typing, but more code than v1 needs.

## Decision
Option 1. The column type documents that a currency is always three characters,
and one annotation keeps Hibernate validation happy.

## Consequences
- Any new CHAR column needs the same annotation, or startup validation fails.
- Currency codes aren't checked against the ISO list yet; validation happens at the API edge.
- Revisit option 3 if currency handling grows (e.g. per-currency decimal places).lumn where it expected VARCHAR, and refuses to start with a "wrong column type" error. until you apply the fix is @JdbcTypeCode(SqlTypes.CHAR) on the field.