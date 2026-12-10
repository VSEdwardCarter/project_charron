-- ============================================================
-- CHARRON Organization Creation Authorization
-- ============================================================
-- Platform-level authorization to establish an organization.
-- Independent of existing organizational membership.
-- ============================================================

CREATE TABLE public.organization_creation_authorizations (

                                                             id UUID PRIMARY KEY DEFAULT gen_random_uuid(),

                                                             user_id UUID NOT NULL
                                                                 REFERENCES public.users(id),

                                                             issued_by UUID NOT NULL
                                                                 REFERENCES public.users(id),

                                                             issued_at TIMESTAMPTZ NOT NULL
                                                                                 DEFAULT CURRENT_TIMESTAMP,

                                                             expires_at TIMESTAMPTZ NOT NULL
                                                                                 DEFAULT (CURRENT_TIMESTAMP + INTERVAL '7 days'),

                                                             consumed_at TIMESTAMPTZ,

                                                             revoked_at TIMESTAMPTZ,

                                                             organization_id UUID
                                                                 REFERENCES public.organizations(id),

                                                             CONSTRAINT chk_org_creation_authorization_expiration
                                                                 CHECK (expires_at > issued_at),

                                                             CONSTRAINT chk_org_creation_authorization_consumption
                                                                 CHECK (
                                                                     (consumed_at IS NULL AND organization_id IS NULL)
                                                                         OR
                                                                     (consumed_at IS NOT NULL AND organization_id IS NOT NULL)
                                                                     ),

                                                             CONSTRAINT chk_org_creation_authorization_consumed_at
                                                                 CHECK (
                                                                     consumed_at IS NULL
                                                                         OR (
                                                                         consumed_at >= issued_at
                                                                             AND consumed_at < expires_at
                                                                         )
                                                                     ),

                                                             CONSTRAINT chk_org_creation_authorization_revoked_at
                                                                 CHECK (
                                                                     revoked_at IS NULL
                                                                         OR revoked_at >= issued_at
                                                                     ),

                                                             CONSTRAINT chk_org_creation_authorization_terminal_state
                                                                 CHECK (
                                                                     consumed_at IS NULL
                                                                         OR revoked_at IS NULL
                                                                     ),

                                                             CONSTRAINT uq_org_creation_authorization_organization
                                                                 UNIQUE (organization_id)
);


CREATE INDEX idx_org_creation_authorizations_available
    ON public.organization_creation_authorizations (
                                                    user_id,
                                                    expires_at,
                                                    issued_at
        )
    WHERE consumed_at IS NULL
        AND revoked_at IS NULL;


-- No implicit access to platform authorization records.

REVOKE ALL PRIVILEGES
    ON TABLE public.organization_creation_authorizations
    FROM PUBLIC;