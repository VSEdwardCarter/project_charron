-- ============================================================
-- CHARRON V58
-- Geographic reference and operational location foundation
-- ============================================================

CREATE TABLE public.geographic_reference_locations (

                                                       id UUID PRIMARY KEY,

                                                       name VARCHAR(255) NOT NULL,

                                                       country_code VARCHAR(2) NOT NULL,
                                                       state_province VARCHAR(100),

                                                       latitude DOUBLE PRECISION NOT NULL,
                                                       longitude DOUBLE PRECISION NOT NULL,

                                                       source_system VARCHAR(100) NOT NULL,
                                                       source_reference VARCHAR(255) NOT NULL,

                                                       CONSTRAINT chk_geographic_reference_name
                                                           CHECK (length(btrim(name)) > 0),

                                                       CONSTRAINT chk_geographic_reference_country
                                                           CHECK (country_code ~ '^[A-Z]{2}$'),

                                                       CONSTRAINT chk_geographic_reference_latitude
                                                           CHECK (latitude BETWEEN -90 AND 90),

                                                       CONSTRAINT chk_geographic_reference_longitude
                                                           CHECK (longitude BETWEEN -180 AND 180),

                                                       CONSTRAINT chk_geographic_reference_source
                                                           CHECK (
                                                               length(btrim(source_system)) > 0
                                                                   AND length(btrim(source_reference)) > 0
                                                               ),

                                                       CONSTRAINT uq_geographic_reference_source
                                                           UNIQUE (source_system, source_reference)
);

CREATE INDEX idx_geographic_reference_country_state
    ON public.geographic_reference_locations (
                                              country_code,
                                              state_province
        );


-- ============================================================
-- Organization-owned operational locations
-- ============================================================

CREATE TABLE public.operational_locations (

                                              id UUID PRIMARY KEY,

                                              organization_id UUID NOT NULL,

                                              geographic_reference_id UUID,

                                              name VARCHAR(255) NOT NULL,
                                              location_type VARCHAR(50) NOT NULL,

                                              street_address VARCHAR(255),
                                              street_address_line_2 VARCHAR(255),

                                              city VARCHAR(150),
                                              state_province VARCHAR(100),
                                              postal_code VARCHAR(30),
                                              country_code VARCHAR(2) NOT NULL,

                                              latitude DOUBLE PRECISION NOT NULL,
                                              longitude DOUBLE PRECISION NOT NULL,

                                              coordinate_source VARCHAR(50) NOT NULL,

                                              created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                                              updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),

                                              CONSTRAINT fk_operational_location_organization
                                                  FOREIGN KEY (organization_id)
                                                      REFERENCES public.organizations (id),

                                              CONSTRAINT fk_operational_location_geographic_reference
                                                  FOREIGN KEY (geographic_reference_id)
                                                      REFERENCES public.geographic_reference_locations (id),

                                              CONSTRAINT uq_operational_location_organization_id
                                                  UNIQUE (organization_id, id),

                                              CONSTRAINT chk_operational_location_name
                                                  CHECK (length(btrim(name)) > 0),

                                              CONSTRAINT chk_operational_location_type
                                                  CHECK (
                                                      location_type IN (
                                                                        'WAREHOUSE',
                                                                        'DISTRIBUTION_CENTER',
                                                                        'RETAIL',
                                                                        'MANUFACTURING',
                                                                        'TERMINAL',
                                                                        'PORT',
                                                                        'RAIL_TERMINAL',
                                                                        'AGRICULTURAL',
                                                                        'CONSTRUCTION_SITE',
                                                                        'CUSTOMER_SITE',
                                                                        'STAGING_AREA',
                                                                        'OTHER'
                                                          )
                                                      ),

                                              CONSTRAINT chk_operational_location_country
                                                  CHECK (country_code ~ '^[A-Z]{2}$'),

                                              CONSTRAINT chk_operational_location_latitude
                                                  CHECK (latitude BETWEEN -90 AND 90),

                                              CONSTRAINT chk_operational_location_longitude
                                                  CHECK (longitude BETWEEN -180 AND 180),

                                              CONSTRAINT chk_operational_location_coordinate_source
                                                  CHECK (
                                                      coordinate_source IN (
                                                                            'USER_PROVIDED',
                                                                            'GEOCODED',
                                                                            'GPS',
                                                                            'REFERENCE',
                                                                            'SYNTHETIC'
                                                          )
                                                      ),

                                              CONSTRAINT chk_operational_location_timestamps
                                                  CHECK (updated_at >= created_at)
);

CREATE INDEX idx_operational_location_organization_type
    ON public.operational_locations (
                                     organization_id,
                                     location_type
        );

CREATE INDEX idx_operational_location_geographic_reference
    ON public.operational_locations (
                                     geographic_reference_id
        );


-- ============================================================
-- Organizational ownership immutability
-- ============================================================

CREATE TRIGGER trg_00_prevent_organization_change
    BEFORE UPDATE
    ON public.operational_locations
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

ALTER TABLE public.operational_locations
    ENABLE ROW LEVEL SECURITY;

ALTER TABLE public.operational_locations
    FORCE ROW LEVEL SECURITY;

CREATE POLICY operational_locations_tenant_isolation
    ON public.operational_locations
    AS PERMISSIVE
    FOR ALL
    TO PUBLIC
    USING (
    organization_id = public.current_organization_id()
    )
    WITH CHECK (
    organization_id = public.current_organization_id()
    );