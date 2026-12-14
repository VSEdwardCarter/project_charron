-- ============================================================
-- V55: Protected sandbox transaction authorization
--
-- Establish trusted transaction identity independently
-- of runtime-controlled PostgreSQL configuration variables.
--
-- Responsibilities:
--
--   1. Environment-specific authorization configuration
--   2. Immutable transaction authorization registry
--   3. Trusted authorization issuance
--   4. Protected transaction identity resolution
--   5. Workspace admission enforcement
--   6. Obsolete authorization cleanup
--
-- Existing RLS policies and public tenant context functions
-- remain unchanged until V56.
-- ============================================================


-- ============================================================
-- Authorization configuration
-- ============================================================

CREATE TABLE public.sandbox_authorization_configuration (

                                                            singleton BOOLEAN PRIMARY KEY DEFAULT TRUE,

                                                            runtime_role NAME NOT NULL,

                                                            CONSTRAINT sandbox_authorization_singleton
                                                                CHECK (singleton)

);

REVOKE ALL
    ON public.sandbox_authorization_configuration
    FROM PUBLIC;


-- ============================================================
-- Protected transaction authorization registry
-- ============================================================

CREATE TABLE public.sandbox_transaction_authorizations (

                                                           transaction_id XID8 PRIMARY KEY,

                                                           backend_pid INTEGER NOT NULL,

                                                           session_id UUID NOT NULL,

                                                           organization_id UUID NOT NULL,

                                                           user_id UUID NOT NULL,

                                                           membership_id UUID NOT NULL,

                                                           authorized_at TIMESTAMPTZ NOT NULL
                                                               DEFAULT clock_timestamp(),

                                                           CONSTRAINT sandbox_transaction_backend_valid
                                                               CHECK (backend_pid > 0)

);

CREATE INDEX idx_sandbox_transaction_authorizations_session
    ON public.sandbox_transaction_authorizations (
                                                  session_id
        );

CREATE INDEX idx_sandbox_transaction_authorizations_time
    ON public.sandbox_transaction_authorizations (
                                                  authorized_at
        );

REVOKE ALL
    ON public.sandbox_transaction_authorizations
    FROM PUBLIC;

COMMENT ON TABLE public.sandbox_transaction_authorizations
    IS 'Immutable authorization records bound to individual sandbox transactions.';


-- ============================================================
-- Authorization immutability
-- ============================================================

CREATE FUNCTION public.prevent_sandbox_authorization_update()
    RETURNS TRIGGER
    LANGUAGE plpgsql
    SECURITY INVOKER
    SET search_path = pg_catalog, pg_temp
AS $$
BEGIN

    RAISE EXCEPTION
        'Sandbox transaction authorization is immutable'
        USING ERRCODE = '42501';

END;
$$;

CREATE TRIGGER trg_sandbox_authorization_immutable
    BEFORE UPDATE
    ON public.sandbox_transaction_authorizations
    FOR EACH ROW
EXECUTE FUNCTION public.prevent_sandbox_authorization_update();


-- ============================================================
-- Trusted authorization issuance
--
-- The application authorization authority must independently
-- validate customer entitlement before calling this function.
--
-- This function registers authorization but does not grant
-- operational admission or acquire workspace locks.
-- ============================================================

CREATE FUNCTION public.issue_sandbox_transaction_authorization(
    p_transaction_id XID8,
    p_backend_pid INTEGER,
    p_session_id UUID,
    p_organization_id UUID,
    p_user_id UUID,
    p_membership_id UUID
)
    RETURNS BOOLEAN
    LANGUAGE plpgsql
    VOLATILE
    SECURITY DEFINER
    SET search_path = pg_catalog, pg_temp
AS $$
DECLARE

    v_runtime_role NAME;

