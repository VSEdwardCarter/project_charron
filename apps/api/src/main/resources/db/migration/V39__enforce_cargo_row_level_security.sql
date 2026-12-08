-- ============================================================
-- V39: Cargo row-level security
-- ============================================================

ALTER TABLE public.cargo
    ENABLE ROW LEVEL SECURITY;

ALTER TABLE public.cargo
    FORCE ROW LEVEL SECURITY;

CREATE POLICY cargo_tenant_isolation
    ON public.cargo
    AS PERMISSIVE
    FOR ALL
    TO PUBLIC
    USING (
    organization_id = public.current_organization_id()
    )
    WITH CHECK (
    organization_id = public.current_organization_id()
    );