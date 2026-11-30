-- ============================================================
-- V28: Operational Revision Concurrency Protection
-- Project CHARRON
--
-- Coordinate shared catalog changes with movement associations.
--
-- Catalog writers may wait for resource synchronization.
-- Association writers must not wait for resource synchronization
-- while holding a movement lock.
--
-- All advisory locks are transaction-scoped.
-- ============================================================


-- ============================================================
-- 1. Resource synchronization keys
-- ============================================================

CREATE OR REPLACE FUNCTION operational_resource_lock_key(
    resource_type TEXT,
    resource_id UUID
)
    RETURNS BIGINT
    LANGUAGE sql
    IMMUTABLE
    STRICT
AS $$
SELECT hashtextextended(
               'charron:operational:' ||
               resource_type || ':' ||
               resource_id::TEXT,
               0
       );
$$;


-- ============================================================
-- 2. Acquire resource synchronization locks
--
-- Acquire distinct resource keys in deterministic order.
--
-- Association writers use nonblocking acquisition to avoid
-- waiting while holding movement locks.
-- ============================================================

CREATE OR REPLACE FUNCTION acquire_operational_resource_locks(
    resource_keys BIGINT[],
    allow_wait BOOLEAN
)
    RETURNS VOID
    LANGUAGE plpgsql
AS $$
DECLARE
    lock_key BIGINT;
BEGIN

    FOR lock_key IN

        SELECT DISTINCT resource_key
        FROM unnest(resource_keys) AS keys(resource_key)
        WHERE resource_key IS NOT NULL
        ORDER BY resource_key

        LOOP

            IF allow_wait THEN

                PERFORM pg_advisory_xact_lock(lock_key);

            ELSE

                IF NOT pg_try_advisory_xact_lock(lock_key) THEN

                    RAISE EXCEPTION
                        'Operational resource is being modified by another transaction'
                        USING
                            ERRCODE = '55P03',
                            HINT = 'Retry the complete transaction';

                END IF;

            END IF;

        END LOOP;

END;
$$;


-- ============================================================
-- 3. Synchronize equipment catalog modifications
--
-- Resolve both previous and new equipment identities.
-- ============================================================

CREATE OR REPLACE FUNCTION synchronize_equipment_catalog_change()
    RETURNS TRIGGER
    LANGUAGE plpgsql
AS $$
DECLARE
    old_equipment_id UUID;
    new_equipment_id UUID;
BEGIN

    IF TG_OP = 'UPDATE'
        AND OLD IS NOT DISTINCT FROM NEW THEN

        RETURN NEW;

    END IF;

    IF TG_OP <> 'INSERT' THEN

        IF TG_TABLE_NAME = 'equipment' THEN

            old_equipment_id := OLD.id;

        ELSE

            old_equipment_id := OLD.equipment_id;

        END IF;

    END IF;

    IF TG_OP <> 'DELETE' THEN

        IF TG_TABLE_NAME = 'equipment' THEN

            new_equipment_id := NEW.id;

        ELSE

            new_equipment_id := NEW.equipment_id;

        END IF;

    END IF;

    PERFORM acquire_operational_resource_locks(
            ARRAY[
                operational_resource_lock_key(
                        'equipment',
                        old_equipment_id
                ),
                operational_resource_lock_key(
                        'equipment',
                        new_equipment_id
                )
                ],
            TRUE
            );

    IF TG_OP = 'DELETE' THEN
        RETURN OLD;
    END IF;

    RETURN NEW;

END;
$$;


-- ============================================================
-- 4. Install direct equipment catalog synchronization
-- ============================================================

CREATE TRIGGER trg_sync_equipment_catalog
    BEFORE INSERT OR UPDATE OR DELETE
    ON equipment
    FOR EACH ROW
EXECUTE FUNCTION synchronize_equipment_catalog_change();


CREATE TRIGGER trg_sync_equipment_specifications
    BEFORE INSERT OR UPDATE OR DELETE
    ON equipment_specifications
    FOR EACH ROW
EXECUTE FUNCTION synchronize_equipment_catalog_change();


CREATE TRIGGER trg_sync_equipment_capabilities
    BEFORE INSERT OR UPDATE OR DELETE
    ON equipment_capabilities
    FOR EACH ROW
EXECUTE FUNCTION synchronize_equipment_catalog_change();


CREATE TRIGGER trg_sync_equipment_configurations
    BEFORE INSERT OR UPDATE OR DELETE
    ON equipment_configurations
    FOR EACH ROW
