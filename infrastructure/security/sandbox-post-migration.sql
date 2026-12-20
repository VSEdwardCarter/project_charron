\set ON_ERROR_STOP on

BEGIN;

-- ============================================================
-- Sandbox database security
-- ============================================================

-- Remove existing runtime privileges.

REVOKE ALL PRIVILEGES
    ON ALL TABLES IN SCHEMA public
    FROM :"runtime_user";

REVOKE ALL PRIVILEGES
    ON ALL SEQUENCES IN SCHEMA public
    FROM :"runtime_user";

REVOKE ALL PRIVILEGES
    ON ALL FUNCTIONS IN SCHEMA public
    FROM :"runtime_user";

-- Remove inherited PUBLIC privileges.

REVOKE ALL PRIVILEGES
    ON ALL TABLES IN SCHEMA public
    FROM PUBLIC;

REVOKE ALL PRIVILEGES
    ON ALL SEQUENCES IN SCHEMA public
    FROM PUBLIC;

REVOKE ALL PRIVILEGES
    ON ALL FUNCTIONS IN SCHEMA public
    FROM PUBLIC;

-- ============================================================
-- Database access
-- ============================================================

SELECT format(
               'REVOKE CONNECT, TEMPORARY ON DATABASE %I FROM PUBLIC',
               current_database()
       )
\gexec

SELECT format(
               'GRANT CONNECT ON DATABASE %I TO %I, %I',
               current_database(),
               :'migration_user',
               :'runtime_user'
       )
\gexec

SELECT format(
               'REVOKE CREATE, TEMPORARY ON DATABASE %I FROM %I',
               current_database(),
               :'runtime_user'
       )
\gexec

-- ============================================================
-- Schema access
-- ============================================================

REVOKE CREATE ON SCHEMA public FROM PUBLIC;

REVOKE ALL PRIVILEGES
    ON SCHEMA public
    FROM :"runtime_user";

GRANT USAGE ON SCHEMA public
    TO :"runtime_user";

-- ============================================================
-- Future migration object defaults
-- ============================================================

ALTER DEFAULT PRIVILEGES
    FOR ROLE :"migration_user"
    REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC;

-- ============================================================
-- Mutable operational tables
-- ============================================================

GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE
    public.cargo,
    public.equipment,
    public.equipment_capabilities,
    public.equipment_cargo_spaces,
    public.equipment_configuration_capabilities,
    public.equipment_configurations,
    public.equipment_modifications,
    public.equipment_specifications,
    public.equipment_vin_decodes,
    public.loading_plan_arrangements,
    public.loading_plan_cargo,
    public.loading_plans,
    public.movement_equipment_assignments,
    public.movements,
    public.operational_locations,
    public.shipments,
    public.shipment_cargo
    TO :"runtime_user";

-- Commercial counterparty maintenance.
-- Historical references must not be removed by runtime.

GRANT SELECT, INSERT, UPDATE ON TABLE
    public.commercial_counterparties
    TO :"runtime_user";

REVOKE DELETE, TRUNCATE ON TABLE
    public.commercial_counterparties
    FROM :"runtime_user";

-- Versioned commercial transportation records.
-- Application services create complete agreement revisions
-- transactionally and never modify recorded revisions.

GRANT SELECT, INSERT ON TABLE
    public.shipment_commercial_agreements,
    public.shipment_commercial_parties,
    public.shipment_commercial_compensation
    TO :"runtime_user";

REVOKE UPDATE, DELETE, TRUNCATE ON TABLE
    public.shipment_commercial_agreements,
    public.shipment_commercial_parties,
    public.shipment_commercial_compensation
    FROM :"runtime_user";

-- Organizational geographic compatibility policy.
-- Runtime deletion is not permitted.

GRANT SELECT, INSERT, UPDATE ON TABLE
    public.geographic_compatibility_policies
    TO :"runtime_user";

