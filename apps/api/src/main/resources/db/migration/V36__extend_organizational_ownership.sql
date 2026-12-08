-- ============================================================
-- CHARRON V36
-- Extend organizational ownership to operational child tables
-- ============================================================


-- ============================================================
-- 1. Introduce organizational ownership
-- ============================================================

ALTER TABLE equipment_capabilities
    ADD COLUMN organization_id UUID;

ALTER TABLE equipment_cargo_spaces
    ADD COLUMN organization_id UUID;

ALTER TABLE equipment_configurations
    ADD COLUMN organization_id UUID;

ALTER TABLE equipment_configuration_capabilities
    ADD COLUMN organization_id UUID;

ALTER TABLE equipment_modifications
    ADD COLUMN organization_id UUID;

ALTER TABLE equipment_modification_events
    ADD COLUMN organization_id UUID;

ALTER TABLE equipment_specifications
    ADD COLUMN organization_id UUID;

ALTER TABLE equipment_vin_decodes
    ADD COLUMN organization_id UUID;

ALTER TABLE loading_plan_arrangements
    ADD COLUMN organization_id UUID;

ALTER TABLE movement_manifests
    ADD COLUMN organization_id UUID;

ALTER TABLE manifest_lifecycle_events
    ADD COLUMN organization_id UUID;

ALTER TABLE movement_quality_verifications
    ADD COLUMN organization_id UUID;

ALTER TABLE movement_dispatch_authorizations
    ADD COLUMN organization_id UUID;


-- ============================================================
-- 2. Backfill existing organizational ownership
--
-- Preserve historical information and operational revisions.
-- Temporarily suspend only affected business triggers,
-- retaining foreign key enforcement and original trigger states.
-- ============================================================

DO $$
    DECLARE
        relationship RECORD;
        affected_trigger RECORD;
        disabled_triggers TEXT[];
        trigger_name TEXT;
    BEGIN
        FOR relationship IN
            SELECT *
            FROM (
                     VALUES
                         ('equipment_capabilities',
                          'equipment', 'equipment_id'),

                         ('equipment_cargo_spaces',
                          'equipment', 'equipment_id'),

                         ('equipment_configurations',
                          'equipment', 'equipment_id'),

                         ('equipment_modifications',
                          'equipment', 'equipment_id'),

                         ('equipment_specifications',
                          'equipment', 'equipment_id'),

                         ('equipment_vin_decodes',
                          'equipment', 'equipment_id'),

                         ('equipment_configuration_capabilities',
                          'equipment_configurations', 'configuration_id'),

                         ('equipment_modification_events',
                          'equipment_modifications', 'modification_id'),

                         ('loading_plan_arrangements',
                          'loading_plans', 'loading_plan_id'),

                         ('movement_manifests',
                          'movements', 'movement_id'),

                         ('manifest_lifecycle_events',
                          'movement_manifests', 'manifest_id'),

                         ('movement_quality_verifications',
                          'movement_manifests', 'manifest_id'),

                         ('movement_dispatch_authorizations',
                          'movements', 'movement_id')

                 ) AS relationships(
                                    child_table,
                                    parent_table,
                                    parent_column
                )
            LOOP
                disabled_triggers := ARRAY[]::TEXT[];

                FOR affected_trigger IN
                    SELECT t.tgname
                    FROM pg_trigger t
                             JOIN pg_class c
                                  ON c.oid = t.tgrelid
                             JOIN pg_namespace n
                                  ON n.oid = c.relnamespace
                    WHERE n.nspname = 'public'
                      AND c.relname = relationship.child_table
                      AND NOT t.tgisinternal
                      AND t.tgenabled = 'O'
                      AND (t.tgtype::integer & 16) <> 0
                    LOOP
                        EXECUTE format(
                                'ALTER TABLE public.%I DISABLE TRIGGER %I',
                                relationship.child_table,
                                affected_trigger.tgname
                                );

                        disabled_triggers := array_append(
                                disabled_triggers,
                                affected_trigger.tgname::TEXT
                                             );
                    END LOOP;

                EXECUTE format(
                        'UPDATE public.%I child
                         SET organization_id = parent.organization_id
                         FROM public.%I parent
                         WHERE child.%I = parent.id',
                        relationship.child_table,
                        relationship.parent_table,
                        relationship.parent_column
                        );

                FOREACH trigger_name IN ARRAY disabled_triggers
                    LOOP
                        EXECUTE format(
                                'ALTER TABLE public.%I ENABLE TRIGGER %I',
                                relationship.child_table,
                                trigger_name
                                );
                    END LOOP;

            END LOOP;
    END;
$$;


-- ============================================================
-- 3. Enforce mandatory organizational ownership
-- ============================================================

ALTER TABLE equipment_capabilities
    ALTER COLUMN organization_id SET NOT NULL;

ALTER TABLE equipment_cargo_spaces
    ALTER COLUMN organization_id SET NOT NULL;

