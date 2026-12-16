# CHARRON

**Cargo Handling, Allocation, Routing, Resource Orchestration & Networking**

A commercial logistics orchestration platform designed to support
owner-operators, small transportation businesses, growing carriers,
and enterprise logistics organizations through progressively
sophisticated operational workflows.

## Architecture

| Layer | Technology |
|---|---|
| Frontend | Svelte 5, TypeScript, Vite |
| User interface styling | Tailwind CSS |
| Backend | Java 21, Spring Boot |
| Persistence | PostgreSQL, JDBC |
| Schema management | Flyway |
| Geospatial visualization | OpenLayers |
| Spatial indexing | H3 |
| Cargo visualization | Three.js |
| Application architecture | Modular monolith |
| Deployment | Docker, AWS Lightsail beta environment |

The platform prioritizes operational correctness, tenant isolation,
resource efficiency, and incremental architectural evolution.

## Implemented Capabilities

### Identity and Organization Management

- Individual registration and organization onboarding.
- Organization membership and authorization.
- Organization-scoped operational data.
- Restricted database runtime identities.
- Isolated individual sandbox workspaces.
- Sandbox lifecycle management and synthetic data population.

### Fleet and Equipment

- Equipment registration and categorization.
- Equipment dimensions and weight specifications.
- Equipment specification history.
- Multiple cargo spaces per equipment asset.
- Vehicle reference data integration.
- Movement-specific equipment assignment.

### Cargo and Loading

- Cargo registration and measurement management.
- Packaging and handling characteristics.
- Explicit structural support capacity.
- Floor placement requirements.
- Horizontal orientation restrictions.
- Adaptive floor-first cargo placement.
- Controlled vertical stacking.
- Mathematical capacity prechecks.
- Independent placement validation.
- Equipment-wide payload feasibility.
- Deterministic computational safeguards.
- Persisted loading arrangements and freshness assessment.
- Interactive three-dimensional cargo visualization.

### Movement and Dispatch

- Movement planning.
- Equipment and cargo assignments.
- Manifest generation and lifecycle management.
- Physical verification workflows.
- Dispatch authorization and enforcement.
- Operational revision tracking.
- Transactional and concurrency controls.

### Geospatial and Demand Intelligence

- Geographic reference locations.
- H3-based spatial indexing.
- Geographic visualization.
- Shipment demand persistence.
- Inbound and outbound demand analytics.
- Synthetic commercial distribution dataset.

Shipment persistence and demand analytics are implemented.
Full shipment management and operational consolidation workflows
remain under development.

## Current Development Milestone

### 3.42 — Operational Planning and Optimization

Cargo handling, spatial placement, and equipment payload feasibility
have completed local implementation, automated regression testing,
and targeted browser acceptance testing.

The next major development increment addresses:

- Shipment consolidation.
- Equipment and cargo-space selection.
- Multi-stop operational planning.
- Stop sequencing.
- Reusable routes and recurring schedules.
- Operational cost estimation.

These planned capabilities are not represented as implemented
functionality.

## Optimization Boundaries

The current loading engine uses deterministic placement strategies
and independent feasibility validation.

It does not guarantee globally optimal cargo placement.

Modeled feasibility does not establish transportation safety.
Axle loading, center of gravity, cargo securement, and dynamic
transportation forces require additional analysis.

## Development

See [Development Standards](docs/DEVELOPMENT.md).

Architectural decisions are maintained in
[Architecture Decision Records](docs/architecture/decisions/).

Frontend development instructions are available in
[Frontend README](apps/web/README.md).
