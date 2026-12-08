-- ============================================================
-- CHARRON V37
-- Enforce operational organizational ownership immutability
-- ============================================================


-- ============================================================
-- 1. Prevent changes to established organizational ownership
-- ============================================================

CREATE FUNCTION prevent_organizational_ownership_change()
    RETURNS TRIGGER
    LANGUAGE plpgsql
    SECURITY INVOKER
    SET search_path = pg_catalog, public
AS $$
BEGIN
    IF NEW.organization_id IS DISTINCT FROM OLD.organization_id THEN

        RAISE EXCEPTION
            'Organizational ownership cannot be changed for %',
            TG_TABLE_NAME
            USING ERRCODE = '23514';

    END IF;

    RETURN NEW;
END;
$$;


-- ============================================================
-- 2. Apply ownership protection to operational tables
-- ============================================================

DO $$
    DECLARE
        table_name TEXT;
    BEGIN
        FOREACH table_name IN ARRAY ARRAY[
            'equipment',
            'cargo',
            'movements',
            'movement_equipment_assignments',
            'loading_plans',
            'loading_plan_cargo',
            'equipment_capabilities',
            'equipment_cargo_spaces',
            'equipment_configurations',
            'equipment_configuration_capabilities',
            'equipment_modifications',
            'equipment_modification_events',
            'equipment_specifications',
            'equipment_vin_decodes',
            'loading_plan_arrangements',
            'movement_manifests',
            'manifest_lifecycle_events',
            'movement_quality_verifications',
            'movement_dispatch_authorizations'
            ]
            LOOP
                EXECUTE format(
                        'CREATE TRIGGER trg_00_prevent_organization_change
                         BEFORE UPDATE ON public.%I
                         FOR EACH ROW
                         WHEN (
                             OLD.organization_id IS DISTINCT FROM
                             NEW.organization_id
                         )
                         EXECUTE FUNCTION
                             public.prevent_organizational_ownership_change()',
                        table_name
                        );
            END LOOP;
    END;
$$;