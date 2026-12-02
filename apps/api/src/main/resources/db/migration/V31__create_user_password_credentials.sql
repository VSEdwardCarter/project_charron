-- ============================================================
-- CHARRON User Password Credentials
-- ============================================================

CREATE TABLE user_password_credentials (

                                           user_id UUID PRIMARY KEY,

                                           password_hash VARCHAR(255) NOT NULL,

                                           created_at TIMESTAMPTZ NOT NULL,

                                           updated_at TIMESTAMPTZ NOT NULL,

                                           CONSTRAINT fk_password_credentials_user
                                               FOREIGN KEY (user_id)
                                                   REFERENCES users (id),

                                           CONSTRAINT chk_password_credentials_hash
                                               CHECK (
                                                   length(btrim(password_hash)) > 0
                                                       AND password_hash = btrim(password_hash)
                                                   ),

                                           CONSTRAINT chk_password_credentials_timestamps
                                               CHECK (updated_at >= created_at)

);