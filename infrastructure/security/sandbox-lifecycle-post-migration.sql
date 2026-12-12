\set ON_ERROR_STOP on

BEGIN;

-- Deny direct table access.

REVOKE ALL PRIVILEGES
    ON ALL TABLES IN SCHEMA public
    FROM :"lifecycle_user";

REVOKE ALL PRIVILEGES
    ON ALL SEQUENCES IN SCHEMA public
    FROM :"lifecycle_user";

REVOKE ALL PRIVILEGES
    ON ALL FUNCTIONS IN SCHEMA public
    FROM :"lifecycle_user";

-- Grant only approved lifecycle operations.

GRANT EXECUTE
    ON FUNCTION public.provision_sandbox_workspace(
    UUID,
    UUID,
    UUID,
    UUID,
    TIMESTAMPTZ
    )
    TO :"lifecycle_user";

-- Cleanup privileges will be added when the controlled
-- workspace termination function is implemented.

-- Authorize controlled workspace termination.

GRANT EXECUTE ON FUNCTION
    public.terminate_sandbox_workspace(UUID, UUID)
    TO :"lifecycle_user";

COMMIT;

\echo Sandbox lifecycle privileges configured.
