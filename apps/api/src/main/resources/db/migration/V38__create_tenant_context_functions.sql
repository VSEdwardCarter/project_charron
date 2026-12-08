-- ============================================================
-- V38: Database tenant context functions
--
-- Resolve transaction-local application identity.
-- Missing or empty context returns NULL.
-- Invalid UUID context raises an error.
-- ============================================================

CREATE FUNCTION public.current_organization_id()
    RETURNS UUID
    LANGUAGE SQL
    STABLE
    SECURITY INVOKER
    SET search_path = pg_catalog
AS $$
SELECT NULLIF(
               current_setting('charron.organization_id', true),
               ''
       )::UUID;
$$;


CREATE FUNCTION public.current_user_id()
    RETURNS UUID
    LANGUAGE SQL
    STABLE
    SECURITY INVOKER
    SET search_path = pg_catalog
AS $$
SELECT NULLIF(
               current_setting('charron.user_id', true),
               ''
       )::UUID;
$$;


CREATE FUNCTION public.current_membership_id()
    RETURNS UUID
    LANGUAGE SQL
    STABLE
    SECURITY INVOKER
    SET search_path = pg_catalog
AS $$
SELECT NULLIF(
               current_setting('charron.membership_id', true),
               ''
       )::UUID;
$$;


COMMENT ON FUNCTION public.current_organization_id()
    IS 'Returns the transaction-local application organization identifier.';


COMMENT ON FUNCTION public.current_user_id()
    IS 'Returns the transaction-local application user identifier.';


COMMENT ON FUNCTION public.current_membership_id()
    IS 'Returns the transaction-local application membership identifier.';