REVOKE DELETE ON TABLE
    public.geographic_compatibility_policies
    FROM :"runtime_user";

-- Organization and location handling duration profiles.
-- Runtime deletion is not permitted.

GRANT SELECT, INSERT, UPDATE ON TABLE
    public.handling_duration_profiles
    TO :"runtime_user";

REVOKE DELETE, TRUNCATE ON TABLE
    public.handling_duration_profiles
    FROM :"runtime_user";

-- Organization travel estimation policies.
-- Runtime deletion is not permitted.

GRANT SELECT, INSERT, UPDATE ON TABLE
    public.travel_estimation_policies
    TO :"runtime_user";

REVOKE DELETE, TRUNCATE ON TABLE
    public.travel_estimation_policies
    FROM :"runtime_user";

-- Shared geographic reference data is read-only.

GRANT SELECT ON TABLE
    public.geographic_reference_locations
    TO :"runtime_user";

-- ============================================================
-- Immutable operational history
-- ============================================================

GRANT SELECT, INSERT ON TABLE
    public.equipment_modification_events,
    public.manifest_lifecycle_events,
    public.movement_dispatch_authorizations,
    public.movement_manifests,
    public.movement_quality_verifications
    TO :"runtime_user";

-- ============================================================
-- Tenant context functions
-- ============================================================

-- Protected tenant context privileges are configured
-- by sandbox-authorization-post-migration.sql.

-- ============================================================
-- Operational function dependencies
-- ============================================================

GRANT EXECUTE ON FUNCTION
    public.operational_resource_lock_key(TEXT, UUID),
    public.acquire_operational_resource_locks(BIGINT[], BOOLEAN),
    public.increment_equipment_movement_revisions(UUID)
    TO :"runtime_user";

-- ============================================================
-- Prohibited identity and onboarding functions
-- ============================================================

REVOKE ALL ON FUNCTION
    public.create_organization(UUID, TEXT, JSONB, JSONB),
    public.register_individual_account(
    TEXT, TEXT, TEXT, TEXT, TEXT
    ),
    public.can_create_organization(UUID)
    FROM PUBLIC, :"runtime_user";

-- Identity, credential, organization administration, external
-- source and Flyway tables intentionally receive no grants.

-- Legacy workspace admission is internal only.
-- Operational admission requires protected authorization.

REVOKE ALL ON FUNCTION
    public.authorize_sandbox_transaction(UUID, UUID, UUID)
    FROM PUBLIC, :"runtime_user";

COMMIT;

\echo Sandbox post-migration provisioning complete.

-- ============================================================
-- Display effective runtime table privileges
-- ============================================================

SELECT
    c.relname AS table_name,
    has_table_privilege(
:'runtime_user', c.oid, 'SELECT'
) AS can_select,
has_table_privilege(
:'runtime_user', c.oid, 'INSERT'
) AS can_insert,
has_table_privilege(
:'runtime_user', c.oid, 'UPDATE'
) AS can_update,
has_table_privilege(
:'runtime_user', c.oid, 'DELETE'
) AS can_delete,
has_table_privilege(
:'runtime_user', c.oid, 'TRUNCATE'
) AS can_truncate,
c.relrowsecurity AS rls_enabled,
c.relforcerowsecurity AS rls_forced
FROM pg_class c
JOIN pg_namespace n
ON n.oid = c.relnamespace
WHERE n.nspname = 'public'
AND c.relkind IN ('r', 'p')
ORDER BY c.relname;

-- ============================================================
-- Display effective runtime function privileges
-- ============================================================

SELECT
    p.proname AS function_name,
    pg_get_function_identity_arguments(p.oid) AS arguments,
    p.prosecdef AS security_definer,
    has_function_privilege(
            :'runtime_user', p.oid, 'EXECUTE'
    ) AS can_execute
FROM pg_proc p
         JOIN pg_namespace n
              ON n.oid = p.pronamespace
WHERE n.nspname = 'public'
ORDER BY p.proname;