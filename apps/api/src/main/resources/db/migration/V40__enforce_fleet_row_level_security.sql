-- ============================================================
-- V40: Fleet row-level security
-- ============================================================

DO $$
    DECLARE
        table_name TEXT;
    BEGIN

        FOREACH table_name IN ARRAY ARRAY[
            'equipment',
            'equipment_specifications',
            'equipment_capabilities',
            'equipment_configurations',
            'equipment_configuration_capabilities',
            'equipment_modifications',
            'equipment_modification_events',
            'equipment_vin_decodes',
            'equipment_cargo_spaces'
            ]
            LOOP

                EXECUTE format(
                        'ALTER TABLE public.%I
                         ENABLE ROW LEVEL SECURITY',
                        table_name
                        );

                EXECUTE format(
                        'ALTER TABLE public.%I
                         FORCE ROW LEVEL SECURITY',
                        table_name
                        );

                EXECUTE format(
                        'CREATE POLICY %I
                         ON public.%I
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
                         )',
                        table_name || '_tenant_isolation',
                        table_name
                        );

            END LOOP;

    END;
$$;