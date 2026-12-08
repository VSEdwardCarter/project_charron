BEGIN;

CREATE EXTENSION IF NOT EXISTS pg_trgm;

ALTER TABLE reference.company_census
    ADD CONSTRAINT company_census_pkey
        PRIMARY KEY (dot_number);

CREATE INDEX idx_company_census_legal_name
    ON reference.company_census
        USING GIN (upper(legal_name) gin_trgm_ops);

CREATE INDEX idx_company_census_dba_name
    ON reference.company_census
        USING GIN (upper(dba_name) gin_trgm_ops);

CREATE INDEX idx_company_census_geography_status
    ON reference.company_census (
                                 phy_country,
                                 phy_state,
                                 status_code
        );

COMMIT;

ANALYZE reference.company_census;