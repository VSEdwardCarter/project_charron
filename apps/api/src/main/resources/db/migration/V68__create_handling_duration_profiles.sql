-- ============================================================
-- CHARRON V68
-- Organization and location handling duration profiles
-- ============================================================

CREATE TABLE public.handling_duration_profiles (

                                                   id UUID PRIMARY KEY DEFAULT gen_random_uuid(),

                                                   organization_id UUID NOT NULL,

                                                   location_id UUID,

                                                   location_processing_minimum_seconds BIGINT,

                                                   location_processing_maximum_seconds BIGINT,

                                                   unloading_minimum_seconds BIGINT,

                                                   unloading_maximum_seconds BIGINT,

                                                   load_reconfiguration_minimum_seconds BIGINT,

                                                   load_reconfiguration_maximum_seconds BIGINT,

                                                   loading_minimum_seconds BIGINT,

                                                   loading_maximum_seconds BIGINT,

                                                   profile_revision BIGINT NOT NULL DEFAULT 1,

                                                   created_at TIMESTAMPTZ NOT NULL DEFAULT now(),

                                                   updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),

    -- ========================================================
    -- Ownership
    -- ========================================================

                                                   CONSTRAINT fk_handling_profile_organization
                                                       FOREIGN KEY (organization_id)
                                                           REFERENCES public.organizations (id),

                                                   CONSTRAINT fk_handling_profile_location
                                                       FOREIGN KEY (organization_id, location_id)
                                                           REFERENCES public.operational_locations (
                                                                                                    organization_id,
                                                                                                    id
                                                               ),

    -- Acknowledges NULL as the organization-wide profile.
    --
    -- One default profile per organization.
    -- One override per operational location.

                                                   CONSTRAINT uq_handling_profile_scope
                                                       UNIQUE NULLS NOT DISTINCT (
                                                                                  organization_id,
                                                                                  location_id
                                                           ),

    -- ========================================================
    -- Location processing duration
    -- ========================================================

                                                   CONSTRAINT chk_handling_profile_location_processing
                                                       CHECK (

                                                           (
                                                               location_processing_minimum_seconds IS NULL
                                                                   AND
                                                               location_processing_maximum_seconds IS NULL
                                                               )

                                                               OR

                                                           (
                                                               location_processing_minimum_seconds IS NOT NULL
                                                                   AND
                                                               location_processing_maximum_seconds IS NOT NULL
                                                                   AND
                                                               location_processing_minimum_seconds >= 0
                                                                   AND
                                                               location_processing_maximum_seconds
                                                                   >= location_processing_minimum_seconds
                                                               )
                                                           ),

    -- ========================================================
    -- Unloading duration
    -- ========================================================

                                                   CONSTRAINT chk_handling_profile_unloading
                                                       CHECK (

                                                           (
                                                               unloading_minimum_seconds IS NULL
                                                                   AND
                                                               unloading_maximum_seconds IS NULL
                                                               )

                                                               OR

                                                           (
                                                               unloading_minimum_seconds IS NOT NULL
                                                                   AND
                                                               unloading_maximum_seconds IS NOT NULL
                                                                   AND
                                                               unloading_minimum_seconds >= 0
                                                                   AND
                                                               unloading_maximum_seconds
                                                                   >= unloading_minimum_seconds
                                                               )
                                                           ),

    -- ========================================================
    -- Load reconfiguration duration
    -- ========================================================

                                                   CONSTRAINT chk_handling_profile_load_reconfiguration
                                                       CHECK (

                                                           (
                                                               load_reconfiguration_minimum_seconds IS NULL
                                                                   AND
                                                               load_reconfiguration_maximum_seconds IS NULL
                                                               )

                                                               OR

                                                           (
                                                               load_reconfiguration_minimum_seconds IS NOT NULL
                                                                   AND
                                                               load_reconfiguration_maximum_seconds IS NOT NULL
                                                                   AND
                                                               load_reconfiguration_minimum_seconds >= 0
                                                                   AND
                                                               load_reconfiguration_maximum_seconds
                                                                   >= load_reconfiguration_minimum_seconds
                                                               )
                                                           ),

    -- ========================================================
    -- Loading duration
    -- ========================================================

                                                   CONSTRAINT chk_handling_profile_loading
                                                       CHECK (

                                                           (
                                                               loading_minimum_seconds IS NULL
                                                                   AND
                                                               loading_maximum_seconds IS NULL
                                                               )

                                                               OR

                                                           (
                                                               loading_minimum_seconds IS NOT NULL
                                                                   AND
                                                               loading_maximum_seconds IS NOT NULL
                                                                   AND
                                                               loading_minimum_seconds >= 0
                                                                   AND
                                                               loading_maximum_seconds
                                                                   >= loading_minimum_seconds
                                                               )
                                                           ),

                                                   CONSTRAINT chk_handling_profile_revision
                                                       CHECK (profile_revision >= 1),

                                                   CONSTRAINT chk_handling_profile_timestamps
                                                       CHECK (updated_at >= created_at)
);


