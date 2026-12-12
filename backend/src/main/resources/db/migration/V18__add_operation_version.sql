-- Control de concurrencia optimista del libro de operaciones.

ALTER TABLE portfolio_operation
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
