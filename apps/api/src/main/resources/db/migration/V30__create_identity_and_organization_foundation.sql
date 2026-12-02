-- ============================================================
-- CHARRON Identity and Organization Foundation
-- ============================================================

CREATE TABLE users (

                       id UUID PRIMARY KEY,

                       email VARCHAR(254) NOT NULL,

                       display_name VARCHAR(255) NOT NULL,

                       status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',

                       created_at TIMESTAMPTZ NOT NULL,

                       updated_at TIMESTAMPTZ NOT NULL,

                       CONSTRAINT chk_user_email
                           CHECK (
                               length(btrim(email)) > 0
                                   AND email = btrim(email)
                               ),

                       CONSTRAINT chk_user_display_name
                           CHECK (length(btrim(display_name)) > 0),

                       CONSTRAINT chk_user_status
                           CHECK (
                               status IN (
                                          'ACTIVE',
                                          'SUSPENDED',
                                          'DEACTIVATED'
                                   )
                               ),

                       CONSTRAINT chk_user_timestamps
                           CHECK (updated_at >= created_at)

);


-- Prevent duplicate application identities regardless
-- of email address capitalization.

CREATE UNIQUE INDEX uq_users_email_normalized
    ON users (lower(email));


-- ============================================================
-- Organizations
-- ============================================================

CREATE TABLE organizations (

                               id UUID PRIMARY KEY,

                               name VARCHAR(255) NOT NULL,

                               status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',

                               created_at TIMESTAMPTZ NOT NULL,

                               updated_at TIMESTAMPTZ NOT NULL,

                               CONSTRAINT chk_organization_name
                                   CHECK (length(btrim(name)) > 0),

                               CONSTRAINT chk_organization_status
                                   CHECK (
                                       status IN (
                                                  'ACTIVE',
                                                  'SUSPENDED',
                                                  'DEACTIVATED'
                                           )
                                       ),

                               CONSTRAINT chk_organization_timestamps
                                   CHECK (updated_at >= created_at)

);


-- ============================================================
-- Organization Memberships
-- ============================================================

CREATE TABLE organization_memberships (

                                          id UUID PRIMARY KEY,

                                          organization_id UUID NOT NULL,

                                          user_id UUID NOT NULL,

                                          role VARCHAR(30) NOT NULL,

                                          status VARCHAR(30) NOT NULL DEFAULT 'ACTIVE',

                                          joined_at TIMESTAMPTZ NOT NULL,

                                          updated_at TIMESTAMPTZ NOT NULL,

                                          CONSTRAINT fk_membership_organization
                                              FOREIGN KEY (organization_id)
                                                  REFERENCES organizations (id),

                                          CONSTRAINT fk_membership_user
                                              FOREIGN KEY (user_id)
                                                  REFERENCES users (id),

                                          CONSTRAINT uq_organization_membership
                                              UNIQUE (organization_id, user_id),

                                          CONSTRAINT chk_membership_role
                                              CHECK (
                                                  role IN (
                                                           'OWNER',
                                                           'ADMIN',
                                                           'OPERATOR',
                                                           'VIEWER'
                                                      )
                                                  ),

                                          CONSTRAINT chk_membership_status
                                              CHECK (
                                                  status IN (
                                                             'ACTIVE',
                                                             'SUSPENDED',
                                                             'REVOKED'
                                                      )
                                                  ),

                                          CONSTRAINT chk_membership_timestamps
                                              CHECK (updated_at >= joined_at)

);


-- Support retrieval of organizational memberships
-- associated with an individual user.

CREATE INDEX idx_organization_memberships_user
    ON organization_memberships (user_id);