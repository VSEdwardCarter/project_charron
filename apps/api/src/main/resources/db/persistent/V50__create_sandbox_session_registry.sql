-- ============================================================
-- CHARRON Persistent Sandbox Session Registry
-- ============================================================

CREATE TABLE public.sandbox_sessions (

                                         id UUID PRIMARY KEY,

                                         user_id UUID NOT NULL
                                             REFERENCES public.users (id),

                                         authentication_session_binding UUID NOT NULL,

    synthetic_user_id UUID NOT NULL UNIQUE,

                                         synthetic_organization_id UUID NOT NULL UNIQUE,

                                         synthetic_membership_id UUID NOT NULL UNIQUE,

                                         status VARCHAR(30) NOT NULL DEFAULT 'PROVISIONING',

                                         created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

                                         activated_at TIMESTAMPTZ,

                                         expires_at TIMESTAMPTZ NOT NULL,

                                         termination_requested_at TIMESTAMPTZ,

                                         terminated_at TIMESTAMPTZ,

                                         updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

                                         CONSTRAINT chk_sandbox_session_status
                                             CHECK (
                                                 status IN (
                                                            'PROVISIONING',
                                                            'ACTIVE',
                                                            'TERMINATING',
                                                            'TERMINATED'
                                                     )
                                                 ),

                                         CONSTRAINT chk_sandbox_session_expiration
                                             CHECK (
                                                 expires_at > created_at
                                                     AND expires_at <= (
                                                     (
                                                         date_trunc(
                                                                 'day',
                                                                 created_at AT TIME ZONE 'UTC'
                                                         ) + INTERVAL '1 day'
                                                         ) AT TIME ZONE 'UTC'
                                                     )
                                                 ),

                                         CONSTRAINT chk_sandbox_session_identity_separation
                                             CHECK (
                                                 user_id <> synthetic_user_id
                                                     AND synthetic_user_id <> synthetic_organization_id
                                                     AND synthetic_user_id <> synthetic_membership_id
                                                     AND synthetic_organization_id <> synthetic_membership_id
                                                 ),

                                         CONSTRAINT chk_sandbox_session_timestamps
                                             CHECK (
                                                 updated_at >= created_at

                                                     AND (
                                                     activated_at IS NULL
                                                         OR (
                                                         activated_at >= created_at
                                                             AND activated_at < expires_at
                                                             AND activated_at <= updated_at
                                                         )
                                                     )

                                                     AND (
                                                     termination_requested_at IS NULL
                                                         OR (
                                                         termination_requested_at >= created_at
                                                             AND termination_requested_at <= updated_at
                                                             AND (
                                                             activated_at IS NULL
                                                                 OR termination_requested_at >= activated_at
                                                             )
                                                         )
                                                     )

                                                     AND (
                                                     terminated_at IS NULL
                                                         OR (
                                                         termination_requested_at IS NOT NULL
                                                             AND terminated_at >= termination_requested_at
                                                             AND terminated_at <= updated_at
                                                         )
                                                     )
                                                 ),

                                         CONSTRAINT chk_sandbox_session_lifecycle
                                             CHECK (

                                                 (
                                                     status = 'PROVISIONING'
                                                         AND activated_at IS NULL
                                                         AND termination_requested_at IS NULL
                                                         AND terminated_at IS NULL
                                                     )

                                                     OR

                                                 (
                                                     status = 'ACTIVE'
                                                         AND activated_at IS NOT NULL
                                                         AND termination_requested_at IS NULL
                                                         AND terminated_at IS NULL
                                                     )

                                                     OR

                                                 (
                                                     status = 'TERMINATING'
                                                         AND termination_requested_at IS NOT NULL
                                                         AND terminated_at IS NULL
                                                     )

                                                     OR

                                                 (
                                                     status = 'TERMINATED'
                                                         AND termination_requested_at IS NOT NULL
                                                         AND terminated_at IS NOT NULL
                                                     )
                                                 )
);

-- ============================================================
-- Enforce one outstanding sandbox per individual.
--
-- An expired or failed sandbox continues occupying this slot
-- until cleanup has been confirmed.
-- ============================================================

CREATE UNIQUE INDEX uq_sandbox_sessions_outstanding_user
    ON public.sandbox_sessions (user_id)
    WHERE status <> 'TERMINATED';

-- Support termination of workspaces associated with
-- an authenticated HTTP session.

CREATE INDEX idx_sandbox_sessions_authentication_binding
    ON public.sandbox_sessions (authentication_session_binding)
    WHERE status <> 'TERMINATED';

-- Support expiration processing.

CREATE INDEX idx_sandbox_sessions_expiration
    ON public.sandbox_sessions (expires_at)
    WHERE status IN ('PROVISIONING', 'ACTIVE');

-- Support recovery of interrupted lifecycle operations.

