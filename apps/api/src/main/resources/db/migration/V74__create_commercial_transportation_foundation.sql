-- ============================================================
-- CHARRON V74
--
-- Commercial transportation foundation
--
-- Commercial counterparties, versioned shipment agreements,
-- agreement party snapshots and compensation components.
--
-- Does not represent invoiced, collected or realized revenue.
-- ============================================================


-- ============================================================
-- Reusable commercial counterparties
-- ============================================================

CREATE TABLE public.commercial_counterparties (

                                                  id UUID PRIMARY KEY,

                                                  organization_id UUID NOT NULL,

                                                  name VARCHAR(250) NOT NULL,

                                                  reference VARCHAR(100),

                                                  country_code VARCHAR(2),

                                                  mc_number VARCHAR(20),

                                                  dot_number VARCHAR(20),

                                                  tax_identifier VARCHAR(100),

                                                  contact_name VARCHAR(200),

                                                  contact_email VARCHAR(320),

                                                  contact_phone VARCHAR(80),

                                                  billing_address VARCHAR(1000),

                                                  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

                                                  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),

                                                  CONSTRAINT fk_commercial_counterparty_organization
                                                      FOREIGN KEY (organization_id)
                                                          REFERENCES public.organizations (id),

                                                  CONSTRAINT uq_commercial_counterparty_identity
                                                      UNIQUE (organization_id, id),

                                                  CONSTRAINT uq_commercial_counterparty_reference
                                                      UNIQUE (organization_id, reference),

                                                  CONSTRAINT chk_commercial_counterparty_name
                                                      CHECK (length(btrim(name)) > 0),

                                                  CONSTRAINT chk_commercial_counterparty_reference
                                                      CHECK (
                                                          reference IS NULL
                                                              OR length(btrim(reference)) > 0
                                                          ),

                                                  CONSTRAINT chk_commercial_counterparty_country
                                                      CHECK (
                                                          country_code IS NULL
                                                              OR country_code ~ '^[A-Z]{2}$'
                                                          ),

                                                  CONSTRAINT chk_commercial_counterparty_mc
                                                      CHECK (
                                                          mc_number IS NULL
                                                              OR mc_number ~ '^[0-9]{1,20}$'
                                                          ),

                                                  CONSTRAINT chk_commercial_counterparty_dot
                                                      CHECK (
                                                          dot_number IS NULL
                                                              OR dot_number ~ '^[0-9]{1,20}$'
                                                          ),

                                                  CONSTRAINT chk_commercial_counterparty_timestamps
                                                      CHECK (updated_at >= created_at)
);

CREATE INDEX idx_commercial_counterparty_name
    ON public.commercial_counterparties (
                                         organization_id,
                                         lower(name)
        );

CREATE INDEX idx_commercial_counterparty_mc
    ON public.commercial_counterparties (
                                         organization_id,
                                         mc_number
        )
    WHERE mc_number IS NOT NULL;

CREATE INDEX idx_commercial_counterparty_dot
    ON public.commercial_counterparties (
                                         organization_id,
                                         dot_number
        )
    WHERE dot_number IS NOT NULL;


-- ============================================================
-- Versioned commercial shipment agreements
--
-- Each row represents a reviewable commercial snapshot.
-- Previous revisions are retained.
-- ============================================================

