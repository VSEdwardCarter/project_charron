-- ============================================================
-- CHARRON Sandbox Operational Function Search Paths
--
-- Ensure operational trigger dependencies resolve correctly
-- during restricted SECURITY DEFINER workspace cleanup.
-- ============================================================

-- Operational locking

ALTER FUNCTION public.acquire_operational_resource_locks(
    BIGINT[], BOOLEAN
    )
    SET search_path = pg_catalog, public, pg_temp;

-- Organizational ownership

ALTER FUNCTION public.derive_child_organizational_ownership()
    SET search_path = pg_catalog, public, pg_temp;

-- Operational revisions

ALTER FUNCTION public.increment_equipment_movement_revisions(UUID)
    SET search_path = pg_catalog, public, pg_temp;

-- Equipment modification history

ALTER FUNCTION public.require_modification_recorded_event()
    SET search_path = pg_catalog, public, pg_temp;

-- Cargo synchronization

ALTER FUNCTION public.synchronize_cargo_association()
    SET search_path = pg_catalog, public, pg_temp;

ALTER FUNCTION public.synchronize_cargo_catalog_change()
    SET search_path = pg_catalog, public, pg_temp;

-- Equipment synchronization

ALTER FUNCTION public.synchronize_equipment_association()
    SET search_path = pg_catalog, public, pg_temp;

ALTER FUNCTION public.synchronize_equipment_catalog_change()
    SET search_path = pg_catalog, public, pg_temp;

ALTER FUNCTION public.synchronize_indirect_equipment_change()
    SET search_path = pg_catalog, public, pg_temp;

-- Operational revision tracking

ALTER FUNCTION public.track_cargo_catalog_change()
    SET search_path = pg_catalog, public, pg_temp;

ALTER FUNCTION public.track_direct_movement_change()
    SET search_path = pg_catalog, public, pg_temp;

ALTER FUNCTION public.track_equipment_catalog_change()
    SET search_path = pg_catalog, public, pg_temp;

ALTER FUNCTION public.track_indirect_equipment_change()
    SET search_path = pg_catalog, public, pg_temp;

ALTER FUNCTION public.track_loading_plan_child_change()
    SET search_path = pg_catalog, public, pg_temp;

ALTER FUNCTION public.track_movement_operational_change()
    SET search_path = pg_catalog, public, pg_temp;

-- Operational validation

ALTER FUNCTION public.validate_dispatch_authorization_manifest()
    SET search_path = pg_catalog, public, pg_temp;

ALTER FUNCTION public.validate_modification_recorded_timestamps()
    SET search_path = pg_catalog, public, pg_temp;

ALTER FUNCTION public.validate_modification_removal_chronology()
    SET search_path = pg_catalog, public, pg_temp;