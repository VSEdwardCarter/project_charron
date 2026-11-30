-- ============================================================
-- V29: Reset Legacy Verification Eligibility
-- Project CHARRON
--
-- Purpose:
-- Require renewed physical verification following the
-- introduction of enhanced operational concurrency protection.
--
-- Historical verification and authorization records remain
-- immutable and are preserved for audit purposes.
--
-- Only movements with verification records matching their
-- current operational revision are affected.
-- ============================================================


UPDATE movements AS m
SET operational_revision = m.operational_revision + 1
WHERE EXISTS (

    SELECT 1

    FROM movement_quality_verifications AS qv

             JOIN movement_manifests AS mm
                  ON mm.id = qv.manifest_id

    WHERE mm.movement_id = m.id

      AND qv.operational_revision =
          m.operational_revision

);


-- ============================================================
-- End V29
-- ============================================================