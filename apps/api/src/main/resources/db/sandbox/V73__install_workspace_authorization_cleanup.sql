-- ============================================================
-- CHARRON V73
--
-- Coordinate protected authorization issuance with workspace
-- termination and remove workspace-specific authorization
-- records as part of atomic physical cleanup.
-- ============================================================


-- ============================================================
-- Serialize authorization issuance with workspace deletion.
--
-- The issuer retains a shared workspace lock until its
-- authorization transaction commits.
--
-- Operational admission independently acquires its own
-- transaction-scoped shared workspace lock.
-- ============================================================

DO $migration$

    DECLARE

        v_definition TEXT;

        v_match_count INTEGER;

        v_expected CONSTANT TEXT :=

            $expected$    -- Confirm the exact workspace identity.$expected$;

        v_replacement CONSTANT TEXT :=

            $replacement$    -- Coordinate authorization issuance with physical
    -- workspace termination. Revalidate workspace identity
    -- after acquiring the shared transaction lock.

    PERFORM pg_advisory_xact_lock_shared(
        public.sandbox_workspace_lock_key(
            p_organization_id
        )
    );

    -- Confirm the exact workspace identity.$replacement$;

    BEGIN

        SELECT pg_get_functiondef(
                       'public.issue_sandbox_transaction_authorization(xid8,integer,uuid,uuid,uuid,uuid)'
                           ::regprocedure
               )
        INTO STRICT v_definition;

        v_match_count := (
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
                'Expected exactly one authorization issuance anchor; found %',
                v_match_count;

        END IF;

        IF position(
                   'pg_advisory_xact_lock_shared'
                   IN v_definition
           ) > 0 THEN

            RAISE EXCEPTION
                'Authorization issuance locking already installed';

        END IF;

        EXECUTE replace(
                v_definition,
                v_expected,
                v_replacement
                );

        SELECT pg_get_functiondef(
                       'public.issue_sandbox_transaction_authorization(xid8,integer,uuid,uuid,uuid,uuid)'
                           ::regprocedure
               )
        INTO STRICT v_definition;

        IF position(
                   v_replacement
                   IN v_definition
           ) = 0 THEN

            RAISE EXCEPTION
                'Authorization issuance locking installation failed';

        END IF;

    END;

$migration$;


-- ============================================================
-- Remove authorization records for the terminating workspace.
--
-- The existing termination function has already acquired its
-- exclusive session and workspace locks and rejected
-- conflicting identifiers at this point.
--
-- No admitted operational transaction can still hold a
-- shared workspace lock.
--
-- Authorization belonging to a transaction that has not yet
-- been admitted may also be removed. Such a transaction
-- cannot be admitted after workspace termination.
--
-- Execute before idempotent termination returns so that
-- retries can remove residual authorization records.
-- ============================================================

DO $migration$

    DECLARE

        v_definition TEXT;

        v_match_count INTEGER;

        v_expected CONSTANT TEXT :=

            $expected$    -- Successful termination retries are harmless.$expected$;

        v_replacement CONSTANT TEXT :=

            $replacement$    -- Remove protected transaction authorizations for this
    -- exact workspace while its exclusive lock is held.

    DELETE FROM public.sandbox_transaction_authorizations
    WHERE session_id = p_session_id
      AND organization_id = p_organization_id;

    -- Successful termination retries are harmless.$replacement$;

    BEGIN

        SELECT pg_get_functiondef(
                       'public.terminate_sandbox_workspace(uuid,uuid)'
                           ::regprocedure
               )
        INTO STRICT v_definition;

        v_match_count := (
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
                'Expected exactly one workspace cleanup anchor; found %',
                v_match_count;

        END IF;

        IF position(
                   'DELETE FROM public.sandbox_transaction_authorizations'
                   IN v_definition
           ) > 0 THEN

            RAISE EXCEPTION
                'Workspace authorization cleanup already installed';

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
                'Workspace authorization cleanup installation failed';

        END IF;

    END;

$migration$;


-- ============================================================
-- Preserve existing execution boundaries.
--
-- CREATE OR REPLACE FUNCTION retains existing ownership
-- and explicitly granted execution privileges.
-- ============================================================

REVOKE ALL ON FUNCTION
    public.issue_sandbox_transaction_authorization(
    XID8,
    INTEGER,
    UUID,
    UUID,
    UUID,
    UUID
    )
    FROM PUBLIC;

REVOKE ALL ON FUNCTION
    public.terminate_sandbox_workspace(
    UUID,
    UUID
    )
    FROM PUBLIC;


COMMENT ON FUNCTION
    public.issue_sandbox_transaction_authorization(
    XID8,
    INTEGER,
    UUID,
    UUID,
    UUID,
    UUID
    )
    IS 'Registers immutable transaction authorization while coordinating issuance with workspace termination.';