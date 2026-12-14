\set ON_ERROR_STOP on

BEGIN;

-- ============================================================
-- Remove direct issuer privileges
-- ============================================================

REVOKE ALL PRIVILEGES
    ON ALL TABLES IN SCHEMA public
    FROM :"issuer_user";

REVOKE ALL PRIVILEGES
    ON ALL SEQUENCES IN SCHEMA public
    FROM :"issuer_user";

REVOKE ALL PRIVILEGES
    ON ALL FUNCTIONS IN SCHEMA public
    FROM :"issuer_user";


-- ============================================================
-- Protect authorization infrastructure
-- ============================================================

REVOKE ALL ON TABLE
    public.sandbox_transaction_authorizations,
    public.sandbox_authorization_configuration
    FROM
    PUBLIC,
    :"runtime_user",
    :"lifecycle_user",
    :"issuer_user";


-- ============================================================
-- Configure the authorized runtime account
-- ============================================================

INSERT INTO public.sandbox_authorization_configuration (
    singleton,
    runtime_role
)
VALUES (
           TRUE,
           :'runtime_user'
       )
ON CONFLICT (singleton)
    DO UPDATE
    SET runtime_role = EXCLUDED.runtime_role;


-- ============================================================
-- Restrict internal functions
-- ============================================================

REVOKE ALL ON FUNCTION
    public.prevent_sandbox_authorization_update()
    FROM
    PUBLIC,
    :"runtime_user",
    :"lifecycle_user",
    :"issuer_user";


-- ============================================================
-- Trusted authorization issuance
-- ============================================================

REVOKE ALL ON FUNCTION
    public.issue_sandbox_transaction_authorization(
    XID8,
    INTEGER,
    UUID,
    UUID,
    UUID,
    UUID
    )
    FROM
    PUBLIC,
    :"runtime_user",
    :"lifecycle_user",
    :"issuer_user";

GRANT EXECUTE ON FUNCTION
    public.issue_sandbox_transaction_authorization(
    XID8,
    INTEGER,
    UUID,
    UUID,
    UUID,
    UUID
    )
    TO :"issuer_user";


-- ============================================================
-- Operational transaction admission
-- ============================================================

REVOKE ALL ON FUNCTION
    public.admit_sandbox_transaction()
    FROM
    PUBLIC,
    :"runtime_user",
    :"lifecycle_user",
    :"issuer_user";

GRANT EXECUTE ON FUNCTION
    public.admit_sandbox_transaction()
    TO :"runtime_user";


-- ============================================================
-- Protected row-level security context
-- ============================================================

REVOKE ALL ON FUNCTION
    public.authorize_sandbox_transaction(UUID, UUID, UUID),
    public.sandbox_cleanup_permitted(UUID),
    public.resolve_sandbox_transaction_authorization(),
    public.resolve_admitted_sandbox_identity(),
    public.resolve_sandbox_context(),
    public.current_organization_id(),
    public.current_user_id(),
    public.current_membership_id()
    FROM
    PUBLIC,
    :"runtime_user",
    :"lifecycle_user",
    :"issuer_user";

GRANT EXECUTE ON FUNCTION
    public.resolve_admitted_sandbox_identity(),
    public.resolve_sandbox_context(),
    public.current_organization_id(),
    public.current_user_id(),
    public.current_membership_id()
    TO :"runtime_user";


-- ============================================================
-- Authorization maintenance
-- ============================================================

REVOKE ALL ON FUNCTION
    public.cleanup_sandbox_transaction_authorizations(INTEGER)
    FROM
    PUBLIC,
    :"runtime_user",
    :"lifecycle_user",
    :"issuer_user";

GRANT EXECUTE ON FUNCTION
    public.cleanup_sandbox_transaction_authorizations(INTEGER)
    TO :"lifecycle_user";

COMMIT;

\echo Sandbox authorization privileges configured.