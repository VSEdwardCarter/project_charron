CREATE TABLE movement_dispatch_authorizations (

                                                  id UUID PRIMARY KEY,

                                                  movement_id UUID NOT NULL,

                                                  manifest_id UUID NOT NULL,

                                                  authorized_by UUID NOT NULL,

                                                  operational_revision BIGINT NOT NULL,

                                                  authorized_at TIMESTAMPTZ NOT NULL,

                                                  remarks TEXT,

                                                  CONSTRAINT fk_dispatch_authorization_movement
                                                      FOREIGN KEY (movement_id)
                                                          REFERENCES movements (id),

                                                  CONSTRAINT fk_dispatch_authorization_manifest
                                                      FOREIGN KEY (manifest_id)
                                                          REFERENCES movement_manifests (id),

                                                  CONSTRAINT chk_dispatch_authorization_revision
                                                      CHECK (operational_revision >= 0),

                                                  CONSTRAINT chk_dispatch_authorization_remarks
                                                      CHECK (remarks IS NULL OR BTRIM(remarks) <> '')

);

CREATE INDEX idx_dispatch_authorization_movement
    ON movement_dispatch_authorizations (
                                         movement_id,
                                         authorized_at DESC
        );

CREATE INDEX idx_dispatch_authorization_revision
    ON movement_dispatch_authorizations (
                                         movement_id,
                                         manifest_id,
                                         operational_revision
        );


-- Enforce movement and manifest association.

CREATE FUNCTION validate_dispatch_authorization_manifest()
    RETURNS TRIGGER
    LANGUAGE plpgsql
AS $$
BEGIN

    IF NOT EXISTS (
        SELECT 1
        FROM movement_manifests
        WHERE id = NEW.manifest_id
          AND movement_id = NEW.movement_id
    ) THEN

        RAISE EXCEPTION
            'Dispatch authorization manifest must belong to the movement'
            USING ERRCODE = '23514';

    END IF;

    RETURN NEW;

END;
$$;

CREATE TRIGGER trg_validate_dispatch_authorization_manifest
    BEFORE INSERT
    ON movement_dispatch_authorizations
    FOR EACH ROW
EXECUTE FUNCTION validate_dispatch_authorization_manifest();


-- Preserve historical authorization records.

CREATE FUNCTION prevent_dispatch_authorization_mutation()
    RETURNS TRIGGER
    LANGUAGE plpgsql
AS $$
BEGIN

    RAISE EXCEPTION
        'Dispatch authorization records are immutable'
        USING ERRCODE = '23514';

END;
$$;

CREATE TRIGGER trg_prevent_dispatch_authorization_mutation
    BEFORE UPDATE OR DELETE
    ON movement_dispatch_authorizations
    FOR EACH ROW
EXECUTE FUNCTION prevent_dispatch_authorization_mutation();

CREATE TRIGGER trg_prevent_dispatch_authorization_truncate
    BEFORE TRUNCATE
    ON movement_dispatch_authorizations
    FOR EACH STATEMENT
EXECUTE FUNCTION prevent_dispatch_authorization_mutation();