CREATE INDEX idx_sandbox_sessions_recovery
    ON public.sandbox_sessions (status, updated_at)
    WHERE status IN ('PROVISIONING', 'TERMINATING');

-- Support historical session retrieval.

CREATE INDEX idx_sandbox_sessions_user_history
    ON public.sandbox_sessions (user_id, created_at DESC);

-- ============================================================
-- Protect session lifecycle integrity.
-- ============================================================

CREATE FUNCTION public.enforce_sandbox_session_lifecycle()
    RETURNS TRIGGER
    LANGUAGE plpgsql
    SECURITY INVOKER
    SET search_path = pg_catalog, public
AS $$
BEGIN

    IF TG_OP = 'INSERT' THEN

        IF NEW.status <> 'PROVISIONING' THEN

            RAISE EXCEPTION
                'Sandbox sessions must begin in PROVISIONING'
                USING ERRCODE = '23514';

        END IF;

        RETURN NEW;

    END IF;

    -- Reserved session identifiers cannot change.

    IF NEW.id IS DISTINCT FROM OLD.id
        OR NEW.user_id IS DISTINCT FROM OLD.user_id
        OR NEW.authentication_session_binding
            IS DISTINCT FROM OLD.authentication_session_binding
        OR NEW.synthetic_user_id
           IS DISTINCT FROM OLD.synthetic_user_id
        OR NEW.synthetic_organization_id
           IS DISTINCT FROM OLD.synthetic_organization_id
        OR NEW.synthetic_membership_id
           IS DISTINCT FROM OLD.synthetic_membership_id
        OR NEW.created_at IS DISTINCT FROM OLD.created_at
        OR NEW.expires_at IS DISTINCT FROM OLD.expires_at THEN

        RAISE EXCEPTION
            'Sandbox session identity and expiration are immutable'
            USING ERRCODE = '23514';

    END IF;

    IF OLD.status = 'TERMINATED' THEN

        RAISE EXCEPTION
            'Terminated sandbox sessions cannot be modified'
            USING ERRCODE = '23514';

    END IF;

    -- Established lifecycle timestamps cannot change.

    IF (
           OLD.activated_at IS NOT NULL
               AND NEW.activated_at IS DISTINCT FROM OLD.activated_at
           ) OR (
           OLD.termination_requested_at IS NOT NULL
               AND NEW.termination_requested_at
               IS DISTINCT FROM OLD.termination_requested_at
           ) THEN

        RAISE EXCEPTION
            'Established sandbox lifecycle timestamps are immutable'
            USING ERRCODE = '23514';

    END IF;

    IF NEW.updated_at < OLD.updated_at THEN

        RAISE EXCEPTION
            'Sandbox update timestamps cannot move backward'
            USING ERRCODE = '23514';

    END IF;

    -- Same-state updates support provisioning and cleanup retries.

    IF NEW.status = OLD.status THEN

        IF NEW.activated_at IS DISTINCT FROM OLD.activated_at
            OR NEW.termination_requested_at
               IS DISTINCT FROM OLD.termination_requested_at
            OR NEW.terminated_at
               IS DISTINCT FROM OLD.terminated_at THEN

            RAISE EXCEPTION
                'Lifecycle timestamps require a state transition'
                USING ERRCODE = '23514';

        END IF;

        RETURN NEW;

    END IF;

    -- Enforce forward-only lifecycle transitions.

    IF NOT (

        (
            OLD.status = 'PROVISIONING'
                AND NEW.status IN ('ACTIVE', 'TERMINATING')
            )

            OR

        (
            OLD.status = 'ACTIVE'
                AND NEW.status = 'TERMINATING'
            )

            OR

        (
            OLD.status = 'TERMINATING'
                AND NEW.status = 'TERMINATED'
            )

        ) THEN

        RAISE EXCEPTION
            'Invalid sandbox lifecycle transition: % to %',
            OLD.status,
            NEW.status
            USING ERRCODE = '23514';

    END IF;

    -- Prevent activation after expiration.

    IF NEW.status = 'ACTIVE'
        AND NEW.expires_at <= clock_timestamp() THEN

        RAISE EXCEPTION
            'Expired sandbox sessions cannot be activated'
            USING ERRCODE = '23514';

    END IF;

    -- Only activation may establish the activation timestamp.

    IF NEW.status <> 'ACTIVE'
        AND NEW.activated_at IS DISTINCT FROM OLD.activated_at THEN

        RAISE EXCEPTION
            'Activation timestamp requires activation'
            USING ERRCODE = '23514';

    END IF;

    RETURN NEW;

END;
$$;

REVOKE ALL
    ON FUNCTION public.enforce_sandbox_session_lifecycle()
    FROM PUBLIC;

CREATE TRIGGER trg_enforce_sandbox_session_lifecycle
    BEFORE INSERT OR UPDATE
    ON public.sandbox_sessions
    FOR EACH ROW
