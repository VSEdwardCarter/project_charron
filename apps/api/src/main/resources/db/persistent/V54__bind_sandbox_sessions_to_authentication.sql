-- ============================================================
-- CHARRON Sandbox Authentication Binding
-- ============================================================

-- ============================================================
-- Validate and lock the originating authentication session.
--
-- The lock remains held until transaction completion.
-- ============================================================

CREATE FUNCTION public.lock_valid_authentication_session(
    p_user_id UUID,
    p_authentication_session_binding UUID
)
    RETURNS BOOLEAN
    LANGUAGE plpgsql
    VOLATILE
    SECURITY DEFINER
    SET search_path = pg_catalog, pg_temp
AS $$
DECLARE

    v_session public.authentication_sessions%ROWTYPE;

BEGIN

    SELECT *
    INTO v_session
    FROM public.authentication_sessions
    WHERE id = p_authentication_session_binding
      AND user_id = p_user_id
        FOR UPDATE;

    IF NOT FOUND THEN
        RETURN FALSE;
    END IF;

    IF v_session.invalidated_at IS NOT NULL
        OR v_session.expires_at <= clock_timestamp() THEN

        RETURN FALSE;

    END IF;

    RETURN EXISTS (
        SELECT 1
        FROM public.users
        WHERE id = p_user_id
          AND status = 'ACTIVE'
    );

END;
$$;

REVOKE ALL ON FUNCTION
    public.lock_valid_authentication_session(UUID, UUID)
    FROM PUBLIC;

-- ============================================================
-- Reserve an authenticated sandbox session.
-- ============================================================

CREATE OR REPLACE FUNCTION public.reserve_sandbox_session(
    p_user_id UUID,
    p_authentication_session_binding UUID
)
    RETURNS public.sandbox_sessions
    LANGUAGE plpgsql
    SECURITY DEFINER
    SET search_path = pg_catalog, pg_temp
AS $$
DECLARE

    v_now TIMESTAMPTZ;
    v_expires_at TIMESTAMPTZ;
    v_session public.sandbox_sessions%ROWTYPE;

BEGIN

    IF p_user_id IS NULL
        OR p_authentication_session_binding IS NULL THEN

        RAISE EXCEPTION
            'Sandbox reservation requires authenticated identity'
            USING ERRCODE = '22023';

    END IF;

    -- Authentication must be locked before acquiring
    -- reservation or sandbox session locks.

    IF NOT public.lock_valid_authentication_session(
            p_user_id,
            p_authentication_session_binding
           ) THEN

        RAISE EXCEPTION
            'Valid authentication session required'
            USING ERRCODE = '42501';

    END IF;

    PERFORM pg_advisory_xact_lock(
            hashtextextended(
                    'charron:sandbox:reservation:' || p_user_id::TEXT,
                    0
            )
            );

    SELECT *
    INTO v_session
    FROM public.sandbox_sessions
    WHERE user_id = p_user_id
      AND status <> 'TERMINATED'
        FOR UPDATE;

    -- Revalidate after potentially waiting for locks.

    IF NOT public.validate_authentication_session(
            p_user_id,
            p_authentication_session_binding
           ) THEN

        RAISE EXCEPTION
            'Authentication session is no longer valid'
            USING ERRCODE = '42501';

    END IF;

    v_now := clock_timestamp();

    IF v_session.id IS NOT NULL THEN

        IF v_session.authentication_session_binding
               = p_authentication_session_binding
            AND v_session.status IN ('PROVISIONING', 'ACTIVE')
            AND v_session.expires_at > v_now THEN

            RETURN v_session;

        END IF;

        RAISE EXCEPTION
            'An outstanding sandbox session already exists'
            USING ERRCODE = '55000';

    END IF;

    v_expires_at := (
                        date_trunc('day', v_now AT TIME ZONE 'UTC')
                            + INTERVAL '1 day'
                        ) AT TIME ZONE 'UTC';

    INSERT INTO public.sandbox_sessions (
        id,
        user_id,
        authentication_session_binding,
        synthetic_user_id,
        synthetic_organization_id,
        synthetic_membership_id,
        status,
        created_at,
        expires_at,
        updated_at
    )
    VALUES (
               gen_random_uuid(),
               p_user_id,
               p_authentication_session_binding,
               gen_random_uuid(),
               gen_random_uuid(),
               gen_random_uuid(),
               'PROVISIONING',
               v_now,
               v_expires_at,
               v_now
           )
    RETURNING *
        INTO v_session;

    RETURN v_session;