BEGIN

    IF p_transaction_id IS NULL
        OR p_backend_pid IS NULL
        OR p_backend_pid <= 0
        OR p_session_id IS NULL
        OR p_organization_id IS NULL
        OR p_user_id IS NULL
        OR p_membership_id IS NULL THEN

        RETURN FALSE;

    END IF;

    IF current_setting('transaction_isolation')
        <> 'read committed' THEN

        RAISE EXCEPTION
            'Authorization issuance requires READ COMMITTED isolation'
            USING ERRCODE = '25000';

    END IF;

    SELECT configuration.runtime_role
    INTO v_runtime_role
    FROM public.sandbox_authorization_configuration configuration
    WHERE configuration.singleton = TRUE;

    IF NOT FOUND THEN

        RETURN FALSE;

    END IF;

    PERFORM pg_stat_clear_snapshot();

    -- Verify the target database, runtime account and
    -- assigned transaction identity.
    --
    -- Use transaction locks rather than restricted
    -- pg_stat_activity transaction-state fields.

    IF NOT EXISTS (

        SELECT 1

        FROM pg_stat_activity activity

                 JOIN pg_locks transaction_lock
                      ON transaction_lock.pid = activity.pid

        WHERE activity.pid = p_backend_pid

          AND activity.datname = current_database()

          AND activity.usename = v_runtime_role

          AND transaction_lock.locktype = 'transactionid'

          AND transaction_lock.transactionid =
              p_transaction_id::XID

          AND transaction_lock.mode = 'ExclusiveLock'

          AND transaction_lock.granted

    ) THEN

        RETURN FALSE;

    END IF;

    IF pg_xact_status(p_transaction_id)
        IS DISTINCT FROM 'in progress' THEN

        RETURN FALSE;

    END IF;

    -- Confirm the exact workspace identity.
    --
    -- Full operational eligibility is checked by the
    -- existing V51 admission function during resolution.

    IF NOT EXISTS (

        SELECT 1

        FROM public.sandbox_workspaces workspace

        WHERE workspace.session_id = p_session_id

          AND workspace.synthetic_organization_id =
              p_organization_id

          AND workspace.synthetic_user_id =
              p_user_id

          AND workspace.synthetic_membership_id =
              p_membership_id

          AND workspace.expires_at > clock_timestamp()

          AND NOT EXISTS (

            SELECT 1

            FROM public.sandbox_workspace_tombstones tombstone

            WHERE tombstone.session_id = p_session_id

               OR tombstone.synthetic_organization_id =
                  p_organization_id

        )

    ) THEN

        RETURN FALSE;

    END IF;

    -- An established authorization cannot be replaced.

    INSERT INTO public.sandbox_transaction_authorizations (
        transaction_id,
        backend_pid,
        session_id,
        organization_id,
        user_id,
        membership_id
    )
    VALUES (
               p_transaction_id,
               p_backend_pid,
               p_session_id,
               p_organization_id,
               p_user_id,
               p_membership_id
           )
    ON CONFLICT (transaction_id) DO NOTHING;

    RETURN FOUND;

END;
$$;


-- ============================================================
-- Internal transaction identity resolution
--
-- This function resolves the immutable authorization record.
-- It does not independently establish operational admission.
--
-- No runtime execution privilege is permitted.
-- ============================================================

CREATE FUNCTION public.resolve_sandbox_transaction_authorization()
    RETURNS TABLE (
                      session_id UUID,
                      organization_id UUID,
                      user_id UUID,
                      membership_id UUID
                  )
    LANGUAGE sql
    STABLE
    SECURITY DEFINER
    SET search_path = pg_catalog, pg_temp
AS $$
SELECT
    ta.session_id,
    ta.organization_id,
    ta.user_id,
    ta.membership_id

FROM public.sandbox_transaction_authorizations ta

WHERE ta.transaction_id =
      pg_current_xact_id_if_assigned()

  AND ta.backend_pid =
      pg_backend_pid();
$$;


-- ============================================================
-- Protected operational admission and identity resolution
--
-- Reuse the V51 workspace admission function.
--
-- The existing function acquires the transaction-scoped
-- shared advisory lock before validating workspace state.
--
-- This function does not modify database records and supports
-- READ COMMITTED read-only transactions.
-- ============================================================

CREATE FUNCTION public.resolve_admitted_sandbox_identity()
    RETURNS TABLE (
                      session_id UUID,
                      organization_id UUID,
                      user_id UUID,
                      membership_id UUID
                  )
    LANGUAGE plpgsql
    VOLATILE
    SECURITY DEFINER
    SET search_path = pg_catalog, pg_temp
AS $$
DECLARE

    v_identity RECORD;

BEGIN

    IF current_setting('transaction_isolation')
        <> 'read committed' THEN

        RAISE EXCEPTION
            'Sandbox transactions require READ COMMITTED isolation'
            USING ERRCODE = '25000';

    END IF;

    SELECT resolved.*
    INTO v_identity
    FROM public.resolve_sandbox_transaction_authorization()
             resolved;

    IF NOT FOUND THEN

        RETURN;

    END IF;

    -- Reuse existing workspace eligibility checks and
    -- acquire a genuine transaction-level shared lock.
    --
    -- Never trust a caller-controlled admission marker.

    IF NOT public.authorize_sandbox_transaction(
            v_identity.organization_id,
            v_identity.user_id,
            v_identity.membership_id
           ) THEN

        RETURN;

    END IF;

    RETURN QUERY
        SELECT
            v_identity.session_id,
            v_identity.organization_id,
            v_identity.user_id,
            v_identity.membership_id;

