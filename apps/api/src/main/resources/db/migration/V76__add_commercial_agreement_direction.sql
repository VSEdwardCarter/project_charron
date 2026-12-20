-- ============================================================
-- CHARRON V76
--
-- Distinguish incoming and outgoing commercial compensation.
--
-- Agreement direction describes an expected commercial
-- obligation, not a realized financial transaction.
-- ============================================================

ALTER TABLE public.shipment_commercial_agreements

    ADD COLUMN compensation_direction VARCHAR(30)

        NOT NULL DEFAULT 'UNDETERMINED';


ALTER TABLE public.shipment_commercial_agreements

    ADD CONSTRAINT chk_commercial_agreement_direction

        CHECK (

            compensation_direction IN (

                                       'RECEIVABLE',

                                       'PAYABLE',

                                       'UNDETERMINED'
                )
            );


ALTER TABLE public.shipment_commercial_agreements

    ADD CONSTRAINT chk_commercial_agreement_agreed_direction

        CHECK (

            commercial_status <> 'AGREED'

                OR compensation_direction <> 'UNDETERMINED'
            );


COMMENT ON COLUMN
    public.shipment_commercial_agreements.compensation_direction

    IS 'Expected compensation direction from the owning organization perspective; does not establish realized revenue or expense.';