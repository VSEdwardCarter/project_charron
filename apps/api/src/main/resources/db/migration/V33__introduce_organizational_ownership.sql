-- ============================================================
-- CHARRON V33
-- Introduce organizational ownership
-- ============================================================

-- Primary operational resources

ALTER TABLE equipment
    ADD COLUMN organization_id UUID;

ALTER TABLE cargo
    ADD COLUMN organization_id UUID;

ALTER TABLE movements
    ADD COLUMN organization_id UUID;


-- Organization-constrained associations

ALTER TABLE movement_equipment_assignments
    ADD COLUMN organization_id UUID;

ALTER TABLE loading_plans
    ADD COLUMN organization_id UUID;

ALTER TABLE loading_plan_cargo
    ADD COLUMN organization_id UUID;


-- ============================================================
-- Organization ownership
-- ============================================================

ALTER TABLE equipment
    ADD CONSTRAINT fk_equipment_organization
        FOREIGN KEY (organization_id)
            REFERENCES organizations (id);

ALTER TABLE cargo
    ADD CONSTRAINT fk_cargo_organization
        FOREIGN KEY (organization_id)
            REFERENCES organizations (id);

ALTER TABLE movements
    ADD CONSTRAINT fk_movement_organization
        FOREIGN KEY (organization_id)
            REFERENCES organizations (id);


-- ============================================================
-- Composite keys supporting organization-scoped relationships
-- ============================================================

ALTER TABLE equipment
    ADD CONSTRAINT uq_equipment_organization_id
        UNIQUE (organization_id, id);

ALTER TABLE cargo
    ADD CONSTRAINT uq_cargo_organization_id
        UNIQUE (organization_id, id);

ALTER TABLE movements
    ADD CONSTRAINT uq_movement_organization_id
        UNIQUE (organization_id, id);

ALTER TABLE loading_plans
    ADD CONSTRAINT uq_loading_plan_organization_id
        UNIQUE (organization_id, id);


-- ============================================================
-- Movement equipment assignment isolation
-- ============================================================

ALTER TABLE movement_equipment_assignments
    ADD CONSTRAINT fk_assignment_organization_movement
        FOREIGN KEY (organization_id, movement_id)
            REFERENCES movements (organization_id, id);

ALTER TABLE movement_equipment_assignments
    ADD CONSTRAINT fk_assignment_organization_equipment
        FOREIGN KEY (organization_id, equipment_id)
            REFERENCES equipment (organization_id, id);


-- ============================================================
-- Loading plan isolation
-- ============================================================

ALTER TABLE loading_plans
    ADD CONSTRAINT fk_loading_plan_organization_movement
        FOREIGN KEY (organization_id, movement_id)
            REFERENCES movements (organization_id, id);

ALTER TABLE loading_plans
    ADD CONSTRAINT fk_loading_plan_organization_equipment
        FOREIGN KEY (organization_id, equipment_id)
            REFERENCES equipment (organization_id, id);


-- ============================================================
-- Loading plan cargo isolation
-- ============================================================

ALTER TABLE loading_plan_cargo
    ADD CONSTRAINT fk_loading_cargo_organization_plan
        FOREIGN KEY (organization_id, loading_plan_id)
            REFERENCES loading_plans (organization_id, id);

ALTER TABLE loading_plan_cargo
    ADD CONSTRAINT fk_loading_cargo_organization_cargo
        FOREIGN KEY (organization_id, cargo_id)
            REFERENCES cargo (organization_id, id);


-- ============================================================
-- Equipment relationship consistency
-- ============================================================

-- A loading plan's cargo space must belong to its equipment.

ALTER TABLE equipment_cargo_spaces
    ADD CONSTRAINT uq_cargo_space_equipment_id
        UNIQUE (equipment_id, id);

ALTER TABLE loading_plans
    ADD CONSTRAINT fk_loading_plan_equipment_cargo_space
        FOREIGN KEY (equipment_id, cargo_space_id)
            REFERENCES equipment_cargo_spaces (equipment_id, id);


-- A modification's configuration, when present,
-- must belong to the same equipment.

ALTER TABLE equipment_configurations
    ADD CONSTRAINT uq_configuration_equipment_id
        UNIQUE (equipment_id, id);

ALTER TABLE equipment_modifications
    ADD CONSTRAINT fk_modification_equipment_configuration
        FOREIGN KEY (equipment_id, configuration_id)
            REFERENCES equipment_configurations (equipment_id, id);


-- ============================================================
-- Organization-scoped query indexes
-- ============================================================

CREATE INDEX idx_equipment_organization_name
    ON equipment (organization_id, name);

CREATE INDEX idx_cargo_organization_name
    ON cargo (organization_id, name);

CREATE INDEX idx_movements_organization_departure
    ON movements (organization_id, planned_departure);

CREATE INDEX idx_movements_organization_status
    ON movements (organization_id, status);