END;
$$;


-- ============================================================
-- Explicit transaction admission
--
-- Provides the transaction manager with a boolean
-- admission result before operational execution.
-- ============================================================

CREATE FUNCTION public.admit_sandbox_transaction()
    RETURNS BOOLEAN
    LANGUAGE plpgsql
    VOLATILE
    SECURITY DEFINER
    SET search_path = pg_catalog, pg_temp
AS $$
BEGIN

    RETURN EXISTS (

        SELECT 1

        FROM public.resolve_admitted_sandbox_identity()

    );

END;
$$;


-- ============================================================
-- Obsolete transaction authorization cleanup
--
-- Completed transactions cannot reuse authorization.
-- Remove their retained authorization records in bounded
-- batches.
--
-- Never remove authorization from an in-progress transaction.
-- ============================================================

CREATE FUNCTION public.cleanup_sandbox_transaction_authorizations(
    p_batch_size INTEGER
)
    RETURNS INTEGER
    LANGUAGE plpgsql
    VOLATILE
    SECURITY DEFINER
    SET search_path = pg_catalog, pg_temp
AS $$
DECLARE

    v_deleted INTEGER;

BEGIN

    IF p_batch_size IS NULL
        OR p_batch_size < 1
        OR p_batch_size > 1000 THEN

        RAISE EXCEPTION
            'Authorization cleanup batch size must be between 1 and 1000'
            USING ERRCODE = '22023';

    END IF;

    IF current_setting('transaction_isolation')
        <> 'read committed' THEN

        RAISE EXCEPTION
            'Authorization cleanup requires READ COMMITTED isolation'
            USING ERRCODE = '25000';

    END IF;

    WITH obsolete AS (

        SELECT ta.transaction_id

        FROM public.sandbox_transaction_authorizations ta

        WHERE pg_xact_status(ta.transaction_id)
                  IS DISTINCT FROM 'in progress'

        ORDER BY
            ta.authorized_at,
            ta.transaction_id

        LIMIT p_batch_size

            FOR UPDATE SKIP LOCKED

    )

    DELETE FROM public.sandbox_transaction_authorizations ta

        USING obsolete

    WHERE ta.transaction_id =
          obsolete.transaction_id;

    GET DIAGNOSTICS v_deleted = ROW_COUNT;

    RETURN v_deleted;

END;
$$;


-- ============================================================
-- Explicit security boundary
--
-- New functions receive no PUBLIC execution privileges.
-- Environment-specific grants will be applied through the
-- existing database security provisioning workflow.
-- ============================================================

REVOKE ALL ON FUNCTION
    public.prevent_sandbox_authorization_update()
    FROM PUBLIC;

REVOKE ALL ON FUNCTION
    public.issue_sandbox_transaction_authorization(
    XID8,
    INTEGER,
    UUID,
    UUID,
    UUID,
    UUID
    )
    FROM PUBLIC;

REVOKE ALL ON FUNCTION
    public.resolve_sandbox_transaction_authorization()
    FROM PUBLIC;

REVOKE ALL ON FUNCTION
    public.resolve_admitted_sandbox_identity()
    FROM PUBLIC;

REVOKE ALL ON FUNCTION
    public.admit_sandbox_transaction()
    FROM PUBLIC;

REVOKE ALL ON FUNCTION
    public.cleanup_sandbox_transaction_authorizations(INTEGER)
    FROM PUBLIC;


-- ============================================================
-- Documentation
-- ============================================================

COMMENT ON FUNCTION
    public.issue_sandbox_transaction_authorization(
    XID8,
    INTEGER,
    UUID,
    UUID,
    UUID,
    UUID
    )
    IS 'Registers immutable transaction authorization through a trusted issuer.';

COMMENT ON FUNCTION
    public.resolve_sandbox_transaction_authorization()
    IS 'Internal transaction identity resolver without operational admission.';

COMMENT ON FUNCTION
    public.resolve_admitted_sandbox_identity()
    IS 'Resolves protected transaction identity after workspace admission and transaction-level locking.';

COMMENT ON FUNCTION
    public.admit_sandbox_transaction()
    IS 'Validates protected transaction authorization and establishes workspace admission.';

COMMENT ON FUNCTION
    public.cleanup_sandbox_transaction_authorizations(INTEGER)
    IS 'Removes obsolete authorization records without deleting active transaction authorization.';