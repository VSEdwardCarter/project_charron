-- ============================================================
-- CHARRON Authentication Session Registry
-- ============================================================

CREATE TABLE public.authentication_sessions (

                                                id UUID PRIMARY KEY DEFAULT gen_random_uuid(),

                                                user_id UUID NOT NULL
                                                    REFERENCES public.users (id),

                                                authenticated_at TIMESTAMPTZ NOT NULL,

                                                last_activity_at TIMESTAMPTZ NOT NULL,

                                                expires_at TIMESTAMPTZ NOT NULL,

                                                invalidated_at TIMESTAMPTZ,

                                                invalidation_reason VARCHAR(30),

                                                CONSTRAINT chk_authentication_session_activity
                                                    CHECK (
                                                        last_activity_at >= authenticated_at
                                                        ),

                                                CONSTRAINT chk_authentication_session_expiration
                                                    CHECK (
                                                        expires_at =
                                                        last_activity_at + INTERVAL '30 minutes'
                                                        ),

                                                CONSTRAINT chk_authentication_session_invalidation
                                                    CHECK (

                                                        (
                                                            invalidated_at IS NULL
                                                                AND invalidation_reason IS NULL
                                                            )

                                                            OR

                                                        (
                                                            invalidated_at IS NOT NULL
                                                                AND invalidation_reason IS NOT NULL
                                                                AND invalidated_at >= last_activity_at
                                                            )
                                                        ),

                                                CONSTRAINT chk_authentication_session_invalidation_reason
                                                    CHECK (
                                                        invalidation_reason IS NULL
                                                            OR invalidation_reason IN (
                                                                                       'LOGOUT',
                                                                                       'EXPIRED',
                                                                                       'ACCOUNT_REVOKED',
                                                                                       'AUTHENTICATION_REPLACED',
                                                                                       'ADMINISTRATIVE'
                                                            )
                                                        )
);

-- ============================================================
-- Indexes
-- ============================================================

CREATE INDEX idx_authentication_sessions_user
    ON public.authentication_sessions (
                                       user_id,
                                       authenticated_at DESC
        );

CREATE INDEX idx_authentication_sessions_expiration
    ON public.authentication_sessions (
                                       expires_at
        )
    WHERE invalidated_at IS NULL;

-- ============================================================
-- Protect authentication-session integrity.
-- ============================================================

CREATE FUNCTION public.enforce_authentication_session_lifecycle()
    RETURNS TRIGGER
    LANGUAGE plpgsql
    SECURITY INVOKER
    SET search_path = pg_catalog, pg_temp
AS $$
BEGIN

    IF TG_OP = 'INSERT' THEN

        IF NEW.invalidated_at IS NOT NULL
            OR NEW.invalidation_reason IS NOT NULL THEN

            RAISE EXCEPTION
                'Authentication sessions must begin active'
                USING ERRCODE = '23514';

        END IF;

        IF NEW.authenticated_at
            IS DISTINCT FROM NEW.last_activity_at THEN

            RAISE EXCEPTION
                'Initial authentication activity must match creation'
                USING ERRCODE = '23514';

        END IF;

        RETURN NEW;

    END IF;

    -- Authentication identity is immutable.

    IF NEW.id IS DISTINCT FROM OLD.id
        OR NEW.user_id IS DISTINCT FROM OLD.user_id
        OR NEW.authenticated_at
           IS DISTINCT FROM OLD.authenticated_at THEN

        RAISE EXCEPTION
            'Authentication session identity is immutable'
            USING ERRCODE = '23514';

    END IF;

    -- Invalidated sessions cannot be modified or reactivated.

    IF OLD.invalidated_at IS NOT NULL THEN

        IF NEW IS DISTINCT FROM OLD THEN

            RAISE EXCEPTION
                'Invalidated authentication session is immutable'
                USING ERRCODE = '23514';

        END IF;

        RETURN NEW;

    END IF;

    -- Activity and expiration cannot move backward.

    IF NEW.last_activity_at < OLD.last_activity_at
        OR NEW.expires_at < OLD.expires_at THEN

        RAISE EXCEPTION
            'Authentication session timestamps cannot move backward'
            USING ERRCODE = '23514';

    END IF;

    -- An expired session cannot be extended.

    IF NEW.last_activity_at > OLD.last_activity_at
        AND OLD.expires_at <= clock_timestamp() THEN

        RAISE EXCEPTION
            'Expired authentication session cannot be extended'
            USING ERRCODE = '23514';

    END IF;

    -- Invalidation cannot simultaneously extend activity.

    IF NEW.invalidated_at IS NOT NULL
        AND (
           NEW.last_activity_at
               IS DISTINCT FROM OLD.last_activity_at
               OR NEW.expires_at
               IS DISTINCT FROM OLD.expires_at
           ) THEN

        RAISE EXCEPTION
            'Authentication invalidation cannot extend activity'
            USING ERRCODE = '23514';

    END IF;

    RETURN NEW;

END;
$$;

CREATE TRIGGER trg_authentication_session_lifecycle
    BEFORE INSERT OR UPDATE
    ON public.authentication_sessions
    FOR EACH ROW
EXECUTE FUNCTION
    public.enforce_authentication_session_lifecycle();

-- ============================================================
-- Register a successfully authenticated individual.
-- ============================================================