ALTER TABLE equipment_configurations
    ALTER COLUMN organization_id SET NOT NULL;

ALTER TABLE equipment_configuration_capabilities
    ALTER COLUMN organization_id SET NOT NULL;

ALTER TABLE equipment_modifications
    ALTER COLUMN organization_id SET NOT NULL;

ALTER TABLE equipment_modification_events
    ALTER COLUMN organization_id SET NOT NULL;

ALTER TABLE equipment_specifications
    ALTER COLUMN organization_id SET NOT NULL;

ALTER TABLE equipment_vin_decodes
    ALTER COLUMN organization_id SET NOT NULL;

ALTER TABLE loading_plan_arrangements
    ALTER COLUMN organization_id SET NOT NULL;

ALTER TABLE movement_manifests
    ALTER COLUMN organization_id SET NOT NULL;

ALTER TABLE manifest_lifecycle_events
    ALTER COLUMN organization_id SET NOT NULL;

ALTER TABLE movement_quality_verifications
    ALTER COLUMN organization_id SET NOT NULL;

ALTER TABLE movement_dispatch_authorizations
    ALTER COLUMN organization_id SET NOT NULL;


-- ============================================================
-- 4. Establish composite parent keys
-- ============================================================

ALTER TABLE equipment_configurations
    ADD CONSTRAINT uq_configuration_organization_id
        UNIQUE (organization_id, id);

ALTER TABLE equipment_modifications
    ADD CONSTRAINT uq_modification_organization_id
        UNIQUE (organization_id, id);

ALTER TABLE movement_manifests
    ADD CONSTRAINT uq_manifest_organization_id
        UNIQUE (organization_id, id);


-- ============================================================
-- 5. Enforce organization-consistent equipment relationships
-- ============================================================

ALTER TABLE equipment_capabilities
    ADD CONSTRAINT fk_capability_organization_equipment
        FOREIGN KEY (organization_id, equipment_id)
            REFERENCES equipment (organization_id, id);

ALTER TABLE equipment_cargo_spaces
    ADD CONSTRAINT fk_cargo_space_organization_equipment
        FOREIGN KEY (organization_id, equipment_id)
            REFERENCES equipment (organization_id, id);

ALTER TABLE equipment_configurations
    ADD CONSTRAINT fk_configuration_organization_equipment
        FOREIGN KEY (organization_id, equipment_id)
            REFERENCES equipment (organization_id, id);

ALTER TABLE equipment_modifications
    ADD CONSTRAINT fk_modification_organization_equipment
        FOREIGN KEY (organization_id, equipment_id)
            REFERENCES equipment (organization_id, id);

ALTER TABLE equipment_specifications
    ADD CONSTRAINT fk_specification_organization_equipment
        FOREIGN KEY (organization_id, equipment_id)
            REFERENCES equipment (organization_id, id);

ALTER TABLE equipment_vin_decodes
    ADD CONSTRAINT fk_vin_decode_organization_equipment
        FOREIGN KEY (organization_id, equipment_id)
            REFERENCES equipment (organization_id, id);

ALTER TABLE equipment_configuration_capabilities
    ADD CONSTRAINT fk_capability_organization_configuration
        FOREIGN KEY (organization_id, configuration_id)
            REFERENCES equipment_configurations (organization_id, id);

ALTER TABLE equipment_modification_events
    ADD CONSTRAINT fk_event_organization_modification
        FOREIGN KEY (organization_id, modification_id)
            REFERENCES equipment_modifications (organization_id, id);


-- ============================================================
-- 6. Enforce organization-consistent loading relationships
-- ============================================================

ALTER TABLE loading_plan_arrangements
    ADD CONSTRAINT fk_arrangement_organization_plan
        FOREIGN KEY (organization_id, loading_plan_id)
            REFERENCES loading_plans (organization_id, id)
            ON DELETE CASCADE;


-- ============================================================
-- 7. Enforce organization-consistent movement relationships
-- ============================================================

ALTER TABLE movement_manifests
    ADD CONSTRAINT fk_manifest_organization_movement
        FOREIGN KEY (organization_id, movement_id)
            REFERENCES movements (organization_id, id);

ALTER TABLE manifest_lifecycle_events
    ADD CONSTRAINT fk_lifecycle_organization_manifest
        FOREIGN KEY (organization_id, manifest_id)
            REFERENCES movement_manifests (organization_id, id);

ALTER TABLE movement_quality_verifications
    ADD CONSTRAINT fk_verification_organization_manifest
        FOREIGN KEY (organization_id, manifest_id)
            REFERENCES movement_manifests (organization_id, id);

ALTER TABLE movement_dispatch_authorizations
    ADD CONSTRAINT fk_dispatch_organization_movement
        FOREIGN KEY (organization_id, movement_id)
            REFERENCES movements (organization_id, id);

