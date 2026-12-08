-- ============================================================
-- V43: Movement and manifest row-level security
-- ============================================================

DO $$
    DECLARE
        table_name TEXT;
    BEGIN

        FOREACH table_name IN ARRAY ARRAY[
            'movements',
            'movement_equipment_assignments',
            'movement_manifests',
            'manifest_lifecycle_events',
            'movement_dispatch_authorizations',
            'movement_quality_verifications'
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