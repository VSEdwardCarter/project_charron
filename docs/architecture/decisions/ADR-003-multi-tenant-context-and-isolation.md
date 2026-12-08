
# ADR-003: Multi-Tenant Context and Isolation

**Status:** Accepted

**Project:** CHARRON

## Context

CHARRON is a commercial logistics orchestration platform supporting
multiple independent organizations within a shared application
and operational database.

Organizations may operate concurrently and may have different
users, resources, permissions, configurations, and business
requirements.

Users may belong to multiple organizations and operate within
different organizational contexts.

CHARRON must prevent unauthorized access, modification, disclosure,
or association of data across organizational boundaries while
preserving operational integrity and historical traceability.

Existing application-level authorization and repository-level
organization filtering provide an initial foundation but do not
independently enforce tenant isolation at the database level.

## Decision

CHARRON will retain its modular monolith architecture and implement
multi-tenant isolation through coordinated application, transaction,
database, and frontend security controls.

Tenant isolation is a foundational architectural requirement
rather than an optional application feature.

## Architectural Rules

1. Authentication establishes individual identity.

2. Organization membership establishes eligibility to operate
   within an organization.

3. Authorization establishes the actions permitted within
   that organization.

4. Tenant context establishes the organizational boundary
   applicable to an operation.

5. Database policies independently enforce the established
   organizational boundary.

6. Missing, invalid, or unauthorized context must result
   in denied access.

7. Platform administration does not implicitly grant access
   to customer operational data.

8. Tenant isolation must not depend exclusively on frontend
   behavior or repository query predicates.

## Execution Contexts

CHARRON will distinguish four execution contexts.

### Anonymous Context

- Supports authentication and explicitly public resources.
- Does not provide access to protected operational data.

### Individual Context

- Represents an authenticated individual.
- Supports identity, membership discovery, and authorized
  onboarding activities.
- Does not independently grant operational access.

### Organization Context

- Represents an authenticated individual operating within
  an authorized organization.
- Requires validated organization membership.
- Requires operation-specific authorization.
- Establishes the tenant boundary for operational data access.

### Platform Context

- Supports authorized CHARRON administration and provisioning.
- Remains separate from organization-level authority.
- Does not provide unrestricted access to customer data.
- Requires explicitly authorized provisioning or administrative
  operations.

## Tenant Context Resolution

- Resolve tenant context centrally within the backend.
- Derive individual identity from authenticated principals.
- Treat client-supplied organization identifiers as untrusted
  requests for context.
- Validate organization status, membership status, and user
  eligibility before establishing organization context.
- Preserve existing operation-specific permission enforcement.
- Establish context independently for each request.
- Do not use a mutable session-wide organization identifier
  as the authoritative tenant boundary.
- Prevent context leakage between requests, threads, users,
  organizations, and asynchronous operations.

## Data Ownership Classification

All persistent data must have an explicitly defined ownership
and access classification.

### Individual Data

Data associated with an individual identity, including users,
authentication credentials, and external identities.

### Organization Data

Customer-owned operational and administrative data, including
equipment, cargo, movements, loading plans, manifests,
organization profiles, and registrations.

### Platform Data

Data supporting CHARRON administration, customer onboarding,
provisioning, and platform-level operations.

### Shared Reference Data

Externally maintained reference information available to
authorized application workflows.

### System Data

Infrastructure and database management information, including
schema migration history.

Data classification determines the applicable access controls.

## Organizational Data Ownership

- Tenant-owned operational tables will contain an explicit,
  non-null organization identifier.
- Parent-child relationships must preserve organizational
  ownership consistency.
- Composite foreign keys or equivalent database-enforced
  integrity mechanisms must prevent cross-organization
  associations.
- Historical records must retain their original organizational
  ownership.
- Ownership identifiers must not be reassigned through normal
  operational workflows.
- Organization identifiers must originate from validated
  context rather than untrusted request payloads.
- Existing organization-scoped repository contracts will
  remain in place as an additional isolation mechanism.

## Database Privilege Separation

CHARRON will distinguish database administration, schema
management, and application runtime responsibilities.

### Database Administration

- Manages database infrastructure, roles, and recovery.
- Is not used for normal application operations.

### Database Migration

- Manages schema evolution through Flyway.
- Owns or has authorized control over application schema objects.
- Uses credentials separate from application runtime credentials.

### Application Runtime

- Performs authorized application data operations.
- Does not possess superuser privileges.
- Does not possess BYPASSRLS privileges.
- Does not own operational database tables.
- Cannot assume administrative or migration roles.
- Cannot modify database schemas or security policies.
- Receives only the database privileges required for application
  operations.

Application-level roles do not confer elevated database privileges.