ALTER TABLE movement_dispatch_authorizations
    ADD CONSTRAINT fk_dispatch_organization_manifest
        FOREIGN KEY (organization_id, manifest_id)
            REFERENCES movement_manifests (organization_id, id);


-- ============================================================
-- 8. Derive ownership for newly inserted child records
--
-- Execute with invoking role privileges.
-- Explicitly supplied ownership must match the parent.
-- ============================================================

CREATE FUNCTION derive_child_organizational_ownership()
    RETURNS TRIGGER
    LANGUAGE plpgsql
    SECURITY INVOKER
    SET search_path = pg_catalog, public
AS $$
DECLARE
    parent_id UUID;
    parent_organization_id UUID;
BEGIN
    parent_id := (to_jsonb(NEW) ->> TG_ARGV[1])::UUID;

    EXECUTE format(
            'SELECT organization_id
             FROM public.%I
             WHERE id = $1',
            TG_ARGV[0]
            )
        INTO parent_organization_id
        USING parent_id;

    IF parent_organization_id IS NULL THEN
        RAISE EXCEPTION
            'Organizational parent is unavailable for %',
            TG_TABLE_NAME
            USING ERRCODE = '23503';
    END IF;

    IF NEW.organization_id IS NOT NULL
        AND NEW.organization_id IS DISTINCT FROM
           parent_organization_id THEN

        RAISE EXCEPTION
            'Organizational ownership mismatch for %',
            TG_TABLE_NAME
            USING ERRCODE = '23514';

    END IF;

    NEW.organization_id := parent_organization_id;

    RETURN NEW;
END;
$$;


-- ============================================================
-- 9. Register ownership derivation triggers
-- ============================================================

CREATE TRIGGER trg_00_derive_organization
    BEFORE INSERT ON equipment_capabilities
    FOR EACH ROW
EXECUTE FUNCTION derive_child_organizational_ownership(
        'equipment', 'equipment_id'
                 );

CREATE TRIGGER trg_00_derive_organization
    BEFORE INSERT ON equipment_cargo_spaces
    FOR EACH ROW
EXECUTE FUNCTION derive_child_organizational_ownership(
        'equipment', 'equipment_id'
                 );

CREATE TRIGGER trg_00_derive_organization
    BEFORE INSERT ON equipment_configurations
    FOR EACH ROW
EXECUTE FUNCTION derive_child_organizational_ownership(
        'equipment', 'equipment_id'
                 );

CREATE TRIGGER trg_00_derive_organization
    BEFORE INSERT ON equipment_modifications
    FOR EACH ROW
EXECUTE FUNCTION derive_child_organizational_ownership(
        'equipment', 'equipment_id'
                 );

CREATE TRIGGER trg_00_derive_organization
    BEFORE INSERT ON equipment_specifications
    FOR EACH ROW
EXECUTE FUNCTION derive_child_organizational_ownership(
        'equipment', 'equipment_id'
                 );

CREATE TRIGGER trg_00_derive_organization
    BEFORE INSERT ON equipment_vin_decodes
    FOR EACH ROW
EXECUTE FUNCTION derive_child_organizational_ownership(
        'equipment', 'equipment_id'
                 );

CREATE TRIGGER trg_00_derive_organization
    BEFORE INSERT ON equipment_configuration_capabilities
    FOR EACH ROW
EXECUTE FUNCTION derive_child_organizational_ownership(
        'equipment_configurations', 'configuration_id'
                 );

CREATE TRIGGER trg_00_derive_organization
    BEFORE INSERT ON equipment_modification_events
    FOR EACH ROW
EXECUTE FUNCTION derive_child_organizational_ownership(
        'equipment_modifications', 'modification_id'
                 );

CREATE TRIGGER trg_00_derive_organization
    BEFORE INSERT ON loading_plan_arrangements
    FOR EACH ROW
EXECUTE FUNCTION derive_child_organizational_ownership(
        'loading_plans', 'loading_plan_id'
                 );

CREATE TRIGGER trg_00_derive_organization
    BEFORE INSERT ON movement_manifests
    FOR EACH ROW
EXECUTE FUNCTION derive_child_organizational_ownership(
        'movements', 'movement_id'
                 );

CREATE TRIGGER trg_00_derive_organization
    BEFORE INSERT ON manifest_lifecycle_events
    FOR EACH ROW
EXECUTE FUNCTION derive_child_organizational_ownership(
        'movement_manifests', 'manifest_id'
                 );

CREATE TRIGGER trg_00_derive_organization
    BEFORE INSERT ON movement_quality_verifications
    FOR EACH ROW
EXECUTE FUNCTION derive_child_organizational_ownership(
        'movement_manifests', 'manifest_id'
                 );

CREATE TRIGGER trg_00_derive_organization
    BEFORE INSERT ON movement_dispatch_authorizations
    FOR EACH ROW
EXECUTE FUNCTION derive_child_organizational_ownership(
        'movements', 'movement_id'
                 );