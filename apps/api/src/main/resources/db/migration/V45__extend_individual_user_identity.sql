-- ============================================================
-- CHARRON Individual User Identity
-- ============================================================

ALTER TABLE public.users

    ADD COLUMN username VARCHAR(64),

    ADD COLUMN first_name VARCHAR(100),

    ADD COLUMN last_name VARCHAR(100),

    ADD COLUMN email_verified_at TIMESTAMPTZ;


-- Usernames are normalized to lowercase.
-- Exclude @ to distinguish usernames from email addresses.

ALTER TABLE public.users

    ADD CONSTRAINT chk_user_username
        CHECK (
            username IS NULL
                OR username ~ '^[a-z0-9][a-z0-9._-]{2,63}$'
            ),

    ADD CONSTRAINT chk_user_first_name
        CHECK (
            first_name IS NULL
                OR (
                length(btrim(first_name)) > 0
                    AND first_name = btrim(first_name)
                )
            ),

    ADD CONSTRAINT chk_user_last_name
        CHECK (
            last_name IS NULL
                OR (
                length(btrim(last_name)) > 0
                    AND last_name = btrim(last_name)
                )
            );


-- Existing identities may not yet have usernames.

CREATE UNIQUE INDEX uq_users_username_normalized

    ON public.users (lower(username))

    WHERE username IS NOT NULL;