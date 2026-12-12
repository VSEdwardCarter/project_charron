-- ============================================================
-- CHARRON Sandbox Identity Provisioning
-- ============================================================

-- ============================================================
-- Termination tombstones prevent workspace resurrection.
-- ============================================================

CREATE TABLE public.sandbox_workspace_tombstones (

    session_id UUID PRIMARY KEY,

    synthetic_organization_id UUID NOT NULL UNIQUE,

    terminated_at TIMESTAMPTZ NOT NULL
        DEFAULT clock_timestamp()
);

REVOKE ALL PRIVILEGES
    ON TABLE public.sandbox_workspace_tombstones
    FROM PUBLIC;

-- ============================================================
-- Workspace locking identifiers.
-- ============================================================

CREATE FUNCTION public.sandbox_workspace_lock_key(
    p_organization_id UUID
)
    RETURNS BIGINT
    LANGUAGE sql
    IMMUTABLE
    STRICT
    SET search_path = pg_catalog
AS $$
    SELECT hashtextextended(
        'charron:sandbox:workspace:'
            || p_organization_id::TEXT,
        0
    );
$$;

REVOKE ALL
    ON FUNCTION public.sandbox_workspace_lock_key(UUID)
    FROM PUBLIC;

CREATE TABLE public.sandbox_workspaces (

                                           session_id UUID PRIMARY KEY,

                                           synthetic_user_id UUID NOT NULL UNIQUE
                                               REFERENCES public.users (id),

                                           synthetic_organization_id UUID NOT NULL UNIQUE
                                               REFERENCES public.organizations (id),

                                           synthetic_membership_id UUID NOT NULL UNIQUE
                                               REFERENCES public.organization_memberships (id),

                                           created_at TIMESTAMPTZ NOT NULL,

                                           expires_at TIMESTAMPTZ NOT NULL,

                                           CONSTRAINT chk_sandbox_workspace_expiration
                                               CHECK (expires_at > created_at),

                                           CONSTRAINT chk_sandbox_workspace_identity_separation
                                               CHECK (
                                                   synthetic_user_id <> synthetic_organization_id
                                                       AND synthetic_user_id <> synthetic_membership_id
                                                       AND synthetic_organization_id <> synthetic_membership_id
                                                   )
);

CREATE INDEX idx_sandbox_workspaces_expiration
    ON public.sandbox_workspaces (expires_at);

REVOKE ALL PRIVILEGES
    ON TABLE public.sandbox_workspaces
    FROM PUBLIC;

-- ============================================================
-- Atomically provision a synthetic sandbox workspace.
-- ============================================================

CREATE FUNCTION public.provision_sandbox_workspace(
    p_session_id UUID,
    p_user_id UUID,
    p_organization_id UUID,
    p_membership_id UUID,
    p_expires_at TIMESTAMPTZ
)
    RETURNS UUID
    LANGUAGE plpgsql
    SECURITY DEFINER
    SET search_path = pg_catalog, pg_temp
AS $$
DECLARE

    v_now TIMESTAMPTZ := clock_timestamp();

    v_existing public.sandbox_workspaces%ROWTYPE;

