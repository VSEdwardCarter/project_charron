-- ============================================================
-- V57: Enforce protected sandbox transaction context
--
-- Operational tenant identity is resolved exclusively from
-- protected transaction authorization.
--
-- Lifecycle cleanup retains a separately verified identity
-- path under the migration owner's effective privileges.
--
-- Existing row-level security policies remain unchanged.
-- ============================================================


-- ============================================================
-- Verify privileged lifecycle cleanup independently of the
-- public tenant context functions.
--
-- This removes the circular dependency between cleanup
-- authorization and protected tenant identity resolution.
-- ============================================================

CREATE OR REPLACE FUNCTION public.sandbox_cleanup_permitted(
    p_organization_id UUID
)
    RETURNS BOOLEAN
    LANGUAGE plpgsql
    SECURITY INVOKER
    SET search_path = pg_catalog, pg_temp
AS $$
DECLARE

    v_owner NAME;

BEGIN

    SELECT pg_get_userbyid(proowner)
    INTO v_owner
    FROM pg_proc
    WHERE oid =
          'public.sandbox_cleanup_permitted(uuid)'::regprocedure;

    -- Evaluate the caller's effective database identity
    -- before entering any SECURITY DEFINER function.

    IF current_user IS DISTINCT FROM v_owner THEN

        RETURN FALSE;

    END IF;

    IF p_organization_id IS NULL THEN

        RETURN FALSE;

    END IF;

    IF current_setting(
            'charron.organization_id',
            true
       ) IS DISTINCT FROM p_organization_id::TEXT THEN

        RETURN FALSE;

    END IF;

    IF current_setting(
            'charron.sandbox_cleanup',
            true
       ) IS DISTINCT FROM p_organization_id::TEXT THEN

        RETURN FALSE;

    END IF;

    RETURN EXISTS (

        SELECT 1

        FROM public.sandbox_workspaces workspace

                 JOIN public.sandbox_workspace_tombstones tombstone

                      ON tombstone.session_id =
                         workspace.session_id

                          AND tombstone.synthetic_organization_id =
                              workspace.synthetic_organization_id

        WHERE workspace.synthetic_organization_id =
              p_organization_id

          AND workspace.synthetic_user_id::TEXT =
              current_setting('charron.user_id', true)

          AND workspace.synthetic_membership_id::TEXT =
              current_setting('charron.membership_id', true)

    );

END;
$$;


-- ============================================================
-- Resolve the protected sandbox context.
--
-- SECURITY INVOKER is intentional. The lifecycle owner check
-- must evaluate the caller's effective identity rather than
-- the privileges of a SECURITY DEFINER wrapper.
-- ============================================================

CREATE FUNCTION public.resolve_sandbox_context()
    RETURNS TABLE (
                      organization_id UUID,
                      user_id UUID,
                      membership_id UUID
                  )
    LANGUAGE plpgsql
    VOLATILE
    SECURITY INVOKER
    SET search_path = pg_catalog, pg_temp
AS $$
DECLARE

    v_owner NAME;

    v_cleanup_organization UUID;

BEGIN

    SELECT pg_get_userbyid(proowner)
    INTO v_owner
    FROM pg_proc
    WHERE oid =
          'public.sandbox_cleanup_permitted(uuid)'::regprocedure;

    -- ========================================================
    -- Privileged lifecycle cleanup path
    -- ========================================================

    IF current_user = v_owner THEN

        v_cleanup_organization := NULLIF(
                current_setting(
                        'charron.sandbox_cleanup',
                        true
                ),
                ''
                                  )::UUID;

        IF public.sandbox_cleanup_permitted(
                v_cleanup_organization
           ) THEN

            RETURN QUERY

                SELECT
                    workspace.synthetic_organization_id,
                    workspace.synthetic_user_id,
                    workspace.synthetic_membership_id

                FROM public.sandbox_workspaces workspace

                WHERE workspace.synthetic_organization_id =
                      v_cleanup_organization;

            RETURN;

        END IF;

    END IF;

    -- ========================================================
    -- Protected operational transaction path
    --
    -- No runtime-controlled configuration variables are
    -- consulted when establishing operational identity.
    -- ========================================================

    RETURN QUERY

        SELECT
            admitted.organization_id,
            admitted.user_id,
            admitted.membership_id

        FROM public.resolve_admitted_sandbox_identity()
                 admitted;

