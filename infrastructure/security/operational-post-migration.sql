\set ON_ERROR_STOP on

BEGIN;

-- Remove existing runtime table and sequence grants.
-- Reapply only the explicitly approved permissions.

REVOKE ALL PRIVILEGES
    ON ALL TABLES IN SCHEMA public
    FROM :"runtime_user";

REVOKE ALL PRIVILEGES
    ON ALL SEQUENCES IN SCHEMA public
    FROM :"runtime_user";

-- ==================================================
-- External authentication audit timestamp
-- Column-level UPDATE only
-- ==================================================

GRANT UPDATE (last_authenticated_at)
    ON TABLE public.user_external_identities
    TO :"runtime_user";

-- Prevent unintended access through PUBLIC grants.

REVOKE ALL PRIVILEGES
    ON ALL TABLES IN SCHEMA public
    FROM PUBLIC;

REVOKE ALL PRIVILEGES
    ON ALL SEQUENCES IN SCHEMA public
    FROM PUBLIC;

-- Remove implicit application function permissions.

REVOKE ALL PRIVILEGES
    ON ALL FUNCTIONS IN SCHEMA public
    FROM PUBLIC, :"runtime_user";

-- Prevent future functions from inheriting PUBLIC execution.

ALTER DEFAULT PRIVILEGES
    FOR ROLE :"migration_user"
    REVOKE EXECUTE ON FUNCTIONS FROM PUBLIC;

-- Prevent inherited temporary table creation.

SELECT format(
    'REVOKE TEMPORARY ON DATABASE %I FROM PUBLIC',
    current_database()
)
\gexec

-- Preserve temporary table access for migration and runtime.

SELECT format(
    'GRANT TEMPORARY ON DATABASE %I TO %I, %I',
    current_database(),
    :'migration_user',
    :'runtime_user'
)
\gexec

-- Explicit operational function dependencies.

GRANT EXECUTE ON FUNCTION
    public.current_organization_id(),
    public.current_user_id(),
    public.current_membership_id(),
    public.operational_resource_lock_key(TEXT, UUID),
    public.acquire_operational_resource_locks(BIGINT[], BOOLEAN),
    public.increment_equipment_movement_revisions(UUID)
    TO :"runtime_user";

-- Runtime schema access.

GRANT USAGE ON SCHEMA public
    TO :"runtime_user";

REVOKE CREATE ON SCHEMA public
    FROM :"runtime_user";

-- ==================================================
-- Mutable operational tables
-- SELECT, INSERT, UPDATE, DELETE
-- ==================================================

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

-- Shared geographic reference data is read-only.

GRANT SELECT ON TABLE
    public.geographic_reference_locations
    TO :"runtime_user";

-- ==================================================
-- Historical and append-only operational tables
-- SELECT, INSERT
-- ==================================================

GRANT SELECT, INSERT ON TABLE
    public.equipment_modification_events,
    public.manifest_lifecycle_events,
    public.movement_dispatch_authorizations,
    public.movement_manifests,
    public.movement_quality_verifications
    TO :"runtime_user";

-- ==================================================
-- Identity and organizational tables
-- SELECT only
-- ==================================================

GRANT SELECT ON TABLE
    public.users,
    public.user_password_credentials,
    public.user_external_identities,
    public.organizations,
    public.organization_memberships,
    public.organization_profiles,
    public.organization_registrations
    TO :"runtime_user";

-- ==================================================
-- Administrative and external source tables
-- No runtime access
-- ==================================================

REVOKE ALL PRIVILEGES ON TABLE
    public.external_source_records,
    public.flyway_schema_history,
    public.organization_creation_authorizations
    FROM :"runtime_user";


-- ==================================================
-- Organization onboarding
-- Controlled provisioning operation
-- ==================================================

REVOKE ALL
    ON FUNCTION public.create_organization(
    UUID,
    TEXT,
    JSONB,
    JSONB
    )
    FROM PUBLIC;

GRANT EXECUTE
    ON FUNCTION public.create_organization(
    UUID,
    TEXT,
    JSONB,
    JSONB
    )
    TO :"runtime_user";

-- ==================================================
-- Individual account registration
-- Controlled identity provisioning operation
-- ==================================================

REVOKE ALL
    ON FUNCTION public.register_individual_account(
    TEXT,
    TEXT,
    TEXT,
    TEXT,
    TEXT
    )
    FROM PUBLIC;

GRANT EXECUTE
    ON FUNCTION public.register_individual_account(
    TEXT,
    TEXT,
    TEXT,
    TEXT,
    TEXT
    )
    TO :"runtime_user";

-- ==================================================
-- Organization creation authorization evaluation
-- ==================================================

REVOKE ALL
    ON FUNCTION public.can_create_organization(UUID)
    FROM PUBLIC;

GRANT EXECUTE
    ON FUNCTION public.can_create_organization(UUID)
    TO :"runtime_user";
COMMIT;

\echo Operational post-migration provisioning complete.

-- Display effective runtime table permissions.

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