-- ============================================================
-- CHARRON V75
--
-- Extend atomic sandbox termination to commercial records.
-- ============================================================

DO $migration$

    DECLARE

        v_definition TEXT;

        v_match_count INTEGER;

        v_expected CONSTANT TEXT :=

            $expected$    DELETE FROM public.shipment_cargo
    WHERE organization_id = p_organization_id;$expected$;

        v_replacement CONSTANT TEXT :=

            $replacement$    -- Remove commercial transportation records.

    DELETE FROM public.shipment_commercial_compensation
    WHERE organization_id = p_organization_id;

    DELETE FROM public.shipment_commercial_parties
    WHERE organization_id = p_organization_id;

    DELETE FROM public.shipment_commercial_agreements
    WHERE organization_id = p_organization_id;

    DELETE FROM public.commercial_counterparties
    WHERE organization_id = p_organization_id;

    DELETE FROM public.shipment_cargo
    WHERE organization_id = p_organization_id;$replacement$;

    BEGIN

        SELECT pg_get_functiondef(
                       'public.terminate_sandbox_workspace(uuid,uuid)'
                           ::regprocedure
               )
        INTO STRICT v_definition;

        v_match_count := (
                             length(v_definition)
                                 - length(
                                     replace(v_definition, v_expected, '')
                                   )
                             ) / length(v_expected);

        IF v_match_count <> 1 THEN

            RAISE EXCEPTION
                'Expected exactly one commercial cleanup anchor; found %',
                v_match_count;

        END IF;

        IF position(
                   'DELETE FROM public.shipment_commercial_agreements'
                   IN v_definition
           ) > 0 THEN

            RAISE EXCEPTION
                'Commercial transportation cleanup already exists';

        END IF;

        EXECUTE replace(
                v_definition,
                v_expected,
                v_replacement
                );

        SELECT pg_get_functiondef(
                       'public.terminate_sandbox_workspace(uuid,uuid)'
                           ::regprocedure
               )
        INTO STRICT v_definition;

        IF position(
                   v_replacement
                   IN v_definition
           ) = 0 THEN

            RAISE EXCEPTION
                'Commercial transportation cleanup installation failed';

        END IF;

    END;

$migration$;

REVOKE ALL ON FUNCTION

    public.terminate_sandbox_workspace(UUID, UUID)

    FROM PUBLIC;