BEGIN

    -- Validate the provisioning contract.

    IF p_session_id IS NULL
        OR p_user_id IS NULL
        OR p_organization_id IS NULL
        OR p_membership_id IS NULL
        OR p_expires_at IS NULL THEN

        RAISE EXCEPTION
            'Sandbox provisioning requires all identifiers and expiration'
            USING ERRCODE = '22023';

    END IF;

    IF p_user_id = p_organization_id
        OR p_user_id = p_membership_id
        OR p_organization_id = p_membership_id THEN

        RAISE EXCEPTION
            'Synthetic sandbox identities must be distinct'
            USING ERRCODE = '22023';

    END IF;

    IF current_setting('transaction_isolation')
        <> 'read committed' THEN

        RAISE EXCEPTION
            'Sandbox provisioning requires READ COMMITTED isolation'
            USING ERRCODE = '25000';

    END IF;

    -- Acquire the session lock before the workspace lock.
    -- Termination must follow the same lock ordering.

    PERFORM pg_advisory_xact_lock(
        hashtextextended(
            'charron:sandbox:session:' || p_session_id::TEXT,
            0
        )
    );

    PERFORM pg_advisory_xact_lock(
        public.sandbox_workspace_lock_key(
            p_organization_id
        )
    );

    -- A terminated workspace cannot be recreated.

    IF EXISTS (
        SELECT 1
        FROM public.sandbox_workspace_tombstones
        WHERE session_id = p_session_id
           OR synthetic_organization_id = p_organization_id
    ) THEN

        RAISE EXCEPTION
            'Terminated sandbox workspace cannot be recreated'
            USING ERRCODE = '55000';

    END IF;

    v_now := clock_timestamp();

    IF p_expires_at <= v_now
        OR p_expires_at > (
            (
                date_trunc(
                        'day',
                        v_now AT TIME ZONE 'UTC'
                ) + INTERVAL '1 day'
                ) AT TIME ZONE 'UTC'
            ) THEN

        RAISE EXCEPTION
            'Invalid sandbox workspace expiration'
            USING ERRCODE = '22023';

    END IF;

    -- Support idempotent provisioning retries.

    SELECT *
    INTO v_existing
    FROM public.sandbox_workspaces
    WHERE session_id = p_session_id;

    IF FOUND THEN

        IF v_existing.synthetic_user_id
               IS DISTINCT FROM p_user_id

            OR v_existing.synthetic_organization_id
               IS DISTINCT FROM p_organization_id

            OR v_existing.synthetic_membership_id
               IS DISTINCT FROM p_membership_id

            OR v_existing.expires_at
               IS DISTINCT FROM p_expires_at THEN

            RAISE EXCEPTION
                'Conflicting sandbox provisioning request'
                USING ERRCODE = '23514';

        END IF;

        RETURN p_session_id;

    END IF;

    -- Create a synthetic user without credentials or PII.

    INSERT INTO public.users (
        id,
        email,
        display_name,
        status,
        created_at,
        updated_at
    )
    VALUES (
               p_user_id,
               'sandbox-' || p_user_id::TEXT || '@sandbox.invalid',
               'Sandbox User',
               'ACTIVE',
               v_now,
               v_now
           );

    -- Create the isolated synthetic organization.

    INSERT INTO public.organizations (
        id,
        name,
        status,
        created_at,
        updated_at
    )
    VALUES (
               p_organization_id,
               'Sandbox Workspace',
               'ACTIVE',
               v_now,
               v_now
           );

    -- Establish synthetic operational membership.

    INSERT INTO public.organization_memberships (
        id,
        organization_id,
        user_id,
        role,
        status,
        joined_at,
        updated_at
    )
    VALUES (
               p_membership_id,
               p_organization_id,
               p_user_id,
               'OPERATOR',
               'ACTIVE',
               v_now,
               v_now
           );

    -- Record the provisioned workspace.

    INSERT INTO public.sandbox_workspaces (
        session_id,
        synthetic_user_id,
        synthetic_organization_id,
        synthetic_membership_id,
        created_at,
        expires_at
    )
    VALUES (
               p_session_id,
               p_user_id,
               p_organization_id,
               p_membership_id,
               v_now,
               p_expires_at
           );

    RETURN p_session_id;

END;
$$;

-- Only the dedicated lifecycle role will receive
-- permission to execute this function.

REVOKE ALL
    ON FUNCTION public.provision_sandbox_workspace(
    UUID,
    UUID,
    UUID,
    UUID,
    TIMESTAMPTZ
    )
    FROM PUBLIC;


-- ============================================================
-- Authorize an operational sandbox transaction.
-- ============================================================

