-- Refuerza los invariantes del ciclo de vida de los informes.

-- Un informe listo siempre tiene sus dos artefactos y la fecha de generación.
ALTER TABLE portfolio_report
    ADD CONSTRAINT chk_portfolio_report_ready_artifacts CHECK (
        status <> 'READY'
        OR (image_data IS NOT NULL
            AND pdf_data IS NOT NULL
            AND image_size > 0
            AND pdf_size > 0
            AND generated_at IS NOT NULL)
    );

-- Un informe en generación no puede tener artefactos ni haber iniciado la entrega.
ALTER TABLE portfolio_report
    ADD CONSTRAINT chk_portfolio_report_generating_is_empty CHECK (
        status <> 'GENERATING'
        OR (image_size = 0
            AND pdf_size = 0
            AND generated_at IS NULL
            AND delivery_status = 'NOT_CONFIGURED')
    );

-- Solo se registran entregas sobre informes listos.
ALTER TABLE portfolio_report
    ADD CONSTRAINT chk_portfolio_report_delivery_requires_ready CHECK (
        status = 'READY' OR delivery_status = 'NOT_CONFIGURED'
    );

-- Un informe fallido explica siempre el motivo y nunca figura como enviado.
ALTER TABLE portfolio_report
    ADD CONSTRAINT chk_portfolio_report_failed_explained CHECK (
        status <> 'FAILED' OR (error_message IS NOT NULL AND delivery_status = 'NOT_CONFIGURED')
    );
