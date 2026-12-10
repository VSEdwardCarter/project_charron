-- ============================================================
-- CHARRON Organization Authorization Timestamp Correction
-- ============================================================
-- Evaluate authorization validity against actual evaluation
-- time rather than the transaction start timestamp.
-- ============================================================

CREATE OR REPLACE FUNCTION public.can_create_organization(
    p_user_id UUID
)
    RETURNS BOOLEAN
    LANGUAGE sql
    SECURITY DEFINER
    SET search_path = pg_catalog, pg_temp
AS $$

WITH evaluation AS MATERIALIZED (
    SELECT clock_timestamp() AS evaluated_at
)
SELECT EXISTS (
    SELECT 1
    FROM public.organization_creation_authorizations a
             JOIN public.users u
                  ON u.id = a.user_id
             CROSS JOIN evaluation e
    WHERE a.user_id = p_user_id
      AND u.status = 'ACTIVE'
      AND a.consumed_at IS NULL
      AND a.revoked_at IS NULL
      AND a.issued_at <= e.evaluated_at
      AND a.expires_at > e.evaluated_at
);

$$;

REVOKE ALL
    ON FUNCTION public.can_create_organization(UUID)
    FROM PUBLIC;