-- ============================================================
-- V57: Sandbox entitlement authorization
--
-- Establish authoritative workspace entitlement while
-- retaining authentication and sandbox session row locks.
--
-- The caller must retain the persistent transaction until
-- sandbox authorization issuance and admission complete.
-- ============================================================

CREATE FUNCTION public.lock_sandbox_transaction_entitlement(
    p_user_id UUID,
    p_authentication_session_binding UUID,
    p_session_id UUID
)
    RETURNS TABLE (
                      session_id UUID,
                      synthetic_user_id UUID,
                      synthetic_organization_id UUID,
                      synthetic_membership_id UUID,
                      expires_at TIMESTAMPTZ
                  )
    LANGUAGE plpgsql
    VOLATILE
    SECURITY DEFINER
    SET search_path = pg_catalog, pg_temp
AS $$
DECLARE

    v_session public.sandbox_sessions%ROWTYPE;

BEGIN

    IF p_user_id IS NULL
        OR p_authentication_session_binding IS NULL
        OR p_session_id IS NULL THEN

        RETURN;

    END IF;

    IF current_setting('transaction_isolation')
        <> 'read committed' THEN

        RAISE EXCEPTION
            'Sandbox entitlement requires READ COMMITTED isolation'
            USING ERRCODE = '25000';

    END IF;

    -- ========================================================
    -- Lock authentication first.
    --
    -- Reuse the existing V54 authentication authority.
    -- ========================================================

    IF NOT public.lock_valid_authentication_session(
            p_user_id,
            p_authentication_session_binding
           ) THEN

        RETURN;

    END IF;

    -- ========================================================
    -- Lock the sandbox session second.
    --
    -- Prevent concurrent explicit workspace termination
    -- from changing entitlement during admission.
    -- ========================================================

    SELECT session.*
    INTO v_session
    FROM public.sandbox_sessions session
    WHERE session.id = p_session_id

      AND session.user_id = p_user_id

      AND session.authentication_session_binding =
          p_authentication_session_binding

        FOR UPDATE;

    IF NOT FOUND THEN

        RETURN;

    END IF;

    -- ========================================================
    -- Reuse authoritative workspace resolution after
    -- acquiring both locks.
    -- ========================================================

    SELECT resolved.*
    INTO v_session
    FROM public.resolve_sandbox_session(
                 p_user_id,
                 p_authentication_session_binding,
                 p_session_id
         ) resolved;

    IF NOT FOUND THEN

        RETURN;

    END IF;

    -- Return only the information required by the
    -- sandbox transaction authorization issuer.

    RETURN QUERY

        SELECT
            v_session.id,
            v_session.synthetic_user_id,
            v_session.synthetic_organization_id,
            v_session.synthetic_membership_id,
            v_session.expires_at;

END;
$$;


REVOKE ALL ON FUNCTION
    public.lock_sandbox_transaction_entitlement(
    UUID,
    UUID,
    UUID
    )
    FROM PUBLIC;


COMMENT ON FUNCTION
    public.lock_sandbox_transaction_entitlement(
    UUID,
    UUID,
    UUID
    )
    IS 'Validates sandbox entitlement while retaining authentication and workspace session locks for coordinated transaction admission.';