-- ============================================================
-- Organizational ownership immutability
-- ============================================================

CREATE TRIGGER trg_00_prevent_organization_change

    BEFORE UPDATE

    ON public.handling_duration_profiles

    FOR EACH ROW

    WHEN (
        OLD.organization_id IS DISTINCT FROM
            NEW.organization_id
        )

EXECUTE FUNCTION
    public.prevent_organizational_ownership_change();


-- ============================================================
-- Profile identity, scope and revision tracking
-- ============================================================

CREATE FUNCTION public.track_handling_profile_change()

    RETURNS TRIGGER

    LANGUAGE plpgsql

    SET search_path = pg_catalog, public

AS $$

BEGIN

    IF TG_OP = 'INSERT' THEN

        NEW.profile_revision := 1;

        NEW.created_at := clock_timestamp();

        NEW.updated_at := NEW.created_at;

        RETURN NEW;

    END IF;

    IF OLD.id IS DISTINCT FROM NEW.id THEN

        RAISE EXCEPTION
            'Handling profile identity cannot change'

            USING ERRCODE = '23514';

    END IF;

    IF OLD.location_id IS DISTINCT FROM NEW.location_id THEN

        RAISE EXCEPTION
            'Handling profile location scope cannot change'

            USING ERRCODE = '23514';

    END IF;

    NEW.created_at := OLD.created_at;

    IF ROW(

        OLD.location_processing_minimum_seconds,

        OLD.location_processing_maximum_seconds,

        OLD.unloading_minimum_seconds,

        OLD.unloading_maximum_seconds,

        OLD.load_reconfiguration_minimum_seconds,

        OLD.load_reconfiguration_maximum_seconds,

        OLD.loading_minimum_seconds,

        OLD.loading_maximum_seconds

        ) IS DISTINCT FROM ROW(

        NEW.location_processing_minimum_seconds,

        NEW.location_processing_maximum_seconds,

        NEW.unloading_minimum_seconds,

        NEW.unloading_maximum_seconds,

        NEW.load_reconfiguration_minimum_seconds,

        NEW.load_reconfiguration_maximum_seconds,

        NEW.loading_minimum_seconds,

        NEW.loading_maximum_seconds

        ) THEN

        NEW.profile_revision :=
                OLD.profile_revision + 1;

        NEW.updated_at :=
                greatest(
                        clock_timestamp(),
                        OLD.updated_at
                );

    ELSE

        NEW.profile_revision :=
                OLD.profile_revision;

        NEW.updated_at :=
                OLD.updated_at;

    END IF;

    RETURN NEW;

END;

$$;


CREATE TRIGGER trg_track_handling_profile_change

    BEFORE INSERT OR UPDATE

    ON public.handling_duration_profiles

    FOR EACH ROW

EXECUTE FUNCTION
    public.track_handling_profile_change();


-- ============================================================
-- Tenant isolation
-- ============================================================

ALTER TABLE public.handling_duration_profiles

    ENABLE ROW LEVEL SECURITY;

ALTER TABLE public.handling_duration_profiles

    FORCE ROW LEVEL SECURITY;


CREATE POLICY handling_profile_tenant_isolation

    ON public.handling_duration_profiles

    AS PERMISSIVE

    FOR ALL

    TO PUBLIC

    USING (

    organization_id =
    public.current_organization_id()
    )

    WITH CHECK (

    organization_id =
    public.current_organization_id()
    );