END;
$$;

-- ============================================================
-- Resolve an authorized active sandbox session.
-- ============================================================

CREATE OR REPLACE FUNCTION public.resolve_sandbox_session(
    p_user_id UUID,
    p_authentication_session_binding UUID,
    p_session_id UUID
)
    RETURNS SETOF public.sandbox_sessions
    LANGUAGE sql
    VOLATILE
    SECURITY DEFINER
    SET search_path = pg_catalog, pg_temp
AS $$

SELECT session.*
FROM public.sandbox_sessions session

WHERE session.id = p_session_id
  AND session.user_id = p_user_id
  AND session.authentication_session_binding
    = p_authentication_session_binding
  AND session.status = 'ACTIVE'
  AND session.expires_at > clock_timestamp()

  AND public.validate_authentication_session(
        session.user_id,
        session.authentication_session_binding
      );

$$;

-- ============================================================
-- Activate a successfully provisioned sandbox session.
-- ============================================================

CREATE OR REPLACE FUNCTION public.activate_sandbox_session(
    p_session_id UUID
)
    RETURNS BOOLEAN
    LANGUAGE plpgsql
    SECURITY DEFINER
    SET search_path = pg_catalog, pg_temp
AS $$
DECLARE

    v_user_id UUID;
    v_authentication_session_binding UUID;
    v_session public.sandbox_sessions%ROWTYPE;
    v_now TIMESTAMPTZ;

BEGIN

    -- Resolve immutable identifiers without locking
    -- the sandbox session first.

    SELECT
        user_id,
        authentication_session_binding
    INTO
        v_user_id,
        v_authentication_session_binding
    FROM public.sandbox_sessions
    WHERE id = p_session_id;

    IF NOT FOUND THEN
        RETURN FALSE;
    END IF;

    IF NOT public.lock_valid_authentication_session(
            v_user_id,
            v_authentication_session_binding
           ) THEN

        RETURN FALSE;

    END IF;

    -- Authentication lock is already held.

    SELECT *
    INTO v_session
    FROM public.sandbox_sessions
    WHERE id = p_session_id
        FOR UPDATE;

    IF NOT FOUND THEN
        RETURN FALSE;
    END IF;

    IF NOT public.validate_authentication_session(
            v_session.user_id,
            v_session.authentication_session_binding
           ) THEN

        RETURN FALSE;

    END IF;

    v_now := clock_timestamp();

    IF v_session.expires_at <= v_now THEN
        RETURN FALSE;
    END IF;

    IF v_session.status = 'ACTIVE' THEN
        RETURN TRUE;
    END IF;

    IF v_session.status <> 'PROVISIONING' THEN
        RETURN FALSE;
    END IF;

    UPDATE public.sandbox_sessions
    SET status = 'ACTIVE',
        activated_at = v_now,
        updated_at = v_now
    WHERE id = p_session_id;

    RETURN TRUE;

END;
$$;

-- ============================================================
-- Propagate authentication invalidation to sandbox sessions.
--
-- Authentication invalidation and sandbox termination requests
-- commit or roll back together.
-- ============================================================

CREATE FUNCTION public.propagate_authentication_invalidation()
    RETURNS TRIGGER
    LANGUAGE plpgsql
    SECURITY DEFINER
    SET search_path = pg_catalog, pg_temp
AS $$
BEGIN

    IF OLD.invalidated_at IS NULL
        AND NEW.invalidated_at IS NOT NULL THEN

        PERFORM public.terminate_sandboxes_for_authentication_session(
                NEW.id
                );

    END IF;

    RETURN NEW;

END;
$$;

CREATE TRIGGER trg_propagate_authentication_invalidation
    AFTER UPDATE OF invalidated_at
    ON public.authentication_sessions
    FOR EACH ROW
EXECUTE FUNCTION
    public.propagate_authentication_invalidation();

