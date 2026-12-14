-- ============================================================
-- CHARRON V60
-- Install operational location cleanup
--
-- V59 was applied as an empty migration.
-- This migration installs the intended cleanup extension
-- while preserving Flyway migration history.
-- ============================================================

DO $migration$
    DECLARE

        v_definition TEXT;
        v_updated_definition TEXT;
        v_match_count INTEGER;

        v_expected CONSTANT TEXT := $expected$    DELETE FROM public.cargo
    WHERE organization_id = p_organization_id;$expected$;

        v_replacement CONSTANT TEXT := $replacement$    DELETE FROM public.cargo
    WHERE organization_id = p_organization_id;

    -- Remove organization-owned operational locations.

    DELETE FROM public.operational_locations
    WHERE organization_id = p_organization_id;$replacement$;

    BEGIN

        SELECT pg_get_functiondef(
                       'public.terminate_sandbox_workspace(uuid,uuid)'
                           ::regprocedure
               )
        INTO STRICT v_definition;

        v_match_count :=
                (
                    length(v_definition)
                        - length(
                            replace(v_definition, v_expected, '')
                          )
                    ) / length(v_expected);

        IF v_match_count <> 1 THEN

            RAISE EXCEPTION
                'Expected exactly one sandbox cleanup anchor; found %',
                v_match_count;

        END IF;

        IF position(
                   'DELETE FROM public.operational_locations'
                   IN v_definition
           ) > 0 THEN

            RAISE EXCEPTION
                'Operational location cleanup already exists';

        END IF;

        v_updated_definition := replace(
                v_definition,
                v_expected,
                v_replacement
                                );

        EXECUTE v_updated_definition;

        -- Verify the installed function before completing migration.

        SELECT pg_get_functiondef(
                       'public.terminate_sandbox_workspace(uuid,uuid)'
                           ::regprocedure
               )
        INTO STRICT v_definition;

        IF position(
                   'DELETE FROM public.operational_locations'
                   IN v_definition
           ) = 0 THEN

            RAISE EXCEPTION
                'Operational location cleanup installation failed';

        END IF;

    END;
$migration$;

REVOKE ALL
    ON FUNCTION public.terminate_sandbox_workspace(
    UUID,
    UUID
    )
    FROM PUBLIC;