EXECUTE FUNCTION public.enforce_sandbox_session_lifecycle();

-- Runtime access will be established separately through
-- explicitly authorized lifecycle operations.

REVOKE ALL PRIVILEGES
    ON TABLE public.sandbox_sessions
    FROM PUBLIC;


-- ============================================================
-- Reserve a sandbox session for an active individual.
-- ============================================================

CREATE FUNCTION public.reserve_sandbox_session(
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

    -- Serialize reservations for the same individual.

    PERFORM pg_advisory_xact_lock(
        hashtextextended(
            'charron:sandbox:reservation:' || p_user_id::TEXT,
            0
        )
    );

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

    SELECT *
    INTO v_session
    FROM public.sandbox_sessions
    WHERE user_id = p_user_id
      AND status <> 'TERMINATED'
    FOR UPDATE;

    -- Refresh the timestamp after acquiring the row lock.
    v_now := clock_timestamp();

    IF FOUND THEN

        -- Permit idempotent reservation retries only for
        -- the originating authentication session.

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

    -- Absolute expiration at the next UTC midnight.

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

CREATE FUNCTION public.resolve_sandbox_session(
    p_user_id UUID,
    p_authentication_session_binding UUID,
    p_session_id UUID
)
    RETURNS SETOF public.sandbox_sessions
    LANGUAGE sql
    SECURITY DEFINER
    SET search_path = pg_catalog, pg_temp
AS $$

    SELECT session.*
    FROM public.sandbox_sessions session
    JOIN public.users individual
        ON individual.id = session.user_id
    WHERE session.id = p_session_id
      AND session.user_id = p_user_id
      AND session.authentication_session_binding
          = p_authentication_session_binding
      AND session.status = 'ACTIVE'
      AND session.expires_at > clock_timestamp()
      AND individual.status = 'ACTIVE';

$$;

-- Deny execution until explicit role provisioning.

REVOKE ALL ON FUNCTION
    public.reserve_sandbox_session(UUID, UUID),
    public.resolve_sandbox_session(UUID, UUID, UUID)
    FROM PUBLIC;


-- ============================================================
-- Activate a successfully provisioned sandbox session.
-- ============================================================

CREATE FUNCTION public.activate_sandbox_session(
    p_session_id UUID
)
    RETURNS BOOLEAN
    LANGUAGE plpgsql
    SECURITY DEFINER
    SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    v_session public.sandbox_sessions%ROWTYPE;
    v_now TIMESTAMPTZ;
BEGIN

    SELECT *
    INTO v_session
    FROM public.sandbox_sessions
    WHERE id = p_session_id
    FOR UPDATE;

    IF NOT FOUND THEN
        RETURN FALSE;
    END IF;

    v_now := clock_timestamp();

    IF v_session.expires_at <= v_now THEN
        RETURN FALSE;
    END IF;

    IF NOT EXISTS (
        SELECT 1
        FROM public.users
        WHERE id = v_session.user_id
          AND status = 'ACTIVE'
    ) THEN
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
-- Request termination from the owning authentication session.
-- ============================================================

CREATE FUNCTION public.request_sandbox_termination(
    p_user_id UUID,
    p_authentication_session_binding UUID,
    p_session_id UUID
)
    RETURNS BOOLEAN
    LANGUAGE plpgsql
    SECURITY DEFINER
    SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    v_session public.sandbox_sessions%ROWTYPE;
    v_now TIMESTAMPTZ;
BEGIN

    SELECT *
    INTO v_session
    FROM public.sandbox_sessions
    WHERE id = p_session_id
      AND user_id = p_user_id
      AND authentication_session_binding
          = p_authentication_session_binding
    FOR UPDATE;

    IF NOT FOUND THEN
        RETURN FALSE;
    END IF;

    IF v_session.status IN ('TERMINATING', 'TERMINATED') THEN
        RETURN TRUE;
    END IF;

    v_now := clock_timestamp();

    UPDATE public.sandbox_sessions
    SET status = 'TERMINATING',
        termination_requested_at = v_now,
        updated_at = v_now
    WHERE id = p_session_id;

    RETURN TRUE;

END;
$$;

-- ============================================================
-- Lifecycle-authorized termination.
-- ============================================================

CREATE FUNCTION public.force_sandbox_termination(
    p_session_id UUID
)
    RETURNS BOOLEAN
    LANGUAGE plpgsql
    SECURITY DEFINER
    SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    v_session public.sandbox_sessions%ROWTYPE;
    v_now TIMESTAMPTZ;
BEGIN

    SELECT *
    INTO v_session
    FROM public.sandbox_sessions
    WHERE id = p_session_id
    FOR UPDATE;

    IF NOT FOUND THEN
        RETURN FALSE;
    END IF;

    IF v_session.status IN ('TERMINATING', 'TERMINATED') THEN
        RETURN TRUE;
    END IF;

    v_now := clock_timestamp();

    UPDATE public.sandbox_sessions
    SET status = 'TERMINATING',
        termination_requested_at = v_now,
        updated_at = v_now
    WHERE id = p_session_id;

    RETURN TRUE;

END;
$$;

-- ============================================================
-- Confirm successful sandbox cleanup.
-- ============================================================

CREATE FUNCTION public.confirm_sandbox_termination(
    p_session_id UUID
)
    RETURNS BOOLEAN
    LANGUAGE plpgsql
    SECURITY DEFINER
    SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    v_session public.sandbox_sessions%ROWTYPE;
    v_now TIMESTAMPTZ;
BEGIN

    SELECT *
    INTO v_session
    FROM public.sandbox_sessions
    WHERE id = p_session_id
    FOR UPDATE;

    IF NOT FOUND THEN
        RETURN FALSE;
    END IF;

    IF v_session.status = 'TERMINATED' THEN
        RETURN TRUE;
    END IF;

    IF v_session.status <> 'TERMINATING' THEN
        RETURN FALSE;
    END IF;

    v_now := clock_timestamp();

    UPDATE public.sandbox_sessions
    SET status = 'TERMINATED',
        terminated_at = v_now,
        updated_at = v_now
    WHERE id = p_session_id;

    RETURN TRUE;

END;
$$;

-- ============================================================
-- Deny execution until explicit security provisioning.
-- ============================================================

REVOKE ALL ON FUNCTION
    public.activate_sandbox_session(UUID),
    public.request_sandbox_termination(UUID, UUID, UUID),
    public.force_sandbox_termination(UUID),
    public.confirm_sandbox_termination(UUID)
    FROM PUBLIC;


-- ============================================================
-- Expire sandbox sessions and revoke access for inactive users.
-- ============================================================

CREATE FUNCTION public.expire_sandbox_sessions()
    RETURNS INTEGER
    LANGUAGE plpgsql
    SECURITY DEFINER
    SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    v_now TIMESTAMPTZ := clock_timestamp();
    v_count INTEGER;
BEGIN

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
      );

    GET DIAGNOSTICS v_count = ROW_COUNT;

    RETURN v_count;