CREATE TABLE public.shipment_commercial_agreements (

                                                       id UUID PRIMARY KEY,

                                                       organization_id UUID NOT NULL,

                                                       shipment_id UUID NOT NULL,

                                                       agreement_revision BIGINT NOT NULL,

                                                       shipment_demand_revision BIGINT NOT NULL,

                                                       shipment_reference VARCHAR(100) NOT NULL,

                                                       origin_location_id UUID NOT NULL,

                                                       destination_location_id UUID NOT NULL,

                                                       available_for_pickup_at TIMESTAMPTZ NOT NULL,

                                                       delivery_window_start TIMESTAMPTZ NOT NULL,

                                                       delivery_window_end TIMESTAMPTZ NOT NULL,

                                                       shipment_demand_snapshot JSONB NOT NULL,

                                                       source_type VARCHAR(40) NOT NULL,

                                                       commercial_status VARCHAR(30) NOT NULL,

                                                       confirmation_reference VARCHAR(100),

                                                       purchase_order_reference VARCHAR(100),

                                                       confirmation_date DATE,

                                                       currency_code VARCHAR(3),

                                                       agreed_total_amount NUMERIC(19, 4),

                                                       payment_terms VARCHAR(2000),

                                                       detention_terms VARCHAR(2000),

                                                       layover_terms VARCHAR(2000),

                                                       cancellation_terms VARCHAR(2000),

                                                       commercial_notes VARCHAR(4000),

                                                       recorded_by_user_id UUID NOT NULL,

                                                       recorded_at TIMESTAMPTZ NOT NULL DEFAULT now(),

                                                       CONSTRAINT fk_commercial_agreement_shipment
                                                           FOREIGN KEY (organization_id, shipment_id)
                                                               REFERENCES public.shipments (
                                                                                            organization_id,
                                                                                            id
                                                                   ),

                                                       CONSTRAINT uq_commercial_agreement_identity
                                                           UNIQUE (organization_id, id),

                                                       CONSTRAINT uq_commercial_agreement_revision
                                                           UNIQUE (
                                                                   organization_id,
                                                                   shipment_id,
                                                                   agreement_revision
                                                               ),

                                                       CONSTRAINT uq_commercial_agreement_currency
                                                           UNIQUE (
                                                                   organization_id,
                                                                   id,
                                                                   currency_code
                                                               ),

                                                       CONSTRAINT chk_commercial_agreement_revision
                                                           CHECK (
                                                               agreement_revision >= 1
                                                                   AND shipment_demand_revision >= 0
                                                               ),

                                                       CONSTRAINT chk_commercial_agreement_reference
                                                           CHECK (length(btrim(shipment_reference)) > 0),

                                                       CONSTRAINT chk_commercial_agreement_locations
                                                           CHECK (
                                                               origin_location_id <> destination_location_id
                                                               ),

                                                       CONSTRAINT chk_commercial_agreement_schedule
                                                           CHECK (
                                                               delivery_window_end > delivery_window_start
                                                                   AND available_for_pickup_at < delivery_window_end
                                                               ),

                                                       CONSTRAINT chk_commercial_agreement_snapshot
                                                           CHECK (
                                                               jsonb_typeof(shipment_demand_snapshot) = 'object'
                                                                   AND shipment_demand_snapshot <> '{}'::JSONB
                                                               ),

                                                       CONSTRAINT chk_commercial_agreement_source
                                                           CHECK (
                                                               source_type IN (
                                                                               'RATE_CONFIRMATION',
                                                                               'DIRECT_AGREEMENT',
                                                                               'CONTRACT',
                                                                               'MANUAL',
                                                                               'OTHER'
                                                                   )
                                                               ),

                                                       CONSTRAINT chk_commercial_agreement_status
                                                           CHECK (
                                                               commercial_status IN (
                                                                                     'DRAFT',
                                                                                     'OFFERED',
                                                                                     'AGREED',
                                                                                     'VOIDED'
                                                                   )
                                                               ),

                                                       CONSTRAINT chk_commercial_agreement_currency
                                                           CHECK (
                                                               currency_code IS NULL
                                                                   OR currency_code ~ '^[A-Z]{3}$'
                                                               ),

                                                       CONSTRAINT chk_commercial_agreement_amount
                                                           CHECK (
                                                               agreed_total_amount IS NULL
                                                                   OR (
                                                                   currency_code IS NOT NULL
                                                                       AND agreed_total_amount <> 'NaN'::NUMERIC
                                                                       AND agreed_total_amount >= 0
                                                                   )
                                                               ),

                                                       CONSTRAINT chk_commercial_agreement_agreed_amount
                                                           CHECK (
                                                               commercial_status <> 'AGREED'
                                                                   OR (
                                                                   currency_code IS NOT NULL
                                                                       AND agreed_total_amount IS NOT NULL
                                                                   )
                                                               )
);

CREATE INDEX idx_commercial_agreement_organization_recorded
    ON public.shipment_commercial_agreements (
                                              organization_id,
                                              recorded_at DESC
        );

CREATE INDEX idx_commercial_agreement_lane
    ON public.shipment_commercial_agreements (
                                              organization_id,
                                              origin_location_id,
                                              destination_location_id
        );

