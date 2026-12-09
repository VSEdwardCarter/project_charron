-- ============================================================
-- CHARRON Organization Onboarding
-- ============================================================
-- Creates an organization, its initial owner membership,
-- business profile, and optional external registrations.
--
-- The application runtime does not receive direct INSERT
-- permissions on identity or organization tables.
-- ============================================================

CREATE FUNCTION public.create_organization(
    p_user_id UUID,
    p_organization_name TEXT,
    p_profile JSONB,
    p_registrations JSONB DEFAULT '[]'::JSONB
)
    RETURNS UUID
    LANGUAGE plpgsql
    SECURITY DEFINER
    SET search_path = pg_catalog, pg_temp
AS $$
DECLARE
    v_organization_id UUID := gen_random_uuid();
    v_membership_id UUID := gen_random_uuid();
    v_timestamp TIMESTAMPTZ := CURRENT_TIMESTAMP;
    v_registration JSONB;

BEGIN

    -- The application must supply the authenticated user's ID.
    -- Confirm that the account remains active.

    PERFORM 1
    FROM public.users
    WHERE id = p_user_id
      AND status = 'ACTIVE'
        FOR SHARE;

    IF NOT FOUND THEN
        RAISE EXCEPTION 'Active user account required'
            USING ERRCODE = '42501';
    END IF;

    -- Validate the provisioning request.

    IF p_organization_name IS NULL
        OR btrim(p_organization_name) = '' THEN

        RAISE EXCEPTION 'Organization name is required'
            USING ERRCODE = '22023';

    END IF;

    IF p_profile IS NULL
        OR jsonb_typeof(p_profile) <> 'object' THEN

        RAISE EXCEPTION 'Business profile is required'
            USING ERRCODE = '22023';

    END IF;

    IF p_registrations IS NULL
        OR jsonb_typeof(p_registrations) <> 'array' THEN

        RAISE EXCEPTION 'Registrations must be an array'
            USING ERRCODE = '22023';

    END IF;

    -- Create a new organization.

    INSERT INTO public.organizations (
        id,
        name,
        status,
        created_at,
        updated_at
    )
    VALUES (
               v_organization_id,
               btrim(p_organization_name),
               'ACTIVE',
               v_timestamp,
               v_timestamp
           );

    -- Establish the initial owner membership.

    INSERT INTO public.organization_memberships (
        id,
        organization_id,
        user_id,
        role,
        status,
        joined_at,
        updated_at
    )
    VALUES (
               v_membership_id,
               v_organization_id,
               p_user_id,
               'OWNER',
               'ACTIVE',
               v_timestamp,
               v_timestamp
           );

    -- Establish the organization business profile.

    INSERT INTO public.organization_profiles (
        organization_id,
        legal_name,
        dba_name,
        business_structure,
        country_code,
        street_address,
        street_address_line_2,
        city,
        state_province,
        postal_code,
        business_phone,
        business_email,
        website,
        created_at,
        updated_at
    )
    VALUES (
               v_organization_id,
               btrim(p_profile ->> 'legalName'),
               NULLIF(btrim(p_profile ->> 'dbaName'), ''),
               NULLIF(btrim(p_profile ->> 'businessStructure'), ''),
               upper(btrim(p_profile ->> 'countryCode')),
               NULLIF(btrim(p_profile ->> 'streetAddress'), ''),
               NULLIF(btrim(p_profile ->> 'streetAddressLine2'), ''),
               NULLIF(btrim(p_profile ->> 'city'), ''),
               NULLIF(btrim(p_profile ->> 'stateProvince'), ''),
               NULLIF(btrim(p_profile ->> 'postalCode'), ''),
               NULLIF(btrim(p_profile ->> 'businessPhone'), ''),
               NULLIF(btrim(p_profile ->> 'businessEmail'), ''),
               NULLIF(btrim(p_profile ->> 'website'), ''),
               v_timestamp,
               v_timestamp
           );

    -- Record optional, unverified external registrations.

    FOR v_registration IN
        SELECT value
        FROM jsonb_array_elements(p_registrations)
        LOOP

            INSERT INTO public.organization_registrations (
                id,
                organization_id,
                registration_type,
                registration_value,
                source,
                created_at,
                updated_at
            )
            VALUES (
                       gen_random_uuid(),
                       v_organization_id,
                       upper(btrim(
                               v_registration ->> 'registrationType'
                             )),
                       btrim(
                               v_registration ->> 'registrationValue'
                       ),
                       'SELF_REPORTED',
                       v_timestamp,
                       v_timestamp
                   );

        END LOOP;

    RETURN v_organization_id;

END;
$$;

-- Functions must not be executable by arbitrary database users.

REVOKE ALL
    ON FUNCTION public.create_organization(
    UUID,
    TEXT,
    JSONB,
    JSONB
    )
    FROM PUBLIC;