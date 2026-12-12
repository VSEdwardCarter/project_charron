\set ON_ERROR_STOP on

BEGIN;

-- Deny direct lifecycle access to application tables.

REVOKE ALL PRIVILEGES
    ON ALL TABLES IN SCHEMA public
    FROM :"lifecycle_user";

REVOKE ALL PRIVILEGES
    ON ALL SEQUENCES IN SCHEMA public
    FROM :"lifecycle_user";

REVOKE ALL PRIVILEGES
    ON ALL FUNCTIONS IN SCHEMA public
    FROM :"lifecycle_user";

-- Neither account receives direct session registry access.

REVOKE ALL PRIVILEGES
    ON TABLE public.sandbox_sessions
    FROM PUBLIC, :"runtime_user", :"lifecycle_user";

-- Reset sandbox function permissions before applying
-- the explicit execution allowlist.

REVOKE ALL ON FUNCTION
    public.reserve_sandbox_session(UUID, UUID),
    public.resolve_sandbox_session(UUID, UUID, UUID),
    public.activate_sandbox_session(UUID),
    public.request_sandbox_termination(UUID, UUID, UUID),
    public.force_sandbox_termination(UUID),
    public.confirm_sandbox_termination(UUID),
    public.expire_sandbox_sessions(),
    public.terminate_sandboxes_for_authentication_session(UUID),
    public.find_pending_sandbox_sessions(INTEGER)
    FROM PUBLIC, :"runtime_user", :"lifecycle_user";

-- ============================================================
-- Ordinary authenticated runtime operations
-- ============================================================

GRANT EXECUTE ON FUNCTION
    public.reserve_sandbox_session(UUID, UUID),
    public.resolve_sandbox_session(UUID, UUID, UUID),
    public.request_sandbox_termination(UUID, UUID, UUID)
    TO :"runtime_user";

-- ============================================================
-- Privileged lifecycle operations
-- ============================================================

GRANT EXECUTE ON FUNCTION
    public.activate_sandbox_session(UUID),
    public.force_sandbox_termination(UUID),
    public.confirm_sandbox_termination(UUID),
    public.expire_sandbox_sessions(),
    public.terminate_sandboxes_for_authentication_session(UUID),
    public.find_pending_sandbox_sessions(INTEGER)
    TO :"lifecycle_user";

COMMIT;

\echo Persistent lifecycle privileges configured.