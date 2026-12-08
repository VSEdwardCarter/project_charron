-- ============================================================
-- CHARRON Organization Business Profiles
-- ============================================================

CREATE TABLE organization_profiles (

                                       organization_id UUID PRIMARY KEY,

                                       legal_name VARCHAR(255) NOT NULL,

                                       dba_name VARCHAR(255),

                                       business_structure VARCHAR(50),

                                       country_code VARCHAR(2) NOT NULL,

                                       street_address VARCHAR(255),

                                       street_address_line_2 VARCHAR(255),

                                       city VARCHAR(120),

                                       state_province VARCHAR(120),

                                       postal_code VARCHAR(30),

                                       business_phone VARCHAR(50),

                                       business_email VARCHAR(254),

                                       website VARCHAR(2048),

                                       created_at TIMESTAMPTZ NOT NULL,

                                       updated_at TIMESTAMPTZ NOT NULL,

                                       CONSTRAINT fk_organization_profile_organization
                                           FOREIGN KEY (organization_id)
                                               REFERENCES organizations (id),

                                       CONSTRAINT chk_organization_profile_legal_name
                                           CHECK (length(btrim(legal_name)) > 0),

                                       CONSTRAINT chk_organization_profile_country
                                           CHECK (country_code ~ '^[A-Z]{2}$'),

                                       CONSTRAINT chk_organization_profile_business_structure
                                           CHECK (
                                               business_structure IS NULL
                                                   OR length(btrim(business_structure)) > 0
                                               ),

                                       CONSTRAINT chk_organization_profile_timestamps
                                           CHECK (updated_at >= created_at)

);


-- ============================================================
-- Organization External Registrations
-- ============================================================

CREATE TABLE organization_registrations (

                                            id UUID PRIMARY KEY,

                                            organization_id UUID NOT NULL,

                                            registration_type VARCHAR(50) NOT NULL,

                                            registration_value VARCHAR(255) NOT NULL,

                                            source VARCHAR(50) NOT NULL,

                                            created_at TIMESTAMPTZ NOT NULL,

                                            updated_at TIMESTAMPTZ NOT NULL,

                                            CONSTRAINT fk_organization_registration_organization
                                                FOREIGN KEY (organization_id)
                                                    REFERENCES organizations (id),

                                            CONSTRAINT uq_organization_registration
                                                UNIQUE (
                                                        organization_id,
                                                        registration_type,
                                                        registration_value
                                                    ),

                                            CONSTRAINT chk_organization_registration_type
                                                CHECK (
                                                    length(btrim(registration_type)) > 0
                                                        AND registration_type = upper(btrim(registration_type))
                                                    ),

                                            CONSTRAINT chk_organization_registration_value
                                                CHECK (
                                                    length(btrim(registration_value)) > 0
                                                        AND registration_value = btrim(registration_value)
                                                    ),

                                            CONSTRAINT chk_organization_registration_source
                                                CHECK (
                                                    length(btrim(source)) > 0
                                                        AND source = upper(btrim(source))
                                                    ),

                                            CONSTRAINT chk_organization_registration_timestamps
                                                CHECK (updated_at >= created_at)

);