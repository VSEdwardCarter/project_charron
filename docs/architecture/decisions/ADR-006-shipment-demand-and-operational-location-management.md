# ADR-006: Shipment Demand and Operational Location Management

## Status

Accepted

## Context

CHARRON requires an explicit representation of transportation demand
that remains independent of movement planning and execution.

Organizations must be able to register physical operational locations,
define shipment requirements, identify cargo composition, establish pickup
availability and delivery constraints, and manage changes to demand before
those requirements are assigned to transportation resources.

The existing movement domain represents the planning and execution
of cargo transportation. It must not be overloaded to represent
unallocated shipment demand.

## Decision

Introduce shipment management and operational location management
as independent but related application capabilities within the existing
CHARRON modular monolith.

Expose these capabilities through the Transport Management workspace.

The workspace name is provisional and may evolve in response to
product feedback and organizational workflows.

### Operational locations

Operational locations are organization-owned physical locations used
as shipment origins and destinations.

An operational location contains:

- Stable identity and organization ownership.
- Location name and classification.
- Optional address information.
- Required country code.
- Required geographic coordinates.
- Coordinate provenance.
- Creation and modification timestamps.
- Optional association with a shared geographic reference.

Shared geographic references remain distinct from organization-owned
operational locations.

Initial user registration supports explicitly provided coordinates.
Coordinate provenance is established by the application rather than
accepted from the caller.

Geocoding, geographic reference selection, location modification,
and location deletion are deferred.

### Shipment demand

A shipment represents transportation demand and does not represent
an executed movement or an assigned transportation resource.

A shipment contains:

- Stable identity and organization ownership.
- Organization-unique reference.
- Operational origin and destination.
- Pickup availability.
- Delivery window.
- Cargo composition and quantities.
- Lifecycle status.
- Demand revision.
- Creation and modification timestamps.

Origins and destinations must belong to the shipment's organization
and must represent different operational locations.

Cargo lines reference existing organization-owned cargo definitions.

Shipment registration requires at least one cargo type.
Cargo quantities must be positive integers.
Duplicate cargo types are prohibited within a shipment.

### Shipment lifecycle

The initial supported statuses are:

- PENDING
- CANCELLED

Pending shipments may be modified or cancelled.

Cancellation preserves the shipment and its cargo composition while
removing it from active transportation demand.

Cancellation is not physical deletion.

Assignment, allocation, dispatch, and execution-related shipment
lifecycle states are deferred until their corresponding workflows
are established.

### Demand revision enforcement

Migration V65 introduces database-managed shipment demand revisions.

The revision represents changes to shipment-owned demand information,
including operational location references, temporal constraints,
shipment reference, lifecycle status, and cargo composition.

PostgreSQL triggers enforce revision advancement for applicable
changes.

Unchanged submissions do not require a new demand revision.

Shipment modification and cancellation require the caller to supply
the expected demand revision.

The application obtains the appropriate movement-independent
shipment row lock and verifies the expected revision within the
transaction before executing a change.

Concurrent or stale changes are rejected rather than silently
overwriting previously committed demand.

Changes to shared cargo characteristics or future transportation
resources are not represented by shipment demand revision alone.
Planning freshness will require consideration of the applicable
resource and catalog dependencies.

### Persistence

Retain the existing explicit SQL and JdbcTemplate persistence approach.

Do not introduce JPA, Hibernate, or another object-relational
mapping framework.

Application services establish transaction boundaries.

Repository writes require participation in an active transaction.

Shipment retrieval reconstructs complete shipment aggregates,
including cargo composition.

Pagination is applied to shipment headers before joining child
cargo records.

Reference search is case-insensitive, literal substring matching
and is applied before pagination.

Search remains organization-scoped and can be combined with
shipment status filtering.

### Tenant authorization

Retain existing authorization and database isolation mechanisms.

Introduce independent organizational permissions:

- MANAGE_SHIPMENTS
- MANAGE_LOCATIONS

These permissions are initially assigned to OWNER, ADMIN,
and OPERATOR roles.

Retrieval requires READ_OPERATIONAL_DATA.

VIEWER does not receive management permissions.

Persistent and sandbox operations share application contracts
while retaining physically isolated database execution modes.

Sandbox cleanup removes workspace-owned operational locations
and shipments without affecting persistent organization data
or shared geographic references.

### Frontend

Introduce the Transport Management navigation section with:

- Shipments workspace.
- Locations workspace.

Support shipment registration, retrieval, modification,
cancellation, status filtering, reference searching, and pagination.

Support operational location registration, retrieval, and pagination.

Location selectors reference registered operational locations
rather than free-text addresses.

Frontend management controls use backend-provided authorization
information.

Backend authorization remains authoritative.

Shipment modifications and cancellations submit the expected
demand revision. Conflicts require explicit retrieval and review
of the current authoritative shipment.

Date and time entry uses the browser timezone and is converted
to UTC for submission.

Authoritative location timezone management remains deferred.

## Consequences

### Benefits

- Independent representation of transportation demand.
- Explicit location and cargo relationships.
- Database-enforced concurrency and demand revision tracking.
- Retention of cancelled shipment records.
- Consistent persistent and sandbox workflows.
- Reusable foundations for future consolidation and planning.
- No additional infrastructure or persistence dependencies.

### Deferred capabilities

- Shipment consolidation.
- Shipment-to-movement allocation.
- Resource eligibility and allocation.
- Route optimization.
- Operational scheduling.
- Transportation tracking.
- Location-specific timezone management.
- Automated geocoding and spatial location selection.

These capabilities will be introduced through separate decisions
and implementation milestones.

## Related decisions

- ADR-001: Initial architecture.
- ADR-003: Multi-tenant context and isolation.
- ADR-004: Individual sandbox architecture.
- ADR-005: Cargo handling and loading feasibility.

## Related migrations

- V58: Geographic reference and operational location foundation.
- V61: Shipment foundation.
- V65: Shipment demand revision tracking.