EXECUTE FUNCTION synchronize_equipment_catalog_change();


CREATE TRIGGER trg_sync_equipment_modifications
    BEFORE INSERT OR UPDATE OR DELETE
    ON equipment_modifications
    FOR EACH ROW
EXECUTE FUNCTION synchronize_equipment_catalog_change();


CREATE TRIGGER trg_sync_equipment_cargo_spaces
    BEFORE INSERT OR UPDATE OR DELETE
    ON equipment_cargo_spaces
    FOR EACH ROW
EXECUTE FUNCTION synchronize_equipment_catalog_change();


-- ============================================================
-- 5. Synchronize indirect equipment catalog modifications
--
-- Protect parent ownership resolution against concurrent
-- changes to configurations and modifications.
-- ============================================================

CREATE OR REPLACE FUNCTION synchronize_indirect_equipment_change()
    RETURNS TRIGGER
    LANGUAGE plpgsql
AS $$
DECLARE
    old_equipment_id UUID;
    new_equipment_id UUID;
BEGIN

    IF TG_OP = 'UPDATE'
        AND OLD IS NOT DISTINCT FROM NEW THEN

        RETURN NEW;

    END IF;

    IF TG_TABLE_NAME =
       'equipment_configuration_capabilities' THEN

        IF TG_OP <> 'INSERT' THEN

            SELECT equipment_id
            INTO old_equipment_id
            FROM equipment_configurations
            WHERE id = OLD.configuration_id
                FOR SHARE NOWAIT;

        END IF;

        IF TG_OP <> 'DELETE' THEN

            SELECT equipment_id
            INTO new_equipment_id
            FROM equipment_configurations
            WHERE id = NEW.configuration_id
                FOR SHARE NOWAIT;

        END IF;

    ELSE

        IF TG_OP <> 'INSERT' THEN

            SELECT equipment_id
            INTO old_equipment_id
            FROM equipment_modifications
            WHERE id = OLD.modification_id
                FOR SHARE NOWAIT;

        END IF;

        IF TG_OP <> 'DELETE' THEN

            SELECT equipment_id
            INTO new_equipment_id
            FROM equipment_modifications
            WHERE id = NEW.modification_id
                FOR SHARE NOWAIT;

        END IF;

    END IF;

    PERFORM acquire_operational_resource_locks(
            ARRAY[
                operational_resource_lock_key(
                        'equipment',
                        old_equipment_id
                ),
                operational_resource_lock_key(
                        'equipment',
                        new_equipment_id
                )
                ],
            TRUE
            );

    IF TG_OP = 'DELETE' THEN
        RETURN OLD;
    END IF;

    RETURN NEW;

END;
$$;


CREATE TRIGGER trg_sync_configuration_capabilities
    BEFORE INSERT OR UPDATE OR DELETE
    ON equipment_configuration_capabilities
    FOR EACH ROW
EXECUTE FUNCTION synchronize_indirect_equipment_change();


CREATE TRIGGER trg_sync_modification_events
    BEFORE INSERT OR UPDATE OR DELETE
    ON equipment_modification_events
    FOR EACH ROW
EXECUTE FUNCTION synchronize_indirect_equipment_change();


-- ============================================================
-- 6. Synchronize equipment associations
--
-- Movement locks may already be held.
-- Do not wait for conflicting resource advisory locks.
-- ============================================================

CREATE OR REPLACE FUNCTION synchronize_equipment_association()
    RETURNS TRIGGER
    LANGUAGE plpgsql
AS $$
DECLARE
    old_equipment_id UUID;
    new_equipment_id UUID;
    resource_keys BIGINT[];
    cargo_keys BIGINT[];