CREATE FUNCTION public.create_authentication_session(
    p_user_id UUID
)
    RETURNS UUID
    LANGUAGE plpgsql
    SECURITY DEFINER
    SET search_path = pg_catalog, pg_temp
AS $$
DECLARE

    v_now TIMESTAMPTZ;
    v_session_id UUID;

BEGIN

    IF p_user_id IS NULL THEN

        RAISE EXCEPTION
            'Authentication requires an individual identity'
            USING ERRCODE = '22023';

    END IF;

    IF NOT EXISTS (
        SELECT 1
        FROM public.users
        WHERE id = p_user_id
          AND status = 'ACTIVE'
    ) THEN

        RAISE EXCEPTION
            'Active individual identity required'
            USING ERRCODE = '42501';

    END IF;

    v_now := clock_timestamp();

    INSERT INTO public.authentication_sessions (
        user_id,
        authenticated_at,
        last_activity_at,
        expires_at
    )
    VALUES (
               p_user_id,
               v_now,
               v_now,
               v_now + INTERVAL '30 minutes'
           )
    RETURNING id
        INTO v_session_id;

    RETURN v_session_id;

END;
$$;

-- ============================================================
-- Validate an authentication binding without extending it.
-- ============================================================

CREATE FUNCTION public.validate_authentication_session(
    p_user_id UUID,
    p_session_id UUID
)
    RETURNS BOOLEAN
    LANGUAGE sql
    VOLATILE
    SECURITY DEFINER
    SET search_path = pg_catalog, pg_temp
AS $$

SELECT EXISTS (

    SELECT 1

    FROM public.authentication_sessions session

             JOIN public.users individual
                  ON individual.id = session.user_id

    WHERE session.id = p_session_id
      AND session.user_id = p_user_id
      AND session.invalidated_at IS NULL
      AND session.expires_at > clock_timestamp()
      AND individual.status = 'ACTIVE'

);

$$;

-- ============================================================
-- Record authenticated activity.
--
-- Serialize activity updates against invalidation.
-- ============================================================

CREATE FUNCTION public.touch_authentication_session(
    p_user_id UUID,
    p_session_id UUID
)
    RETURNS BOOLEAN
    LANGUAGE plpgsql
    SECURITY DEFINER
    SET search_path = pg_catalog, pg_temp
AS $$
DECLARE

    v_session public.authentication_sessions%ROWTYPE;
    v_now TIMESTAMPTZ;

BEGIN

    SELECT *
    INTO v_session
    FROM public.authentication_sessions
    WHERE id = p_session_id
      AND user_id = p_user_id
        FOR UPDATE;

    IF NOT FOUND THEN
        RETURN FALSE;
    END IF;

    v_now := clock_timestamp();

    IF v_session.invalidated_at IS NOT NULL
        OR v_session.expires_at <= v_now THEN

        RETURN FALSE;

    END IF;

    IF NOT EXISTS (
        SELECT 1
        FROM public.users
        WHERE id = p_user_id
          AND status = 'ACTIVE'
    ) THEN

        RETURN FALSE;

    END IF;

    v_now := GREATEST(
            v_now,
            v_session.last_activity_at
             );

    UPDATE public.authentication_sessions
    SET last_activity_at = v_now,
        expires_at = v_now + INTERVAL '30 minutes'
    WHERE id = p_session_id;

    RETURN TRUE;

END;
$$;

-- ============================================================
-- Invalidate an authentication session.
--
-- Invalidation is permanent and idempotent.
-- ============================================================

CREATE FUNCTION public.invalidate_authentication_session(
    p_user_id UUID,
    p_session_id UUID,
    p_reason VARCHAR
)
    RETURNS BOOLEAN
    LANGUAGE plpgsql
    SECURITY DEFINER
    SET search_path = pg_catalog, pg_temp
AS $$
DECLARE

    v_session public.authentication_sessions%ROWTYPE;
    v_now TIMESTAMPTZ;

BEGIN

    IF p_reason IS NULL
        OR p_reason NOT IN (
                            'LOGOUT',
                            'EXPIRED',
                            'ACCOUNT_REVOKED',
                            'AUTHENTICATION_REPLACED',
                            'ADMINISTRATIVE'
            ) THEN

        RAISE EXCEPTION
            'Invalid authentication invalidation reason'
            USING ERRCODE = '22023';

    END IF;

    SELECT *
    INTO v_session
    FROM public.authentication_sessions
    WHERE id = p_session_id
      AND user_id = p_user_id
        FOR UPDATE;

    IF NOT FOUND THEN
        RETURN FALSE;
    END IF;

    IF v_session.invalidated_at IS NOT NULL THEN
        RETURN TRUE;
    END IF;

    v_now := GREATEST(
            clock_timestamp(),
            v_session.last_activity_at
             );

    UPDATE public.authentication_sessions
    SET invalidated_at = v_now,
        invalidation_reason = p_reason
    WHERE id = p_session_id;

    RETURN TRUE;

END;
$$;

-- ============================================================
-- Restrict access until explicit security provisioning.
-- ============================================================

REVOKE ALL
    ON TABLE public.authentication_sessions
    FROM PUBLIC;

REVOKE ALL ON FUNCTION
    public.enforce_authentication_session_lifecycle(),
    public.create_authentication_session(UUID),
    public.validate_authentication_session(UUID, UUID),
    public.touch_authentication_session(UUID, UUID),
    public.invalidate_authentication_session(UUID, UUID, VARCHAR)
    FROM PUBLIC;