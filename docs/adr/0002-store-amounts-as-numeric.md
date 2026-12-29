# 0002. Store payment amounts as NUMERIC(19,2)

Date: 2026-12-29
Status: Accepted

## Context
Payments carry money amounts. Floating-point types (float, double) can't represent
values like 0.10 exactly, so totals drift and reconciliation breaks.

## Options considered
1. NUMERIC(19,2) in Postgres, BigDecimal in Java
2. BIGINT minor units (pennies), long in Java
3. DOUBLE PRECISION — rejected outright: inexact

## Decision
NUMERIC(19,2) with BigDecimal. Exact, readable in SQL, and maps directly to JPA.
A CHECK constraint rejects zero and negative amounts.

## Consequences
- Compare amounts with compareTo, not equals (10.0 vs 10.00).
- Fixed at 2 decimal places. Currencies with 0 or 3 decimals (JPY, BHD)
  would need a different scale — revisit if we add them.