CREATE INDEX idx_commercial_agreement_confirmation
    ON public.shipment_commercial_agreements (
                                              organization_id,
                                              confirmation_reference
        )
    WHERE confirmation_reference IS NOT NULL;


-- ============================================================
-- Agreement-specific commercial party snapshots
--
-- Reusable counterparty association is optional.
-- Historical company identity remains independently retained.
-- ============================================================

CREATE TABLE public.shipment_commercial_parties (

                                                    id UUID PRIMARY KEY,

                                                    organization_id UUID NOT NULL,

                                                    agreement_id UUID NOT NULL,

                                                    counterparty_id UUID,

                                                    party_role VARCHAR(30) NOT NULL,

                                                    party_ordinal INTEGER NOT NULL DEFAULT 1,

                                                    company_name VARCHAR(250) NOT NULL,

                                                    country_code VARCHAR(2),

                                                    mc_number VARCHAR(20),

                                                    dot_number VARCHAR(20),

                                                    contact_name VARCHAR(200),

                                                    contact_email VARCHAR(320),

                                                    contact_phone VARCHAR(80),

                                                    billing_address VARCHAR(1000),

                                                    CONSTRAINT fk_commercial_party_agreement
                                                        FOREIGN KEY (organization_id, agreement_id)
                                                            REFERENCES public.shipment_commercial_agreements (
                                                                                                              organization_id,
                                                                                                              id
                                                                ),

                                                    CONSTRAINT fk_commercial_party_counterparty
                                                        FOREIGN KEY (organization_id, counterparty_id)
                                                            REFERENCES public.commercial_counterparties (
                                                                                                         organization_id,
                                                                                                         id
                                                                ),

                                                    CONSTRAINT uq_commercial_party_role_ordinal
                                                        UNIQUE (
                                                                organization_id,
                                                                agreement_id,
                                                                party_role,
                                                                party_ordinal
                                                            ),

                                                    CONSTRAINT chk_commercial_party_role
                                                        CHECK (
                                                            party_role IN (
                                                                           'BROKER',
                                                                           'CUSTOMER',
                                                                           'CARRIER',
                                                                           'SHIPPER',
                                                                           'CONSIGNEE',
                                                                           'BILL_TO',
                                                                           'SUBCONTRACTOR',
                                                                           'OTHER'
                                                                )
                                                            ),

                                                    CONSTRAINT chk_commercial_party_ordinal
                                                        CHECK (party_ordinal > 0),

                                                    CONSTRAINT chk_commercial_party_name
                                                        CHECK (length(btrim(company_name)) > 0),

                                                    CONSTRAINT chk_commercial_party_country
                                                        CHECK (
                                                            country_code IS NULL
                                                                OR country_code ~ '^[A-Z]{2}$'
                                                            ),

                                                    CONSTRAINT chk_commercial_party_mc
                                                        CHECK (
                                                            mc_number IS NULL
                                                                OR mc_number ~ '^[0-9]{1,20}$'
                                                            ),

                                                    CONSTRAINT chk_commercial_party_dot
                                                        CHECK (
                                                            dot_number IS NULL
                                                                OR dot_number ~ '^[0-9]{1,20}$'
                                                            )
);

CREATE INDEX idx_commercial_party_counterparty
    ON public.shipment_commercial_parties (
                                           organization_id,
                                           counterparty_id
        )
    WHERE counterparty_id IS NOT NULL;


-- ============================================================
-- Agreement compensation components
--
-- Component currency must match the agreement currency.
-- Components do not imply that an agreed total is known.
-- ============================================================