BEGIN

    IF TG_OP = 'UPDATE'
        AND OLD IS NOT DISTINCT FROM NEW THEN

        RETURN NEW;

    END IF;

    IF TG_OP <> 'INSERT' THEN

        old_equipment_id := OLD.equipment_id;

    END IF;

    IF TG_OP <> 'DELETE' THEN

        new_equipment_id := NEW.equipment_id;

    END IF;

    resource_keys := ARRAY[
        operational_resource_lock_key(
                'equipment',
                old_equipment_id
        ),
        operational_resource_lock_key(
                'equipment',
                new_equipment_id
        )
        ];

    -- A loading plan may already contain cargo.
    -- Changing or removing the plan can change the movement
    -- associated with those cargo records.

    IF TG_TABLE_NAME = 'loading_plans'
        AND TG_OP <> 'INSERT' THEN

        SELECT COALESCE(
                       array_agg(
                               operational_resource_lock_key(
                                       'cargo',
                                       cargo_id
                               )
                       ),
                       ARRAY[]::BIGINT[]
               )
        INTO cargo_keys
        FROM loading_plan_cargo
        WHERE loading_plan_id = OLD.id;

        resource_keys :=
                resource_keys || cargo_keys;

    END IF;

    PERFORM acquire_operational_resource_locks(
            resource_keys,
            FALSE
            );

    IF TG_OP = 'DELETE' THEN
        RETURN OLD;
    END IF;

    RETURN NEW;

END;
$$;


CREATE TRIGGER trg_sync_equipment_assignment
    BEFORE INSERT OR UPDATE OR DELETE
    ON movement_equipment_assignments
    FOR EACH ROW
EXECUTE FUNCTION synchronize_equipment_association();


CREATE TRIGGER trg_sync_loading_plan_equipment
    BEFORE INSERT OR UPDATE OR DELETE
    ON loading_plans
    FOR EACH ROW
EXECUTE FUNCTION synchronize_equipment_association();


-- ============================================================
-- 7. Synchronize shared cargo catalog modifications
-- ============================================================

CREATE OR REPLACE FUNCTION synchronize_cargo_catalog_change()
    RETURNS TRIGGER
    LANGUAGE plpgsql
AS $$
BEGIN

    IF OLD IS NOT DISTINCT FROM NEW THEN

        RETURN NEW;

    END IF;

    PERFORM acquire_operational_resource_locks(
            ARRAY[
                operational_resource_lock_key(
                        'cargo',
                        OLD.id
                ),
                operational_resource_lock_key(
                        'cargo',
                        NEW.id
                )
                ],
            TRUE
            );

    RETURN NEW;

END;
$$;


CREATE TRIGGER trg_sync_cargo_catalog
    BEFORE UPDATE
    ON cargo
    FOR EACH ROW
EXECUTE FUNCTION synchronize_cargo_catalog_change();


-- ============================================================
-- 8. Synchronize cargo associations
--
-- Protect loading plan ownership while resolving the
-- relationship between cargo and movement.
-- ============================================================

CREATE OR REPLACE FUNCTION synchronize_cargo_association()
    RETURNS TRIGGER
    LANGUAGE plpgsql
AS $$
DECLARE
    old_cargo_id UUID;
    new_cargo_id UUID;

    old_plan_id UUID;
    new_plan_id UUID;

    affected_plan_id UUID;
BEGIN

    IF TG_OP = 'UPDATE'
        AND OLD IS NOT DISTINCT FROM NEW THEN

        RETURN NEW;

    END IF;

    IF TG_OP <> 'INSERT' THEN

        old_cargo_id := OLD.cargo_id;
        old_plan_id := OLD.loading_plan_id;

    END IF;

    IF TG_OP <> 'DELETE' THEN

        new_cargo_id := NEW.cargo_id;
        new_plan_id := NEW.loading_plan_id;

    END IF;

    -- Prevent concurrent loading plan ownership changes.
    -- Acquire parent locks without waiting.

    FOR affected_plan_id IN

        SELECT DISTINCT plan_id
        FROM unnest(
                     ARRAY[old_plan_id, new_plan_id]
             ) AS plans(plan_id)
        WHERE plan_id IS NOT NULL
        ORDER BY plan_id

        LOOP

            PERFORM id
            FROM loading_plans
            WHERE id = affected_plan_id
                FOR SHARE NOWAIT;

        END LOOP;

    PERFORM acquire_operational_resource_locks(
            ARRAY[
                operational_resource_lock_key(
                        'cargo',
                        old_cargo_id
                ),
                operational_resource_lock_key(
                        'cargo',
                        new_cargo_id
                )
                ],
            FALSE
            );

    IF TG_OP = 'DELETE' THEN
        RETURN OLD;
    END IF;

    RETURN NEW;

END;
$$;


CREATE TRIGGER trg_sync_loading_plan_cargo
    BEFORE INSERT OR UPDATE OR DELETE
    ON loading_plan_cargo
    FOR EACH ROW
EXECUTE FUNCTION synchronize_cargo_association();


-- ============================================================
-- End V28
-- ============================================================