END;
$$;

-- ============================================================
-- Terminate workspaces associated with an invalidated
-- authentication session.
-- ============================================================

CREATE FUNCTION public.terminate_sandboxes_for_authentication_session(
    p_authentication_session_binding UUID
)
    RETURNS INTEGER
    LANGUAGE plpgsql
    SECURITY DEFINER
    SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    v_now TIMESTAMPTZ := clock_timestamp();
    v_count INTEGER;
BEGIN

    IF p_authentication_session_binding IS NULL THEN

        RAISE EXCEPTION
            'Authentication session binding required'
            USING ERRCODE = '22023';

    END IF;

    UPDATE public.sandbox_sessions session
    SET status = 'TERMINATING',
        termination_requested_at =
            GREATEST(v_now, session.updated_at),
        updated_at =
            GREATEST(v_now, session.updated_at)
    WHERE session.authentication_session_binding =
          p_authentication_session_binding
      AND session.status IN ('PROVISIONING', 'ACTIVE');

    GET DIAGNOSTICS v_count = ROW_COUNT;

    RETURN v_count;

END;
$$;

-- ============================================================
-- Discover interrupted or incomplete lifecycle operations.
--
-- Discovery does not claim ownership of an operation.
-- Concurrent processing must remain idempotent.
-- ============================================================

CREATE FUNCTION public.find_pending_sandbox_sessions(
    p_limit INTEGER
)
    RETURNS SETOF public.sandbox_sessions
    LANGUAGE plpgsql
    SECURITY DEFINER
    SET search_path = pg_catalog, pg_temp
AS $$
BEGIN

    IF p_limit IS NULL
        OR p_limit < 1
        OR p_limit > 100 THEN

        RAISE EXCEPTION
            'Recovery batch size must be between 1 and 100'
            USING ERRCODE = '22023';

    END IF;

    RETURN QUERY

    SELECT session.*
    FROM public.sandbox_sessions session
    WHERE session.status IN ('PROVISIONING', 'TERMINATING')
    ORDER BY
        CASE
            WHEN session.status = 'TERMINATING' THEN 0
            ELSE 1
        END,
        session.updated_at,
        session.id
    LIMIT p_limit;

END;
$$;

-- ============================================================
-- Restrict lifecycle operations.
-- ============================================================

REVOKE ALL ON FUNCTION
    public.expire_sandbox_sessions(),
    public.terminate_sandboxes_for_authentication_session(UUID),
    public.find_pending_sandbox_sessions(INTEGER)
    FROM PUBLIC;