CREATE TABLE public.shipment_commercial_compensation (

                                                         id UUID PRIMARY KEY,

                                                         organization_id UUID NOT NULL,

                                                         agreement_id UUID NOT NULL,

                                                         component_ordinal INTEGER NOT NULL,

                                                         component_type VARCHAR(40) NOT NULL,

                                                         description VARCHAR(500),

                                                         currency_code VARCHAR(3) NOT NULL,

                                                         amount NUMERIC(19, 4) NOT NULL,

                                                         CONSTRAINT fk_commercial_compensation_agreement
                                                             FOREIGN KEY (
                                                                          organization_id,
                                                                          agreement_id,
                                                                          currency_code
                                                                 )
                                                                 REFERENCES public.shipment_commercial_agreements (
                                                                                                                   organization_id,
                                                                                                                   id,
                                                                                                                   currency_code
                                                                     ),

                                                         CONSTRAINT uq_commercial_compensation_ordinal
                                                             UNIQUE (
                                                                     organization_id,
                                                                     agreement_id,
                                                                     component_ordinal
                                                                 ),

                                                         CONSTRAINT chk_commercial_compensation_ordinal
                                                             CHECK (component_ordinal > 0),

                                                         CONSTRAINT chk_commercial_compensation_type
                                                             CHECK (
                                                                 component_type IN (
                                                                                    'LINEHAUL',
                                                                                    'FUEL_SURCHARGE',
                                                                                    'ACCESSORIAL',
                                                                                    'ADJUSTMENT',
                                                                                    'OTHER'
                                                                     )
                                                                 ),

                                                         CONSTRAINT chk_commercial_compensation_amount
                                                             CHECK (
                                                                 amount <> 'NaN'::NUMERIC
                                                                     AND (
                                                                     component_type = 'ADJUSTMENT'
                                                                         OR amount >= 0
                                                                     )
                                                                 )
);


-- ============================================================
-- Organizational ownership immutability
-- ============================================================

CREATE TRIGGER trg_00_prevent_organization_change
    BEFORE UPDATE ON public.commercial_counterparties
    FOR EACH ROW
    WHEN (
        OLD.organization_id IS DISTINCT FROM
            NEW.organization_id
        )
EXECUTE FUNCTION
    public.prevent_organizational_ownership_change();

CREATE TRIGGER trg_00_prevent_organization_change
    BEFORE UPDATE ON public.shipment_commercial_agreements
    FOR EACH ROW
    WHEN (
        OLD.organization_id IS DISTINCT FROM
            NEW.organization_id
        )
EXECUTE FUNCTION
    public.prevent_organizational_ownership_change();

CREATE TRIGGER trg_00_prevent_organization_change
    BEFORE UPDATE ON public.shipment_commercial_parties
    FOR EACH ROW
    WHEN (
        OLD.organization_id IS DISTINCT FROM
            NEW.organization_id
        )
EXECUTE FUNCTION
    public.prevent_organizational_ownership_change();

CREATE TRIGGER trg_00_prevent_organization_change
    BEFORE UPDATE ON public.shipment_commercial_compensation
    FOR EACH ROW
    WHEN (
        OLD.organization_id IS DISTINCT FROM
            NEW.organization_id
        )
EXECUTE FUNCTION
    public.prevent_organizational_ownership_change();


-- ============================================================
-- Tenant isolation
-- ============================================================

DO $migration$

    DECLARE

        v_table TEXT;

    BEGIN

        FOREACH v_table IN ARRAY ARRAY[
            'commercial_counterparties',
            'shipment_commercial_agreements',
            'shipment_commercial_parties',
            'shipment_commercial_compensation'
            ]

            LOOP

                EXECUTE format(
                        'ALTER TABLE public.%I ENABLE ROW LEVEL SECURITY',
                        v_table
                        );

                EXECUTE format(
                        'ALTER TABLE public.%I FORCE ROW LEVEL SECURITY',
                        v_table
                        );

                EXECUTE format(
                        'CREATE POLICY %I ON public.%I
                         AS PERMISSIVE
                         FOR ALL
                         TO PUBLIC
                         USING (
                             organization_id =
                                 public.current_organization_id()
                         )
                         WITH CHECK (
                             organization_id =
                                 public.current_organization_id()
                         )',
                        v_table || '_tenant_isolation',
                        v_table
                        );

            END LOOP;

    END;

$migration$;


-- ============================================================
-- Explicit privilege boundary
-- ============================================================

REVOKE ALL ON TABLE

    public.commercial_counterparties,

    public.shipment_commercial_agreements,

    public.shipment_commercial_parties,

    public.shipment_commercial_compensation

    FROM PUBLIC;


COMMENT ON TABLE public.shipment_commercial_agreements
    IS 'Versioned commercial transportation terms, not realized revenue.';

COMMENT ON COLUMN
    public.shipment_commercial_agreements.shipment_demand_snapshot
    IS 'Structured historical shipment facts associated with the commercial revision; excludes raw source documents.';