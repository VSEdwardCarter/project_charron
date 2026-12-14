-- ============================================================
-- CHARRON V61
-- Shipment demand and cargo composition
-- ============================================================

CREATE TABLE public.shipments (

                                  id UUID PRIMARY KEY,

                                  organization_id UUID NOT NULL,

                                  reference VARCHAR(100) NOT NULL,

                                  origin_location_id UUID NOT NULL,
                                  destination_location_id UUID NOT NULL,

                                  available_for_pickup_at TIMESTAMPTZ NOT NULL,
                                  delivery_window_start TIMESTAMPTZ NOT NULL,
                                  delivery_window_end TIMESTAMPTZ NOT NULL,

                                  status VARCHAR(30) NOT NULL DEFAULT 'PENDING',

                                  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
                                  updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),

                                  CONSTRAINT fk_shipment_organization
                                      FOREIGN KEY (organization_id)
                                          REFERENCES public.organizations (id),

                                  CONSTRAINT uq_shipment_organization_id
                                      UNIQUE (organization_id, id),

                                  CONSTRAINT uq_shipment_organization_reference
                                      UNIQUE (organization_id, reference),

                                  CONSTRAINT fk_shipment_origin
                                      FOREIGN KEY (organization_id, origin_location_id)
                                          REFERENCES public.operational_locations (
                                                                                   organization_id,
                                                                                   id
                                              ),

                                  CONSTRAINT fk_shipment_destination
                                      FOREIGN KEY (organization_id, destination_location_id)
                                          REFERENCES public.operational_locations (
                                                                                   organization_id,
                                                                                   id
                                              ),

                                  CONSTRAINT chk_shipment_reference
                                      CHECK (length(btrim(reference)) > 0),

                                  CONSTRAINT chk_shipment_distinct_locations
                                      CHECK (
                                          origin_location_id <> destination_location_id
                                          ),

                                  CONSTRAINT chk_shipment_delivery_window
                                      CHECK (
                                          delivery_window_end > delivery_window_start
                                          ),

                                  CONSTRAINT chk_shipment_pickup_availability
                                      CHECK (
                                          available_for_pickup_at < delivery_window_end
                                          ),

                                  CONSTRAINT chk_shipment_status
                                      CHECK (
                                          status IN (
                                                     'PENDING',
                                                     'CANCELLED'
                                              )
                                          ),

                                  CONSTRAINT chk_shipment_timestamps
                                      CHECK (updated_at >= created_at)
);

CREATE INDEX idx_shipment_organization_status_window
    ON public.shipments (
                         organization_id,
                         status,
                         delivery_window_end
        );

CREATE INDEX idx_shipment_organization_origin
    ON public.shipments (
                         organization_id,
                         origin_location_id
        );

CREATE INDEX idx_shipment_organization_destination
    ON public.shipments (
                         organization_id,
                         destination_location_id
        );


-- ============================================================
-- Shipment cargo composition
-- ============================================================

CREATE TABLE public.shipment_cargo (

                                       id UUID PRIMARY KEY,

                                       organization_id UUID NOT NULL,

                                       shipment_id UUID NOT NULL,
                                       cargo_id UUID NOT NULL,

                                       quantity INTEGER NOT NULL,

                                       CONSTRAINT fk_shipment_cargo_shipment
                                           FOREIGN KEY (organization_id, shipment_id)
                                               REFERENCES public.shipments (
                                                                            organization_id,
                                                                            id
                                                   )
                                               ON DELETE CASCADE,

                                       CONSTRAINT fk_shipment_cargo_catalog
                                           FOREIGN KEY (organization_id, cargo_id)
                                               REFERENCES public.cargo (
                                                                        organization_id,
                                                                        id
                                                   ),

                                       CONSTRAINT uq_shipment_cargo_type
                                           UNIQUE (
                                                   organization_id,
                                                   shipment_id,
                                                   cargo_id
                                               ),

                                       CONSTRAINT chk_shipment_cargo_quantity
                                           CHECK (quantity > 0)
);

CREATE INDEX idx_shipment_cargo_organization_cargo
    ON public.shipment_cargo (
                              organization_id,
                              cargo_id
        );


-- ============================================================
-- Organizational ownership immutability
-- ============================================================

CREATE TRIGGER trg_00_prevent_organization_change
    BEFORE UPDATE ON public.shipments
    FOR EACH ROW
    WHEN (
        OLD.organization_id IS DISTINCT FROM
            NEW.organization_id
        )
EXECUTE FUNCTION
    public.prevent_organizational_ownership_change();

CREATE TRIGGER trg_00_prevent_organization_change
    BEFORE UPDATE ON public.shipment_cargo
    FOR EACH ROW
    WHEN (
        OLD.organization_id IS DISTINCT FROM
            NEW.organization_id
        )
EXECUTE FUNCTION
    public.prevent_organizational_ownership_change();


-- ============================================================
-- Tenant isolation
-- ============================================================

ALTER TABLE public.shipments
    ENABLE ROW LEVEL SECURITY;

ALTER TABLE public.shipments
    FORCE ROW LEVEL SECURITY;

CREATE POLICY shipments_tenant_isolation
    ON public.shipments
    AS PERMISSIVE
    FOR ALL
    TO PUBLIC
    USING (
    organization_id = public.current_organization_id()
    )
    WITH CHECK (
    organization_id = public.current_organization_id()
    );


ALTER TABLE public.shipment_cargo
    ENABLE ROW LEVEL SECURITY;

ALTER TABLE public.shipment_cargo
    FORCE ROW LEVEL SECURITY;

CREATE POLICY shipment_cargo_tenant_isolation
    ON public.shipment_cargo
    AS PERMISSIVE
    FOR ALL
    TO PUBLIC
    USING (
    organization_id = public.current_organization_id()
    )
    WITH CHECK (
    organization_id = public.current_organization_id()
    );