CREATE TABLE payments (
                          id                UUID PRIMARY KEY,
                          idempotency_key   VARCHAR(100)   NOT NULL,
                          debtor_account    VARCHAR(34)    NOT NULL,
                          creditor_account  VARCHAR(34)    NOT NULL,
                          creditor_name     VARCHAR(140)   NOT NULL,
                          amount            NUMERIC(19,2)  NOT NULL,
                          currency          CHAR(3)        NOT NULL,
                          reference         VARCHAR(140),
                          status            VARCHAR(20)    NOT NULL,
                          created_at        TIMESTAMPTZ    NOT NULL,
                          updated_at        TIMESTAMPTZ    NOT NULL,
                          version           BIGINT         NOT NULL DEFAULT 0,
                          CONSTRAINT uq_payments_idempotency_key UNIQUE (idempotency_key),
                          CONSTRAINT ck_payments_amount_positive CHECK (amount > 0)
);