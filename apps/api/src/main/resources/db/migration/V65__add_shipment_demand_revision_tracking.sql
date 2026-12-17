-- ============================================================
-- V65: Shipment Demand Revision Tracking
-- Project CHARRON
--
-- Purpose:
-- Track changes to shipment transportation requirements
-- and cargo composition.
--
-- The revision is an opaque change token, not a count
-- of user-initiated business operations.
--
-- Shared catalog and operational resource changes are
-- outside the shipment demand revision boundary.
-- ============================================================


-- ============================================================
-- 1. Shipment demand revision
-- ============================================================

ALTER TABLE public.shipments
    ADD COLUMN demand_revision BIGINT NOT NULL DEFAULT 0,
    ADD CONSTRAINT chk_shipment_demand_revision
        CHECK (demand_revision >= 0);


-- ============================================================
-- 2. Track shipment header changes
-- ============================================================

CREATE FUNCTION public.track_shipment_demand_change()
    RETURNS TRIGGER
    LANGUAGE plpgsql
    SET search_path = pg_catalog, public
AS $$
BEGIN

    IF TG_OP = 'INSERT' THEN

        NEW.demand_revision := 0;

        RETURN NEW;

    END IF;

    IF ROW(
        OLD.reference,
        OLD.origin_location_id,
        OLD.destination_location_id,
        OLD.available_for_pickup_at,
        OLD.delivery_window_start,
        OLD.delivery_window_end,
        OLD.status
        ) IS DISTINCT FROM ROW(
        NEW.reference,
        NEW.origin_location_id,
        NEW.destination_location_id,
        NEW.available_for_pickup_at,
        NEW.delivery_window_start,
        NEW.delivery_window_end,
        NEW.status
        ) THEN

        NEW.demand_revision :=
                OLD.demand_revision + 1;

    ELSIF NEW.demand_revision
        IS DISTINCT FROM OLD.demand_revision THEN

        -- Child dependency tracking may increment the
        -- parent revision without changing header fields.
        --
        -- Reject revision resets, decreases and jumps.

        IF NEW.demand_revision
            IS DISTINCT FROM OLD.demand_revision + 1 THEN

            RAISE EXCEPTION
                'Invalid shipment demand revision transition'
                USING ERRCODE = '23514';

        END IF;

    END IF;

    RETURN NEW;

END;
$$;


CREATE TRIGGER trg_track_shipment_demand_change
    BEFORE INSERT OR UPDATE
    ON public.shipments
    FOR EACH ROW
EXECUTE FUNCTION public.track_shipment_demand_change();


-- ============================================================
-- 3. Track shipment cargo composition changes
-- ============================================================

CREATE FUNCTION public.track_shipment_cargo_demand_change()
    RETURNS TRIGGER
    LANGUAGE plpgsql
    SET search_path = pg_catalog, public
AS $$
BEGIN

    -- An update that does not change the row does not
    -- change shipment demand.

    IF TG_OP = 'UPDATE'
        AND OLD IS NOT DISTINCT FROM NEW THEN

        RETURN NEW;

    END IF;


    -- --------------------------------------------------------
    -- Cargo addition
    -- --------------------------------------------------------

    IF TG_OP = 'INSERT' THEN

        UPDATE public.shipments
        SET demand_revision = demand_revision + 1
        WHERE organization_id = NEW.organization_id
          AND id = NEW.shipment_id;

        RETURN NEW;

    END IF;


    -- --------------------------------------------------------
    -- Cargo removal
    -- --------------------------------------------------------

    IF TG_OP = 'DELETE' THEN

        UPDATE public.shipments
        SET demand_revision = demand_revision + 1
        WHERE organization_id = OLD.organization_id
          AND id = OLD.shipment_id;

        -- During cascading shipment deletion, the parent
        -- shipment may no longer exist. This is valid.

        RETURN OLD;

    END IF;


    -- --------------------------------------------------------
    -- Cargo reassignment between shipments
    -- --------------------------------------------------------

    IF OLD.shipment_id IS DISTINCT FROM NEW.shipment_id THEN

        -- Acquire both parent locks in deterministic order.

        PERFORM shipment.id
        FROM public.shipments shipment
        WHERE shipment.organization_id = NEW.organization_id
          AND shipment.id IN (
                              OLD.shipment_id,
                              NEW.shipment_id
            )
        ORDER BY shipment.id
            FOR UPDATE;

        UPDATE public.shipments
        SET demand_revision = demand_revision + 1
        WHERE organization_id = NEW.organization_id
          AND id IN (
                     OLD.shipment_id,
                     NEW.shipment_id
            );

    ELSE

        -- Existing cargo composition changed within
        -- the same shipment.

        UPDATE public.shipments
        SET demand_revision = demand_revision + 1
        WHERE organization_id = NEW.organization_id
          AND id = NEW.shipment_id;

    END IF;

    RETURN NEW;

END;
$$;


CREATE TRIGGER trg_track_shipment_cargo_demand_change
    AFTER INSERT OR UPDATE OR DELETE
    ON public.shipment_cargo
    FOR EACH ROW
EXECUTE FUNCTION public.track_shipment_cargo_demand_change();


-- ============================================================
-- End V65
-- ============================================================