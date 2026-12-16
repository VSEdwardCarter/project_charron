-- ============================================================
-- CHARRON V64
-- Cargo packaging and handling characteristics
--
-- V63 was applied without SQL statements.
-- Preserve V63 to maintain Flyway migration history.
-- ============================================================

ALTER TABLE public.cargo

    ADD COLUMN packaging_type VARCHAR(30)
        NOT NULL DEFAULT 'UNKNOWN',

    ADD COLUMN packaging_enclosed BOOLEAN,

    ADD COLUMN packaging_palletized BOOLEAN,

    ADD COLUMN stackable BOOLEAN,

    ADD COLUMN max_supported_weight_grams BIGINT,

    ADD COLUMN floor_placement_required BOOLEAN,

    ADD COLUMN orientation_policy VARCHAR(30)
        NOT NULL DEFAULT 'UNKNOWN';


-- ============================================================
-- Packaging classification
-- ============================================================

ALTER TABLE public.cargo

    ADD CONSTRAINT chk_cargo_packaging_type
        CHECK (
            packaging_type IN (
                               'UNKNOWN',
                               'UNPACKAGED',
                               'PALLETIZED',
                               'CRATED',
                               'CARTON',
                               'CONTAINERIZED',
                               'DRUM',
                               'BAGGED',
                               'OTHER'
                )
            );


-- ============================================================
-- Handling constraints
-- ============================================================

ALTER TABLE public.cargo

    ADD CONSTRAINT chk_cargo_supported_weight
        CHECK (
            max_supported_weight_grams IS NULL
                OR max_supported_weight_grams >= 0
            ),

    ADD CONSTRAINT chk_cargo_stackability_capacity
        CHECK (
            max_supported_weight_grams IS NULL
                OR max_supported_weight_grams = 0
                OR stackable IS TRUE
            ),

    ADD CONSTRAINT chk_cargo_orientation_policy
        CHECK (
            orientation_policy IN (
                                   'UNKNOWN',
                                   'FIXED_UPRIGHT',
                                   'ROTATABLE_UPRIGHT'
                )
            );