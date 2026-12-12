-- Los estados de ejecución de las dos programaciones semanales son cerrados.
ALTER TABLE market_data_schedule
    ADD CONSTRAINT chk_market_schedule_last_status CHECK (
        last_run_status IS NULL
        OR last_run_status IN ('RUNNING', 'SUCCESS', 'PARTIAL', 'FAILED')
    );

ALTER TABLE portfolio_report_schedule
    ADD CONSTRAINT chk_report_schedule_last_status CHECK (
        last_run_status IS NULL
        OR last_run_status IN ('RUNNING', 'SUCCESS', 'PARTIAL', 'FAILED')
    );