CREATE FUNCTION public.authorize_sandbox_transaction(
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
BEGIN

    IF p_organization_id IS NULL
        OR p_user_id IS NULL
        OR p_membership_id IS NULL THEN

        RETURN FALSE;

    END IF;

    -- Reject isolation levels that could retain stale
    -- workspace snapshots after waiting for cleanup.

    IF current_setting('transaction_isolation')
        <> 'read committed' THEN

        RAISE EXCEPTION
            'Sandbox transactions require READ COMMITTED isolation'
            USING ERRCODE = '25000';

    END IF;

    -- Acquire the shared workspace lock.

    PERFORM pg_advisory_xact_lock_shared(
        public.sandbox_workspace_lock_key(
            p_organization_id
        )
    );

    -- Validate the workspace after acquiring the lock.

    RETURN EXISTS (

        SELECT 1

        FROM public.sandbox_workspaces workspace

        JOIN public.users individual
            ON individual.id = workspace.synthetic_user_id

        JOIN public.organizations organization
            ON organization.id =
                workspace.synthetic_organization_id

        JOIN public.organization_memberships membership
            ON membership.id =
                workspace.synthetic_membership_id

        WHERE workspace.synthetic_organization_id =
              p_organization_id

          AND workspace.synthetic_user_id = p_user_id

          AND workspace.synthetic_membership_id =
              p_membership_id

          AND workspace.expires_at > clock_timestamp()

          AND individual.status = 'ACTIVE'

          AND organization.status = 'ACTIVE'

          AND membership.status = 'ACTIVE'

          AND membership.role = 'OPERATOR'

          AND membership.user_id = p_user_id

          AND membership.organization_id =
              p_organization_id

          AND NOT EXISTS (
              SELECT 1
              FROM public.sandbox_workspace_tombstones tombstone
              WHERE tombstone.session_id =
                    workspace.session_id
                 OR tombstone.synthetic_organization_id =
                    p_organization_id
          )

    );

END;
$$;

REVOKE ALL
    ON FUNCTION public.authorize_sandbox_transaction(
        UUID,
        UUID,
        UUID
    )
    FROM PUBLIC;


-- ============================================================
-- Internal authorization for sandbox historical deletion.
--
-- This function deliberately uses SECURITY INVOKER.
-- The caller's effective database identity must be trusted.
-- ============================================================

CREATE FUNCTION public.sandbox_cleanup_permitted(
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

    IF current_user IS DISTINCT FROM v_owner THEN
        RETURN FALSE;
    END IF;

    IF p_organization_id IS NULL
        OR p_organization_id IS DISTINCT FROM
            public.current_organization_id() THEN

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
            ON tombstone.session_id = workspace.session_id
           AND tombstone.synthetic_organization_id =
               workspace.synthetic_organization_id
        WHERE workspace.synthetic_organization_id =
              p_organization_id
    );

END;
$$;

REVOKE ALL
    ON FUNCTION public.sandbox_cleanup_permitted(UUID)
    FROM PUBLIC;


-- Sandbox-only historical deletion exception.

CREATE OR REPLACE FUNCTION public.prevent_modification_event_mutation()
    RETURNS TRIGGER
    LANGUAGE plpgsql
    SECURITY INVOKER
    SET search_path = pg_catalog, pg_temp
AS $$
BEGIN

    IF TG_OP = 'DELETE' THEN

        IF public.sandbox_cleanup_permitted(
            OLD.organization_id
        ) THEN

            RETURN OLD;

        END IF;

    END IF;

    RAISE EXCEPTION
        'Equipment modification events are immutable'
        USING ERRCODE = '23514';

END;
$$;


-- Sandbox-only historical deletion exception.

CREATE OR REPLACE FUNCTION public.prevent_movement_manifest_mutation()
    RETURNS TRIGGER
    LANGUAGE plpgsql
    SECURITY INVOKER
    SET search_path = pg_catalog, pg_temp
AS $$
BEGIN

    IF TG_OP = 'DELETE' THEN

        IF public.sandbox_cleanup_permitted(
            OLD.organization_id
        ) THEN

            RETURN OLD;

        END IF;

    END IF;

    RAISE EXCEPTION
        'Movement manifests are immutable'
        USING ERRCODE = '23514';

END;
$$;


-- Sandbox-only historical deletion exception.

CREATE OR REPLACE FUNCTION public.prevent_manifest_lifecycle_event_mutation()
    RETURNS TRIGGER
    LANGUAGE plpgsql
    SECURITY INVOKER
    SET search_path = pg_catalog, pg_temp
AS $$
BEGIN

    IF TG_OP = 'DELETE' THEN

        IF public.sandbox_cleanup_permitted(
            OLD.organization_id
        ) THEN

            RETURN OLD;

        END IF;

    END IF;

    RAISE EXCEPTION
        'Manifest lifecycle events are immutable'
        USING ERRCODE = '23514';

END;
$$;


-- Sandbox-only historical deletion exception.

CREATE OR REPLACE FUNCTION public.prevent_quality_verification_mutation()
    RETURNS TRIGGER
    LANGUAGE plpgsql
    SECURITY INVOKER
    SET search_path = pg_catalog, pg_temp
AS $$
BEGIN

    IF TG_OP = 'DELETE' THEN

        IF public.sandbox_cleanup_permitted(
            OLD.organization_id
        ) THEN

            RETURN OLD;

        END IF;

    END IF;

    RAISE EXCEPTION
        'Completed quality verification records are immutable'
        USING ERRCODE = '23514';

END;
$$;


-- Sandbox-only historical deletion exception.

CREATE OR REPLACE FUNCTION public.prevent_dispatch_authorization_mutation()
    RETURNS TRIGGER
    LANGUAGE plpgsql
    SECURITY INVOKER
    SET search_path = pg_catalog, pg_temp
AS $$
BEGIN

    IF TG_OP = 'DELETE' THEN

        IF public.sandbox_cleanup_permitted(
            OLD.organization_id
        ) THEN

            RETURN OLD;

        END IF;

    END IF;

    RAISE EXCEPTION
        'Dispatch authorization records are immutable'
        USING ERRCODE = '23514';

END;
$$;


-- ============================================================
-- Atomically terminate and remove a sandbox workspace.
-- ============================================================

CREATE FUNCTION public.terminate_sandbox_workspace(
    p_session_id UUID,
    p_organization_id UUID
)
    RETURNS BOOLEAN
    LANGUAGE plpgsql
    SECURITY DEFINER
    SET search_path = pg_catalog, pg_temp
AS $$
DECLARE

    v_workspace public.sandbox_workspaces%ROWTYPE;

    v_previous_organization TEXT;
    v_previous_user TEXT;
    v_previous_membership TEXT;
    v_previous_cleanup TEXT;

BEGIN

    IF p_session_id IS NULL
        OR p_organization_id IS NULL THEN

        RAISE EXCEPTION
            'Sandbox termination requires session and organization'
            USING ERRCODE = '22023';

    END IF;

    IF current_setting('transaction_isolation')
        <> 'read committed' THEN

        RAISE EXCEPTION
            'Sandbox termination requires READ COMMITTED isolation'
            USING ERRCODE = '25000';

    END IF;

    -- Follow the same lock ordering as provisioning.

    PERFORM pg_advisory_xact_lock(
        hashtextextended(
            'charron:sandbox:session:' || p_session_id::TEXT,
            0
        )
    );

    PERFORM pg_advisory_xact_lock(
        public.sandbox_workspace_lock_key(
            p_organization_id
        )
    );

    -- Reject conflicting workspace identifiers.

    IF EXISTS (
        SELECT 1
        FROM public.sandbox_workspaces
        WHERE (
            session_id = p_session_id
            OR synthetic_organization_id = p_organization_id
        )
        AND NOT (
            session_id = p_session_id
            AND synthetic_organization_id = p_organization_id
        )
    ) OR EXISTS (
        SELECT 1
        FROM public.sandbox_workspace_tombstones
        WHERE (
            session_id = p_session_id
            OR synthetic_organization_id = p_organization_id
        )
        AND NOT (
            session_id = p_session_id
            AND synthetic_organization_id = p_organization_id
        )
    ) THEN

        RAISE EXCEPTION
            'Conflicting sandbox termination identifiers'
            USING ERRCODE = '23514';

    END IF;

    -- Successful termination retries are harmless.

    IF EXISTS (
        SELECT 1
        FROM public.sandbox_workspace_tombstones
        WHERE session_id = p_session_id
          AND synthetic_organization_id = p_organization_id
    ) THEN

        IF EXISTS (
            SELECT 1
            FROM public.sandbox_workspaces
            WHERE session_id = p_session_id
        ) THEN

            RAISE EXCEPTION
                'Inconsistent sandbox termination state'
                USING ERRCODE = '23514';

        END IF;

        RETURN TRUE;

    END IF;

    SELECT *
    INTO v_workspace
    FROM public.sandbox_workspaces
    WHERE session_id = p_session_id
      AND synthetic_organization_id = p_organization_id
    FOR UPDATE;

    IF NOT FOUND THEN

        -- Cancellation before provisioning must also prevent
        -- delayed provisioning requests from recreating data.

        INSERT INTO public.sandbox_workspace_tombstones (
            session_id,
            synthetic_organization_id
        )
        VALUES (
            p_session_id,
            p_organization_id
        );

        RETURN TRUE;

    END IF;

    -- Establish the termination marker atomically.

    INSERT INTO public.sandbox_workspace_tombstones (
        session_id,
        synthetic_organization_id
    )
    VALUES (
        p_session_id,
        p_organization_id
    );

    -- Preserve any existing connection-local settings.

    v_previous_organization :=
        current_setting('charron.organization_id', true);

    v_previous_user :=
        current_setting('charron.user_id', true);

    v_previous_membership :=
        current_setting('charron.membership_id', true);

    v_previous_cleanup :=
        current_setting('charron.sandbox_cleanup', true);

    -- Establish the targeted workspace context.
    -- Forced row-level security remains enabled.

    PERFORM set_config(
        'charron.organization_id',
        p_organization_id::TEXT,
        true
    );

    PERFORM set_config(
        'charron.user_id',
        v_workspace.synthetic_user_id::TEXT,
        true
    );

    PERFORM set_config(
        'charron.membership_id',
        v_workspace.synthetic_membership_id::TEXT,
        true
    );

    PERFORM set_config(
        'charron.sandbox_cleanup',
        p_organization_id::TEXT,
        true
    );

    -- ========================================================
    -- Historical movement records
    -- ========================================================

    DELETE FROM public.movement_dispatch_authorizations
    WHERE organization_id = p_organization_id;

    DELETE FROM public.movement_quality_verifications
    WHERE organization_id = p_organization_id;

    DELETE FROM public.manifest_lifecycle_events
    WHERE organization_id = p_organization_id;

    DELETE FROM public.movement_manifests
    WHERE organization_id = p_organization_id;

    -- ========================================================
    -- Loading and movement records
    -- ========================================================

    DELETE FROM public.loading_plan_arrangements
    WHERE organization_id = p_organization_id;

    DELETE FROM public.loading_plan_cargo
    WHERE organization_id = p_organization_id;

    DELETE FROM public.loading_plans
    WHERE organization_id = p_organization_id;

    DELETE FROM public.movement_equipment_assignments
    WHERE organization_id = p_organization_id;

    DELETE FROM public.movements
    WHERE organization_id = p_organization_id;

    -- ========================================================
    -- Equipment history and configuration
    -- ========================================================

    DELETE FROM public.equipment_modification_events
    WHERE organization_id = p_organization_id;

    DELETE FROM public.equipment_modifications
    WHERE organization_id = p_organization_id;

    DELETE FROM public.equipment_configuration_capabilities
    WHERE organization_id = p_organization_id;

    DELETE FROM public.equipment_configurations
    WHERE organization_id = p_organization_id;

    DELETE FROM public.equipment_cargo_spaces
    WHERE organization_id = p_organization_id;

    DELETE FROM public.equipment_vin_decodes
    WHERE organization_id = p_organization_id;

    DELETE FROM public.equipment_specifications
    WHERE organization_id = p_organization_id;

    DELETE FROM public.equipment_capabilities
    WHERE organization_id = p_organization_id;

    DELETE FROM public.equipment
    WHERE organization_id = p_organization_id;

    -- ========================================================
    -- Cargo records
    -- ========================================================

    DELETE FROM public.cargo
    WHERE organization_id = p_organization_id;

    -- ========================================================
    -- Workspace metadata and synthetic identities
    -- ========================================================

    DELETE FROM public.sandbox_workspaces
    WHERE session_id = p_session_id
      AND synthetic_organization_id = p_organization_id;

    DELETE FROM public.organization_memberships
    WHERE id = v_workspace.synthetic_membership_id
      AND organization_id = p_organization_id
      AND user_id = v_workspace.synthetic_user_id;

    DELETE FROM public.users
    WHERE id = v_workspace.synthetic_user_id;

    DELETE FROM public.organizations
    WHERE id = p_organization_id;

    -- Restore previous transaction-local settings.

    PERFORM set_config(
        'charron.organization_id',
        COALESCE(v_previous_organization, ''),
        true
    );

    PERFORM set_config(
        'charron.user_id',
        COALESCE(v_previous_user, ''),
        true
    );

    PERFORM set_config(
        'charron.membership_id',
        COALESCE(v_previous_membership, ''),
        true
    );

    PERFORM set_config(
        'charron.sandbox_cleanup',
        COALESCE(v_previous_cleanup, ''),
        true
    );

    RETURN TRUE;

END;
$$;

REVOKE ALL
    ON FUNCTION public.terminate_sandbox_workspace(
        UUID,
        UUID
    )
    FROM PUBLIC;
