-- ============================================================
-- CHARRON V34
-- Enforce mandatory organizational ownership
-- ============================================================

-- Primary operational resources

ALTER TABLE equipment
    ALTER COLUMN organization_id SET NOT NULL;

ALTER TABLE cargo
    ALTER COLUMN organization_id SET NOT NULL;

ALTER TABLE movements
    ALTER COLUMN organization_id SET NOT NULL;


-- Organization-constrained associations

ALTER TABLE movement_equipment_assignments
    ALTER COLUMN organization_id SET NOT NULL;

ALTER TABLE loading_plans
    ALTER COLUMN organization_id SET NOT NULL;

ALTER TABLE loading_plan_cargo
    ALTER COLUMN organization_id SET NOT NULL;


-- Movement references must be unique within an organization,
-- rather than globally across all CHARRON customers.

ALTER TABLE movements
    DROP CONSTRAINT movements_reference_key;

ALTER TABLE movements
    ADD CONSTRAINT uq_movement_organization_reference
        UNIQUE (organization_id, reference);