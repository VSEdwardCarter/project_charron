-- ============================================================
-- CHARRON Organization Creation Authorization Enforcement
-- ============================================================
-- Requires an active, unexpired, unused authorization.
-- Organization creation and authorization consumption occur
-- within the same database transaction.
-- ============================================================

CREATE OR REPLACE FUNCTION public.create_organization(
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

    v_authorization_id UUID;

    v_timestamp TIMESTAMPTZ;

    v_registration JSONB;

BEGIN

    -- ========================================================
    -- Active account enforcement
    -- ========================================================

    PERFORM 1
    FROM public.users
    WHERE id = p_user_id
      AND status = 'ACTIVE'
        FOR SHARE;

    IF NOT FOUND THEN

        RAISE EXCEPTION 'Active user account required'
            USING ERRCODE = '42501';

    END IF;


    -- ========================================================
    -- Organization creation authorization
    -- ========================================================

    SELECT id
    INTO v_authorization_id
    FROM public.organization_creation_authorizations
    WHERE user_id = p_user_id
      AND consumed_at IS NULL
      AND revoked_at IS NULL
      AND issued_at <= clock_timestamp()
      AND expires_at > clock_timestamp()
    ORDER BY expires_at, issued_at, id
    LIMIT 1
        FOR UPDATE;

    IF NOT FOUND THEN

        RAISE EXCEPTION 'Organization creation authorization required'
            USING ERRCODE = '42501';

    END IF;

    -- Capture the timestamp after obtaining the authorization lock.

    v_timestamp := clock_timestamp();

    -- Recheck validity after acquiring the lock.

    PERFORM 1
    FROM public.organization_creation_authorizations
    WHERE id = v_authorization_id
      AND consumed_at IS NULL
      AND revoked_at IS NULL
      AND issued_at <= v_timestamp
      AND expires_at > v_timestamp;

    IF NOT FOUND THEN

        RAISE EXCEPTION 'Organization creation authorization unavailable'
            USING ERRCODE = '42501';

    END IF;


    -- ========================================================
    -- Validate provisioning request
    -- ========================================================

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


    -- ========================================================
    -- Create organization
    -- ========================================================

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


    -- ========================================================
    -- Establish initial owner membership
    -- ========================================================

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


    -- ========================================================
    -- Establish business profile
    -- ========================================================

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


    -- ========================================================
    -- Record optional external registrations
    -- ========================================================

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


    -- ========================================================
    -- Consume organization creation authorization
    -- ========================================================

    UPDATE public.organization_creation_authorizations
    SET consumed_at = v_timestamp,
        organization_id = v_organization_id
    WHERE id = v_authorization_id
      AND consumed_at IS NULL
      AND revoked_at IS NULL;

    IF NOT FOUND THEN

        RAISE EXCEPTION 'Organization creation authorization unavailable'
            USING ERRCODE = '42501';

    END IF;


    RETURN v_organization_id;

END;
$$;


REVOKE ALL
    ON FUNCTION public.create_organization(
    UUID,
    TEXT,
    JSONB,
    JSONB
    )
    FROM PUBLIC;


-- ============================================================
-- Organization creation authorization availability
-- ============================================================
-- Provides a restricted authorization query without exposing
-- the underlying platform authorization records.
-- ============================================================

CREATE FUNCTION public.can_create_organization(
    p_user_id UUID
)
    RETURNS BOOLEAN
    LANGUAGE sql
    SECURITY DEFINER
    SET search_path = pg_catalog, pg_temp
AS $$

SELECT EXISTS (
    SELECT 1
    FROM public.organization_creation_authorizations a
             JOIN public.users u
                  ON u.id = a.user_id
    WHERE a.user_id = p_user_id
      AND u.status = 'ACTIVE'
      AND a.consumed_at IS NULL
      AND a.revoked_at IS NULL
      AND a.issued_at <= CURRENT_TIMESTAMP
      AND a.expires_at > CURRENT_TIMESTAMP
);

$$;


REVOKE ALL
    ON FUNCTION public.can_create_organization(UUID)
    FROM PUBLIC;