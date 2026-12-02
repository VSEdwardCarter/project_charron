-- ============================================================
-- CHARRON External Authentication Identities
-- ============================================================

CREATE TABLE user_external_identities (

                                          id UUID PRIMARY KEY,

                                          user_id UUID NOT NULL,

                                          issuer VARCHAR(512) NOT NULL,

                                          subject VARCHAR(255) NOT NULL,

                                          created_at TIMESTAMPTZ NOT NULL,

                                          last_authenticated_at TIMESTAMPTZ,

                                          CONSTRAINT fk_external_identity_user
                                              FOREIGN KEY (user_id)
                                                  REFERENCES users (id),

                                          CONSTRAINT uq_external_identity_issuer_subject
                                              UNIQUE (issuer, subject),

                                          CONSTRAINT chk_external_identity_issuer
                                              CHECK (
                                                  length(btrim(issuer)) > 0
                                                      AND issuer = btrim(issuer)
                                                  ),

                                          CONSTRAINT chk_external_identity_subject
                                              CHECK (
                                                  length(btrim(subject)) > 0
                                                      AND subject = btrim(subject)
                                                  ),

                                          CONSTRAINT chk_external_identity_timestamps
                                              CHECK (
                                                  last_authenticated_at IS NULL
                                                      OR last_authenticated_at >= created_at
                                                  )

);


-- Support retrieval of authentication identities
-- associated with a CHARRON user.

CREATE INDEX idx_user_external_identities_user
    ON user_external_identities (user_id);