REVOKE ALL ON FUNCTION
    public.propagate_authentication_invalidation()
    FROM PUBLIC;

-- ============================================================
-- Expire sandbox sessions.
--
-- Authentication expiration is processed under the same
-- authentication record lock used by activity updates.
-- ============================================================

CREATE OR REPLACE FUNCTION public.expire_sandbox_sessions()
    RETURNS INTEGER
    LANGUAGE plpgsql
    SECURITY DEFINER
    SET search_path = pg_catalog, pg_temp
AS $$
DECLARE

    v_authentication public.authentication_sessions%ROWTYPE;
    v_now TIMESTAMPTZ;
    v_reason VARCHAR(30);
    v_count INTEGER := 0;
    v_affected INTEGER;

BEGIN

    -- Process expired authentication sessions associated with
    -- outstanding sandbox workspaces.
    --
    -- Skip authentication records currently being modified.
    -- They remain eligible during subsequent recovery runs.

    FOR v_authentication IN

        SELECT authentication.*
        FROM public.authentication_sessions authentication

        WHERE authentication.invalidated_at IS NULL

          AND (
            authentication.expires_at <= clock_timestamp()

                OR NOT EXISTS (
                SELECT 1
                FROM public.users individual
                WHERE individual.id = authentication.user_id
                  AND individual.status = 'ACTIVE'
            )
            )

          AND EXISTS (
            SELECT 1
            FROM public.sandbox_sessions session
            WHERE session.authentication_session_binding
                = authentication.id
              AND session.status IN (
                                     'PROVISIONING',
                                     'ACTIVE'
                )
        )

        ORDER BY authentication.id
            FOR UPDATE OF authentication SKIP LOCKED

        LOOP

            v_now := clock_timestamp();
            v_reason := NULL;

            IF NOT EXISTS (
                SELECT 1
                FROM public.users
                WHERE id = v_authentication.user_id
                  AND status = 'ACTIVE'
            ) THEN

                v_reason := 'ACCOUNT_REVOKED';

            ELSIF v_authentication.expires_at <= v_now THEN

                v_reason := 'EXPIRED';

            END IF;

            IF v_reason IS NOT NULL THEN

                SELECT COUNT(*)::INTEGER
                INTO v_affected
                FROM public.sandbox_sessions
                WHERE authentication_session_binding
                    = v_authentication.id
                  AND status IN ('PROVISIONING', 'ACTIVE');

                -- The invalidation trigger transitions associated
                -- sandbox sessions to TERMINATING.

                UPDATE public.authentication_sessions
                SET invalidated_at = GREATEST(
                        v_now,
                        last_activity_at
                                     ),
                    invalidation_reason = v_reason
                WHERE id = v_authentication.id
                  AND invalidated_at IS NULL;

                v_count := v_count + v_affected;

            END IF;

        END LOOP;

    -- Process absolute workspace expiration and legacy
    -- sessions without a valid authentication binding.

    v_now := clock_timestamp();

    UPDATE public.sandbox_sessions session

    SET status = 'TERMINATING',

        termination_requested_at =
            GREATEST(v_now, session.updated_at),

        updated_at =
            GREATEST(v_now, session.updated_at)

    WHERE session.status IN ('PROVISIONING', 'ACTIVE')

      AND (

        session.expires_at <= v_now

            OR NOT EXISTS (
            SELECT 1
            FROM public.users individual
            WHERE individual.id = session.user_id
              AND individual.status = 'ACTIVE'
        )

            OR NOT EXISTS (
            SELECT 1
            FROM public.authentication_sessions authentication

            WHERE authentication.id =
                  session.authentication_session_binding

              AND authentication.user_id = session.user_id

              AND authentication.invalidated_at IS NULL
        )
        );

    GET DIAGNOSTICS v_affected = ROW_COUNT;

    RETURN v_count + v_affected;

END;
$$;

-- ============================================================
-- Prevent public execution of sandbox registry functions.
-- ============================================================

REVOKE ALL ON FUNCTION
    public.reserve_sandbox_session(UUID, UUID),
    public.resolve_sandbox_session(UUID, UUID, UUID),
    public.activate_sandbox_session(UUID),
    public.expire_sandbox_sessions()
    FROM PUBLIC;