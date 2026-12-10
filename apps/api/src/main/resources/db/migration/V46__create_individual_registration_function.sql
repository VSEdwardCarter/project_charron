-- ============================================================
-- CHARRON Individual Account Registration
-- ============================================================
-- Atomically creates an individual identity and its native
-- password credential.
--
-- No organizational membership or operational access is
-- established by this function.
-- ============================================================

CREATE FUNCTION public.register_individual_account(
    p_first_name TEXT,
    p_last_name TEXT,
    p_email TEXT,
    p_username TEXT,
    p_password_hash TEXT
)
    RETURNS UUID
    LANGUAGE plpgsql
    SECURITY DEFINER
    SET search_path = pg_catalog, pg_temp
AS $$
DECLARE

    v_user_id UUID := gen_random_uuid();

    v_timestamp TIMESTAMPTZ := CURRENT_TIMESTAMP;

    v_first_name TEXT := btrim(p_first_name);

    v_last_name TEXT := btrim(p_last_name);

    v_email TEXT := lower(btrim(p_email));

    v_username TEXT := lower(btrim(p_username));

BEGIN

    -- Validate individual identity attributes.

    IF v_first_name IS NULL
        OR length(v_first_name) NOT BETWEEN 1 AND 100 THEN

        RAISE EXCEPTION 'Invalid first name'
            USING ERRCODE = '22023';

    END IF;


    IF v_last_name IS NULL
        OR length(v_last_name) NOT BETWEEN 1 AND 100 THEN

        RAISE EXCEPTION 'Invalid last name'
            USING ERRCODE = '22023';

    END IF;


    IF v_email IS NULL
        OR length(v_email) > 254
        OR v_email !~ '^[^@[:space:]]+@[^@[:space:]]+$' THEN

        RAISE EXCEPTION 'Invalid email address'
            USING ERRCODE = '22023';

    END IF;


    IF v_username IS NULL
        OR v_username !~ '^[a-z0-9][a-z0-9._-]{2,63}$' THEN

        RAISE EXCEPTION 'Invalid username'
            USING ERRCODE = '22023';

    END IF;


    -- Accept only encoded Argon2id credentials.
    -- Password encoding remains an application responsibility.

    IF p_password_hash IS NULL
        OR length(p_password_hash) > 255
        OR p_password_hash <> btrim(p_password_hash)
        OR p_password_hash NOT LIKE '{argon2id}$argon2id$%' THEN

        RAISE EXCEPTION 'Invalid encoded password'
            USING ERRCODE = '22023';

    END IF;


    -- Create the individual identity.

    INSERT INTO public.users (
        id,
        email,
        display_name,
        status,
        created_at,
        updated_at,
        username,
        first_name,
        last_name,
        email_verified_at
    )
    VALUES (
               v_user_id,
               v_email,
               v_first_name || ' ' || v_last_name,
               'ACTIVE',
               v_timestamp,
               v_timestamp,
               v_username,
               v_first_name,
               v_last_name,
               NULL
           );


    -- Establish the native authentication credential.

    INSERT INTO public.user_password_credentials (
        user_id,
        password_hash,
        created_at,
        updated_at
    )
    VALUES (
               v_user_id,
               p_password_hash,
               v_timestamp,
               v_timestamp
           );


    RETURN v_user_id;

END;
$$;


-- Prevent unrestricted function execution.

REVOKE ALL
    ON FUNCTION public.register_individual_account(
    TEXT,
    TEXT,
    TEXT,
    TEXT,
    TEXT
    )
    FROM PUBLIC;