## Transaction-Scoped Tenant Context

- Tenant-scoped database operations must execute within
  appropriately managed transactions.
- Validated tenant context must be established on the database
  connection participating in the transaction before accessing
  protected data.
- Database tenant context must be transaction-local.
- Context must expire when the transaction commits or rolls back.
- Connection pool reuse must not expose previous tenant context.
- Nested transactions must not silently change tenant identity.
- Newly established transactions must independently establish
  applicable tenant context.
- Missing or inconsistent context must fail closed.
- Tenant context establishment must be centralized rather than
  manually repeated throughout domain repositories.

## Row-Level Security

PostgreSQL Row-Level Security will provide database-level
enforcement of tenant isolation.

- Apply policies to tenant-owned operational tables.
- Restrict reads and modifications to the established
  organizational context.
- Validate inserted and updated record ownership.
- Deny tenant-owned data access when valid context is absent.
- Prevent application runtime roles from bypassing policies.
- Define individual, organizational administration, and platform
  access policies according to their respective responsibilities.
- Preserve narrowly authorized authentication, membership
  resolution, and provisioning workflows.
- Preserve existing database integrity constraints and
  operational invariants.

RLS supplements application authorization and does not replace it.

Database tenant context represents a validated application
decision. It does not independently authenticate the user
or protect against arbitrary compromise of trusted application
execution.

## Operational Integrity

- Preserve existing operational revision tracking.
- Preserve historical manifest immutability.
- Preserve equipment modification history.
- Preserve dispatch authorization and quality verification
  invariants.
- Retain SECURITY INVOKER execution for existing trigger
  functions unless an explicitly justified change is required.
- Validate trigger behavior under restricted runtime privileges
  and tenant isolation policies.
- Perform ownership migrations without changing historical
  business facts or operational revision values.

## External Integrations

### Shared Reference Databases

FMCSA and vPIC are shared authoritative reference sources.

- Application runtime access must be read-only.
- Read-only access must be enforced through database privileges.
- Reference data maintenance must use separate authorized
  credentials.
- Shared reference databases do not require organization-specific
  tenant context.
- Operational records derived from reference information remain
  subject to organizational ownership and isolation.

### Demonstration Data

OLIST remains a development and demonstration data source.

- Existing demonstration data may be preserved.
- Operational integration is deferred.
- Unrestricted production runtime access is not permitted.

### Future External Integrations

Customer-specific imported data must be classified and isolated
according to its organizational ownership.

External origin does not imply shared ownership.

## Frontend Context Management

- Preserve centralized authentication and operational API clients.
- Maintain organization selection independently within each
  browser workspace.
- Treat frontend organization selection as a preference rather
  than an authorization decision.
- Clear operational state when organization context changes.
- Reject responses associated with expired or superseded context.
- Prevent unauthorized caching or persistence of operational data.
- Handle account suspension, membership revocation, session
  expiration, and organization switching safely.

Future caches, exports, files, background jobs, and other derived
resources must preserve applicable tenant ownership.

## Security Validation

Tenant isolation must be validated through automated tests and
deployment acceptance testing.

Required validation includes:

- Unauthorized organization access.
- Cross-organization reads and modifications.
- Cross-organization record associations.
- Missing or invalid tenant context.
- Database queries without explicit organization predicates.
- Incorrect organization identifiers during inserts and updates.
- Concurrent operations involving independent organizations.
- Connection pool reuse across organizations.
- Transaction commit and rollback behavior.
- Membership revocation and account suspension.
- Organization switching across browser workspaces.
- Platform administration without implicit tenant access.
- Trigger execution under restricted database credentials.
- Preservation of historical and operational invariants.
- Read-only reference database access.
- Existing application regression tests.

Database isolation tests must execute using restricted runtime
credentials rather than administrative credentials.

## Implementation Direction

Implementation will proceed incrementally:

1. Separate database privileges.
2. Standardize operational data ownership.
3. Establish centralized tenant context.
4. Establish transaction-scoped database context.
5. Implement database isolation policies.
6. Secure shared reference database access.
7. Harden frontend context management.
8. Conduct comprehensive security and regression testing.
9. Deploy and validate the coordinated architecture.

Tenant isolation must be operational and validated before
organization onboarding is released to customers.

## Consequences

This decision introduces additional security infrastructure,
database ownership constraints, transaction requirements,
and validation responsibilities.

It reduces dependence on individual developers correctly
implementing organization filters in every operational query.

The architecture supports concurrent organizations within a
shared application and database without requiring separate
deployments for each customer.

The modular monolith remains the application architecture.

API gateways, external policy engines, distributed services,
and dedicated per-tenant databases remain deferred until
justified by product or operational requirements.
