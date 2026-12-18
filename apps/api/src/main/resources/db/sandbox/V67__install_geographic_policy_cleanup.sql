-- ============================================================
-- CHARRON V67
-- Extend sandbox workspace termination for geographic policy
-- ============================================================

DO $migration$
    DECLARE

        v_definition TEXT;

        v_updated_definition TEXT;

        v_match_count INTEGER;

        v_expected CONSTANT TEXT :=
            $expected$    DELETE FROM public.shipment_cargo
    WHERE organization_id = p_organization_id;$expected$;

        v_replacement CONSTANT TEXT :=
            $replacement$    -- Remove organizational geographic compatibility policy.

    DELETE FROM public.geographic_compatibility_policies
    WHERE organization_id = p_organization_id;

    DELETE FROM public.shipment_cargo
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
                            replace(
                                    v_definition,
                                    v_expected,
                                    ''
                            )
                          )
                    ) / length(v_expected);

        IF v_match_count <> 1 THEN

            RAISE EXCEPTION
                'Expected exactly one geographic policy cleanup anchor; found %',
                v_match_count;

        END IF;

        IF position(
                   'DELETE FROM public.geographic_compatibility_policies'
                   IN v_definition
           ) > 0 THEN

            RAISE EXCEPTION
                'Geographic policy cleanup already exists';

        END IF;

        v_updated_definition := replace(
                v_definition,
                v_expected,
                v_replacement
                                );

        EXECUTE v_updated_definition;

        SELECT pg_get_functiondef(
                       'public.terminate_sandbox_workspace(uuid,uuid)'
                           ::regprocedure
               )
        INTO STRICT v_definition;

        IF position(
                   v_replacement IN v_definition
           ) = 0 THEN

            RAISE EXCEPTION
                'Geographic policy cleanup installation failed';

        END IF;

    END;
$migration$;


REVOKE ALL
    ON FUNCTION public.terminate_sandbox_workspace(
    UUID,
    UUID
    )
    FROM PUBLIC;