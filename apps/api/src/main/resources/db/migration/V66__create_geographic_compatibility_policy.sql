-- ============================================================
-- CHARRON V66
-- Organizational geographic compatibility policy
-- ============================================================

CREATE TABLE public.geographic_compatibility_policies (

                                                          organization_id UUID PRIMARY KEY,

                                                          maximum_additional_distance_meters DOUBLE PRECISION,

                                                          maximum_relative_distance_increase_fraction DOUBLE PRECISION,

                                                          minimum_consolidation_distance_reduction_meters DOUBLE PRECISION,

                                                          maximum_empty_transfer_distance_meters DOUBLE PRECISION,

                                                          policy_revision BIGINT NOT NULL DEFAULT 1,

                                                          created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

                                                          updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),

                                                          CONSTRAINT fk_geographic_policy_organization
                                                              FOREIGN KEY (organization_id)
                                                                  REFERENCES public.organizations (id),

                                                          CONSTRAINT chk_geo_policy_max_additional_distance
                                                              CHECK (
                                                                  maximum_additional_distance_meters >= 0
                                                                      AND maximum_additional_distance_meters
                                                                      < 'Infinity'::DOUBLE PRECISION
                                                                  ),

                                                          CONSTRAINT chk_geo_policy_max_relative_increase
                                                              CHECK (
                                                                  maximum_relative_distance_increase_fraction >= 0
                                                                      AND maximum_relative_distance_increase_fraction
                                                                      < 'Infinity'::DOUBLE PRECISION
                                                                  ),

                                                          CONSTRAINT chk_geo_policy_min_consolidation_reduction
                                                              CHECK (
                                                                  minimum_consolidation_distance_reduction_meters >= 0
                                                                      AND minimum_consolidation_distance_reduction_meters
                                                                      < 'Infinity'::DOUBLE PRECISION
                                                                  ),

                                                          CONSTRAINT chk_geo_policy_max_empty_transfer
                                                              CHECK (
                                                                  maximum_empty_transfer_distance_meters >= 0
                                                                      AND maximum_empty_transfer_distance_meters
                                                                      < 'Infinity'::DOUBLE PRECISION
                                                                  ),

                                                          CONSTRAINT chk_geographic_policy_revision
                                                              CHECK (policy_revision >= 1),

                                                          CONSTRAINT chk_geographic_policy_timestamps
                                                              CHECK (updated_at >= created_at)
);


-- ============================================================
-- Organizational ownership immutability
-- ============================================================

CREATE TRIGGER trg_00_prevent_organization_change
    BEFORE UPDATE
    ON public.geographic_compatibility_policies
    FOR EACH ROW
    WHEN (
        OLD.organization_id IS DISTINCT FROM
            NEW.organization_id
        )
EXECUTE FUNCTION
    public.prevent_organizational_ownership_change();


-- ============================================================
-- Policy revision tracking
-- ============================================================

CREATE FUNCTION public.track_geographic_policy_change()
    RETURNS TRIGGER
    LANGUAGE plpgsql
    SET search_path = pg_catalog, public
AS $$
BEGIN

    IF TG_OP = 'INSERT' THEN

        NEW.policy_revision := 1;

        NEW.created_at := clock_timestamp();

        NEW.updated_at := NEW.created_at;

        RETURN NEW;

    END IF;

    NEW.created_at := OLD.created_at;

    IF ROW(
        OLD.maximum_additional_distance_meters,
        OLD.maximum_relative_distance_increase_fraction,
        OLD.minimum_consolidation_distance_reduction_meters,
        OLD.maximum_empty_transfer_distance_meters
        ) IS DISTINCT FROM ROW(
        NEW.maximum_additional_distance_meters,
        NEW.maximum_relative_distance_increase_fraction,
        NEW.minimum_consolidation_distance_reduction_meters,
        NEW.maximum_empty_transfer_distance_meters
        ) THEN

        NEW.policy_revision :=
                OLD.policy_revision + 1;

        NEW.updated_at :=
                greatest(
                        clock_timestamp(),
                        OLD.updated_at
                );

    ELSE

        NEW.policy_revision := OLD.policy_revision;

        NEW.updated_at := OLD.updated_at;

    END IF;

    RETURN NEW;

END;
$$;


CREATE TRIGGER trg_track_geographic_policy_change
    BEFORE INSERT OR UPDATE
    ON public.geographic_compatibility_policies
    FOR EACH ROW
EXECUTE FUNCTION
    public.track_geographic_policy_change();


-- ============================================================
-- Tenant isolation
-- ============================================================

ALTER TABLE public.geographic_compatibility_policies
    ENABLE ROW LEVEL SECURITY;

ALTER TABLE public.geographic_compatibility_policies
    FORCE ROW LEVEL SECURITY;


CREATE POLICY geographic_policy_tenant_isolation
    ON public.geographic_compatibility_policies
    AS PERMISSIVE
    FOR ALL
    TO PUBLIC
    USING (
    organization_id = public.current_organization_id()
    )
    WITH CHECK (
    organization_id = public.current_organization_id()
    );