END;
$$;


-- ============================================================
-- Replace sandbox tenant context functions.
--
-- Their signatures remain unchanged so existing policies and
-- application dependencies continue to operate.
-- ============================================================

CREATE OR REPLACE FUNCTION public.current_organization_id()
    RETURNS UUID
    LANGUAGE SQL
    VOLATILE
    SECURITY INVOKER
    SET search_path = pg_catalog, pg_temp
AS $$
SELECT context.organization_id
FROM public.resolve_sandbox_context() context;
$$;


CREATE OR REPLACE FUNCTION public.current_user_id()
    RETURNS UUID
    LANGUAGE SQL
    VOLATILE
    SECURITY INVOKER
    SET search_path = pg_catalog, pg_temp
AS $$
SELECT context.user_id
FROM public.resolve_sandbox_context() context;
$$;


CREATE OR REPLACE FUNCTION public.current_membership_id()
    RETURNS UUID
    LANGUAGE SQL
    VOLATILE
    SECURITY INVOKER
    SET search_path = pg_catalog, pg_temp
AS $$
SELECT context.membership_id
FROM public.resolve_sandbox_context() context;
$$;


-- ============================================================
-- Restrict public execution.
-- ============================================================

REVOKE ALL ON FUNCTION
    public.resolve_sandbox_context(),
    public.resolve_sandbox_transaction_authorization(),
    public.resolve_admitted_sandbox_identity(),
    public.sandbox_cleanup_permitted(UUID),
    public.authorize_sandbox_transaction(UUID, UUID, UUID),
    public.current_organization_id(),
    public.current_user_id(),
    public.current_membership_id()
    FROM PUBLIC;


-- ============================================================
-- Update existing runtime privileges when migrating an
-- already provisioned sandbox database.
--
-- Fresh installations receive their environment-specific
-- privileges through post-migration provisioning.
-- ============================================================

DO $$
    DECLARE

        v_runtime_role NAME;

    BEGIN

        SELECT configuration.runtime_role
        INTO v_runtime_role

        FROM public.sandbox_authorization_configuration configuration

        WHERE configuration.singleton = TRUE;

        IF FOUND THEN

            EXECUTE format(
                    'REVOKE ALL ON FUNCTION
                        public.authorize_sandbox_transaction(uuid,uuid,uuid),
                        public.resolve_sandbox_transaction_authorization(),
                        public.sandbox_cleanup_permitted(uuid)
                     FROM %I',
                    v_runtime_role
                    );

            EXECUTE format(
                    'GRANT EXECUTE ON FUNCTION
                        public.resolve_sandbox_context(),
                        public.resolve_admitted_sandbox_identity(),
                        public.current_organization_id(),
                        public.current_user_id(),
                        public.current_membership_id()
                     TO %I',
                    v_runtime_role
                    );

        END IF;

    END;
$$;


-- ============================================================
-- Documentation
-- ============================================================

COMMENT ON FUNCTION public.sandbox_cleanup_permitted(UUID)
    IS 'Verifies migration-owner execution and exact tombstoned workspace identity for controlled cleanup.';

COMMENT ON FUNCTION public.resolve_sandbox_context()
    IS 'Resolves protected operational identity or verified privileged lifecycle cleanup identity.';

COMMENT ON FUNCTION public.current_organization_id()
    IS 'Returns the authorized sandbox organization identifier without trusting runtime configuration variables.';

COMMENT ON FUNCTION public.current_user_id()
    IS 'Returns the authorized sandbox user identifier without trusting runtime configuration variables.';

COMMENT ON FUNCTION public.current_membership_id()
    IS 'Returns the authorized sandbox membership identifier without trusting runtime configuration variables.';