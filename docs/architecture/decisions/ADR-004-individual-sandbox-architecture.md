# ADR-004: Individual Sandbox Architecture

**Status:** Accepted

**Date:** 2026-12-11

**Project:** CHARRON

## Context

CHARRON provides persistent organizational workspaces for
authorized customers. Authenticated individuals must also
be able to evaluate operational functionality without
establishing an organization or accessing customer data.

The sandbox must reuse existing application capabilities,
preserve organizational security controls, and provide
temporary, isolated operational workspaces.

This decision extends ADR-003 without replacing its
organizational isolation requirements.

## Decision

CHARRON will retain its modular monolith architecture
and introduce Sandbox Context as a fifth execution context.

The application will reuse existing operational frontend
components, domain services, repositories, and database
integrity mechanisms wherever practical.

## Execution Contexts

CHARRON recognizes five execution contexts:

1. Anonymous
2. Individual
3. Organization
4. Platform
5. Sandbox

Sandbox Context represents an authenticated individual
operating within an explicitly authorized, temporary
demonstration workspace.

Sandbox authorization does not confer organizational
membership, platform authority, or customer data access.

## Persistence Architecture

Persistent identity, authentication, organizational
administration, and platform administration remain bound
to the primary database.

Operational persistence will support explicit,
server-controlled datasource routing between:

- Persistent customer database.
- Temporary sandbox database.

Missing, invalid, expired, or inconsistent operational
context must fail closed.

Sandbox requests must never fall back to the customer
database.

Datasource selection must remain consistent throughout
active, nested, and suspended transactions.

Cross-database operational transactions are prohibited.

## Sandbox Database

CHARRON will maintain one separate sandbox database
shared by isolated individual sandbox sessions.

Each sandbox session will receive a synthetic organization
and the minimum synthetic identity and membership records
required to preserve database integrity.

Synthetic organizations must never exist in the persistent
customer database.

Actual authentication credentials and unnecessary personal
information must not be copied into the sandbox.

Common Flyway migrations will be reused where applicable.
Sandbox-specific extensions will be independently managed.

Customer data must never be copied into the sandbox.

## Authorization

Sandbox access will reuse the existing operational
permission vocabulary with an explicit permission policy.

Permitted capabilities:

- READ_OPERATIONAL_DATA
- MANAGE_EQUIPMENT
- MANAGE_CARGO
- MANAGE_MOVEMENTS
- MANAGE_LOADING_PLANS
- ISSUE_MANIFESTS
- DELETE_OPERATIONAL_DATA

Existing operational integrity rules remain applicable.

Denied capabilities:

- MANAGE_MEMBERS
- MANAGE_ORGANIZATION
- TRANSFER_OWNERSHIP
- DEACTIVATE_ORGANIZATION

All other permissions are denied unless explicitly approved.

Manifest issuance, dispatch authorization, movement
execution, and related activities are simulations.

Sandbox operations must not generate actual external
logistics execution or organizational collaboration.

## Database Security

The sandbox must preserve:

- Restricted runtime database privileges.
- Forced row-level security.
- Transaction-local tenant context.
- Organizational ownership constraints.
- Cross-tenant relationship protections.
- Operational integrity constraints.
- Historical record immutability during active sessions.

Sandbox runtime credentials must not authorize access
to the persistent customer database.

Sandbox lifecycle privileges must remain separate from
ordinary operational runtime privileges.

## Sandbox Lifecycle

The server controls sandbox provisioning, authorization,
expiration, reset, and destruction.

Each individual may maintain one active sandbox session.

Sandbox access expires at the earliest applicable event:

- Explicit logout.
- Authentication session expiration.
- Session termination.
- Midnight UTC.

Browser closure is not a reliable termination event.

Expired sessions must immediately become inaccessible.
Physical cleanup must be reliably completed through
a controlled server-side lifecycle mechanism.

Cleanup must account for concurrent requests, active
transactions, foreign keys, and historical immutability.

Cleanup failures must be recoverable and must not restore
access to expired sessions.

Sandbox cleanup privileges must never affect persistent
customer records.

Sandbox operational data must be excluded from permanent
backups and unnecessary application logs.

## Resource Controls

Initial configurable limits per sandbox:

- 25 equipment records.
- 500 cargo records.
- 25 loading plans.
- 25 movements.
- 25 manifests.
- One concurrent optimization job.
- One active sandbox session per individual.

Limits must be enforced server-side and remain effective
under concurrent requests.

Additional infrastructure-wide resource limits will be
established before public sandbox availability.

## Workspace Provisioning

Individuals will be offered two provisioning options:

### Empty Workspace

Provides an isolated workspace without prepopulated
operational records.

Individuals can establish their own simulated logistics
scenarios using existing CHARRON functionality.

### Demonstration Workspace

Provides curated equipment, cargo, loading arrangements,
and representative logistics scenarios.

Both options use the same sandbox architecture.

Empty workspace provisioning will be implemented first.

Demonstration data integration will follow independently
after sandbox isolation and lifecycle controls are validated.

External demonstration data requires verification of
availability, quality, privacy, and commercial usage rights.

## Frontend

Existing operational components will be reused.

The interface must clearly distinguish sandbox operations
from persistent organizational operations.

Individuals must be informed of temporary data retention,
resource limits, and simulated execution.

The frontend must provide a sandbox reset capability.

Operational state must be cleared when changing execution
context or terminating a sandbox session.

## Organizational Transition

Sandbox operational records must not be transferred into
persistent organizational workspaces.

Approved organizational onboarding establishes a clean
persistent workspace.

Organization creation authorization remains governed by
the existing account-bound authorization mechanism.

Sandbox provisioning must not bypass or consume
organization creation authorization.

## Validation Requirements

Validation must include:

- Sandbox-to-customer database isolation.
- Customer-to-sandbox database isolation.
- Cross-sandbox tenant isolation.
- Missing and invalid execution contexts.
- Unauthorized datasource selection.
- Active and suspended transaction context consistency.
- Connection pool reuse.
- Sandbox permission enforcement.
- Sandbox expiration and termination.
- Concurrent provisioning and resource enforcement.
- Cleanup and recovery after interrupted operations.
- Preservation of operational business invariants.
- Prevention of external operational side effects.
- Existing application and security regression suites.

Database security validation must use restricted
runtime credentials.

## Implementation Sequence

1. Establish explicit execution context boundaries.
2. Separate fixed and context-routed persistence.
3. Provision the sandbox database.
4. Establish sandbox authorization and lifecycle.
5. Enable empty workspace functionality.
6. Integrate curated demonstration data.
7. Complete retention and resource enforcement.
8. Conduct security and functional validation.
9. Deploy and perform acceptance testing.

Public sandbox access remains disabled until all
applicable security and lifecycle requirements are met.

## Consequences

This architecture introduces additional datasource,
transaction, authorization, and lifecycle responsibilities.

It preserves a single operational application while
providing meaningful individual evaluation capabilities.

Existing customer isolation and historical integrity
requirements remain unchanged.

Dedicated per-user databases, separate demonstration
applications, and microservices remain deferred.
