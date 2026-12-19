-- ============================================================
-- CHARRON V70
-- Organization travel estimation policies
-- ============================================================

CREATE TABLE public.travel_estimation_policies (

                                                   organization_id UUID PRIMARY KEY,

                                                   minimum_effective_speed_mps DOUBLE PRECISION,

                                                   maximum_effective_speed_mps DOUBLE PRECISION,

                                                   minimum_road_distance_multiplier DOUBLE PRECISION,

                                                   maximum_road_distance_multiplier DOUBLE PRECISION,

                                                   policy_revision BIGINT NOT NULL DEFAULT 1,

                                                   created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

                                                   updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),

                                                   CONSTRAINT fk_travel_policy_organization
                                                       FOREIGN KEY (organization_id)
                                                           REFERENCES public.organizations (id),

    -- A configuration must contain all four parameters
    -- or none of them.

                                                   CONSTRAINT chk_travel_policy_complete_configuration
                                                       CHECK (
                                                           num_nonnulls(
                                                                   minimum_effective_speed_mps,
                                                                   maximum_effective_speed_mps,
                                                                   minimum_road_distance_multiplier,
                                                                   maximum_road_distance_multiplier
                                                           ) IN (0, 4)
                                                           ),

                                                   CONSTRAINT chk_travel_policy_speed_range
                                                       CHECK (
                                                           minimum_effective_speed_mps > 0
                                                               AND maximum_effective_speed_mps > 0

                                                               AND minimum_effective_speed_mps
                                                               < 'Infinity'::DOUBLE PRECISION

                                                               AND maximum_effective_speed_mps
                                                               < 'Infinity'::DOUBLE PRECISION

                                                               AND minimum_effective_speed_mps
                                                               <= maximum_effective_speed_mps
                                                           ),

                                                   CONSTRAINT chk_travel_policy_distance_range
                                                       CHECK (
                                                           minimum_road_distance_multiplier >= 1
                                                               AND maximum_road_distance_multiplier >= 1

                                                               AND minimum_road_distance_multiplier
                                                               < 'Infinity'::DOUBLE PRECISION

                                                               AND maximum_road_distance_multiplier
                                                               < 'Infinity'::DOUBLE PRECISION

                                                               AND minimum_road_distance_multiplier
                                                               <= maximum_road_distance_multiplier
                                                           ),

                                                   CONSTRAINT chk_travel_policy_revision
                                                       CHECK (policy_revision >= 1),

                                                   CONSTRAINT chk_travel_policy_timestamps
                                                       CHECK (updated_at >= created_at)
);


-- ============================================================
-- Organizational ownership immutability
-- ============================================================

CREATE TRIGGER trg_00_prevent_organization_change

    BEFORE UPDATE

    ON public.travel_estimation_policies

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

CREATE FUNCTION public.track_travel_estimation_policy_change()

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

        OLD.minimum_effective_speed_mps,

        OLD.maximum_effective_speed_mps,

        OLD.minimum_road_distance_multiplier,

        OLD.maximum_road_distance_multiplier

        ) IS DISTINCT FROM ROW(

        NEW.minimum_effective_speed_mps,

        NEW.maximum_effective_speed_mps,

        NEW.minimum_road_distance_multiplier,

        NEW.maximum_road_distance_multiplier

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


CREATE TRIGGER trg_track_travel_estimation_policy_change

    BEFORE INSERT OR UPDATE

    ON public.travel_estimation_policies

    FOR EACH ROW

EXECUTE FUNCTION
    public.track_travel_estimation_policy_change();


-- ============================================================
-- Tenant isolation
-- ============================================================

ALTER TABLE public.travel_estimation_policies
    ENABLE ROW LEVEL SECURITY;

ALTER TABLE public.travel_estimation_policies
    FORCE ROW LEVEL SECURITY;


CREATE POLICY travel_estimation_policy_tenant_isolation

    ON public.travel_estimation_policies

    AS PERMISSIVE

    FOR ALL

    TO PUBLIC

    USING (
    organization_id = public.current_organization_id()
    )

    WITH CHECK (
    organization_id = public.current_organization_id()
    );