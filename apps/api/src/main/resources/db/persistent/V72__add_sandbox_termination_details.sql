-- ============================================================
-- CHARRON V72
--
-- Resolve authoritative sandbox session information after
-- an authorized termination request.
--
-- Preserve the existing Boolean termination contract and
-- lifecycle privilege boundaries.
-- ============================================================

CREATE FUNCTION public.request_sandbox_termination_details(
    p_user_id UUID,
    p_authentication_session_binding UUID,
    p_session_id UUID
)
    RETURNS SETOF public.sandbox_sessions
    LANGUAGE plpgsql
    VOLATILE
    SECURITY DEFINER
    SET search_path = pg_catalog, pg_temp
AS $$
BEGIN

    -- Delegate authorization, locking, and the lifecycle
    -- transition to the existing termination function.

    IF public.request_sandbox_termination(
            p_user_id,
            p_authentication_session_binding,
            p_session_id
       ) IS DISTINCT FROM TRUE THEN

        RETURN;

    END IF;

    -- Return only the session associated with the
    -- authenticated termination request.
    --
    -- The underlying termination function acquires the
    -- session row lock within the same transaction.

    RETURN QUERY

        SELECT session.*
        FROM public.sandbox_sessions session

        WHERE session.id = p_session_id

          AND session.user_id = p_user_id

          AND session.authentication_session_binding
            = p_authentication_session_binding

          AND session.status IN (
                                 'TERMINATING',
                                 'TERMINATED'
            );

END;
$$;


-- ============================================================
-- Deny execution until explicit security provisioning.
-- ============================================================

REVOKE ALL ON FUNCTION
    public.request_sandbox_termination_details(
    UUID,
    UUID,
    UUID
    )
    FROM PUBLIC;