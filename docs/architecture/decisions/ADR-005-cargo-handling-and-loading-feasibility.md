# ADR-005 — Cargo Handling and Loading Feasibility

## Status

Accepted

## Date

2026-12-15

## Context

CHARRON requires the ability to determine whether assigned
cargo can be accommodated by available transportation
equipment.

Geometric placement alone is insufficient to establish
operational feasibility. Cargo packaging, orientation,
structural support, weight, and equipment payload limitations
must also be considered.

The platform must support these calculations without requiring
additional distributed infrastructure, external optimization
services, or specialized commercial solvers.

The loading capability establishes a foundation for future
shipment consolidation, equipment selection, route planning,
and operational cost estimation.

## Decision

Implement deterministic cargo placement and feasibility
validation within the existing modular monolith.

Maintain separate responsibilities for:

- Cargo characteristics.
- Spatial placement generation.
- Structural support validation.
- Equipment payload evaluation.
- Computational safeguards.
- Arrangement persistence and freshness.
- Frontend visualization.

The backend remains authoritative for operational feasibility.

## 1. Cargo Characteristics

Cargo measurements represent the transportation handling
unit, including applicable packaging.

Measurements include:

- Gross weight.
- External length.
- External width.
- External height.

Packaging characteristics include:

- Packaging type.
- Enclosed packaging indicator.
- Palletized packaging indicator.

Handling characteristics include:

- Stackability.
- Maximum supported weight.
- Floor placement requirement.
- Horizontal orientation policy.

Unknown characteristics remain explicitly unknown.

Packaging classification does not establish structural
strength. A crate, carton, or pallet must not be assumed
capable of supporting additional cargo solely because of
its packaging type.

## 2. Conservative Handling Policies

The loading engine applies conservative rules when handling
information is incomplete.

- Unknown orientation policy prohibits horizontal rotation.
- Unknown floor placement permission prohibits elevation.
- Unknown structural capacity prohibits supporting cargo.
- Positive structural support capacity requires explicit
  stackability permission.
- Explicitly non-load-bearing cargo cannot support other
  cargo units.

These restrictions prevent unsupported assumptions while
allowing ordinary floor placement where appropriate.

## 3. Adaptive Placement Strategy

The loading engine prioritizes floor placement.

The placement process consists of:

1. Input and dimensional validation.
2. Mathematical capacity prechecks.
3. Cargo modeling quantity validation.
4. Deterministic horizontal placement strategies.
5. Controlled vertical placement when necessary.
6. Independent validation of generated placements.

Horizontal strategies evaluate alternative cargo ordering
based on:

- Original assignment order.
- Descending footprint area.
- Descending longest dimension.
- Descending shortest dimension.

Horizontal rotation is permitted only when explicitly
authorized by the cargo orientation policy.

Vertical placement is considered when horizontal strategies
cannot accommodate all cargo and the cargo space has a
known usable height.

The engine returns the first independently validated
arrangement.

The placement process is heuristic and does not guarantee
globally optimal packing or exhaustive exploration of all
possible arrangements.

## 4. Structural Support Validation

Elevated cargo must satisfy explicit placement and support
requirements.

Structural validation evaluates:

- Floor placement restrictions.
- Vertical contact with supporting cargo.
- Complete footprint containment.
- Supporting cargo stackability.
- Known structural support capacity.
- Known supported cargo weight.
- Cumulative supported weight.
- Propagation of weight through stacked cargo.

The current implementation requires a single supporting
cargo unit beneath each elevated cargo unit.

Bridging across multiple supporting units, unsupported
overhang, and floating cargo are not permitted.

Structural support validation is a modeled assessment of
declared characteristics. It is not a physical engineering
certification.

## 5. Mathematical Capacity Prechecks

Mathematical capacity prechecks reject arrangements that
violate necessary spatial conditions before expensive
placement calculations begin.

Prechecks include:

- Required floor footprint compared with available floor area.
- Total cargo volume compared with known cargo-space volume.

Exact arithmetic is used where necessary to prevent
integer overflow.

Passing these prechecks does not establish that a valid
arrangement exists.

## 6. Equipment Payload Feasibility

Payload feasibility is evaluated across all loading plans
associated with the same equipment within a movement.

Individual cargo-space arrangements must not independently
consume the entire equipment payload allowance.

The current capacity basis is the equipment's baseline
weight specifications.

Available payload considers:

- Empty equipment weight.
- Gross weight rating.
- Rated payload capacity.

The aggregate evaluation distinguishes:

- Known assigned cargo weight.
- Complete assigned cargo weight.
- Cargo lines with missing or unusable weight.
- Available payload capacity.
- Remaining payload capacity.

Known assigned weight exceeding available capacity
establishes an overload even when additional cargo weights
remain unknown.

Unknown capacity or incomplete cargo weight information
otherwise prevents confirmation of payload feasibility.

An overloaded arrangement is rejected before spatial
placement is attempted.

Movement-specific equipment configuration adjustments
are not currently included in this capacity calculation.

## 7. Feasibility Status

Spatial feasibility and equipment payload feasibility are
evaluated separately.

Overall arrangement statuses include:

- VALID
- INVALID
- INDETERMINATE
- NOT_PLACED

Spatial feasibility additionally supports:

- NOT_EVALUATED

Payload feasibility statuses include:

- FEASIBLE
- EXCEEDS_CAPACITY
- INDETERMINATE

A valid movement arrangement requires both valid spatial
placement and feasible equipment payload.

Spatially valid placements may exist when equipment payload
feasibility remains indeterminate.

An unsuccessful heuristic search does not establish
mathematical impossibility.

Computational exhaustion is reported as indeterminate,
not as physical infeasibility.

## 8. Computational Safeguards

Placement calculations execute within configurable
computational limits.

Default modeled cargo quantity limit:

    1,000 individual handling units per arrangement

Configuration:

    CHARRON_LOADING_MAX_MODELED_UNITS

Default computational work budget:

    500,000,000 modeled operations per arrangement

Configuration:

    CHARRON_LOADING_MAX_COMPUTATION_WORK

The deterministic work budget measures:

- Candidate placement evaluations.
- Collision comparisons.
- Structural support comparisons.

The budget is shared across placement generation and
subsequent independent validation.

Exceeding a computational limit produces an indeterminate
result without exposing incomplete placements as valid.

These controls bound modeled quantity and instrumented
computational operations. They are not comprehensive
limits on execution time, memory consumption, or concurrent
request volume.

## 9. Performance Evidence

A dedicated benchmark evaluates horizontal, mixed,
vertical, and mathematically infeasible workloads.

The local benchmark evaluated quantities of:

    10, 50, 100, 250, 500, and 1,000 units

Representative final median generation times at 1,000 units:

| Workload | Median generation time |
|---|---:|
| Horizontal | 2.764 ms |
| Mixed | 1.979 ms |
| Vertical | 923.923 ms |
| Mathematical rejection | 0.002 ms |

All 24 benchmark workload and quantity combinations
produced their expected outcomes.

The representative 1,000-unit vertical workload consumed
approximately 392 million instrumented operations,
including subsequent independent validation.

These measurements are specific to the local benchmark
environment and selected workloads.

They do not establish production latency guarantees or
worst-case performance bounds.

## 10. Arrangement Persistence

Independent loading previews are hypothetical and are
not persisted.

Movement-connected loading arrangements use authoritative
operational cargo and equipment data.

Generated movement arrangements preserve:

- Cargo assignments.
- Cargo measurements.
- Packaging and handling characteristics.
- Cargo-space specifications.
- Spatial feasibility results.
- Equipment payload feasibility results.
- Generated placement coordinates.
- Arrangement timestamps.

Arrangement generation and persistence participate in the
existing movement-level transactional locking workflow.

The application persists generated results through a typed
internal service boundary rather than accepting arbitrary
caller-provided arrangement snapshots.

Persistence of an invalid or indeterminate calculation
does not authorize physical loading or dispatch.

## 11. Arrangement Freshness

Persisted arrangements are evaluated against current
operational inputs before being treated as current.

Freshness evaluation includes:

- Movement and equipment assignment.
- Cargo assignment identity and quantity.
- Cargo dimensions and gross weight.
- Packaging and handling characteristics.
- Cargo-space geometry.
- Current aggregate payload feasibility.

Legacy snapshots lacking required feasibility inputs
must be regenerated.

Computational configuration changes are not currently
included in arrangement freshness evaluation.

Existing movement revision, manifest, physical verification,
and dispatch authorization controls remain applicable.

## 12. Frontend Visualization

The frontend presents spatial feasibility independently
from overall movement arrangement feasibility.

Spatially valid arrangements may be visualized while
equipment payload feasibility remains unresolved.

The frontend must clearly communicate that such an
arrangement is not fully feasible.

Three.js visualization uses:

- Instanced cargo bodies.
- Batched cargo outlines.
- Deterministic cargo identity colors.
- Cargo quantity legends.
- On-demand rendering.
- Interactive camera controls.
- WebGL failure handling.
- Rendering resource disposal.

Visualization preserves backend placement coordinates,
dimensions, and orientation.

The frontend does not independently generate or authorize
operational cargo placements.

## 13. Persistence and Migration Strategy

Cargo handling characteristics are persisted in PostgreSQL
using versioned Flyway migrations.

V63 was inadvertently applied as an empty migration during
local development.

The applied migration is preserved unchanged to maintain
migration history and checksum consistency.

V64 contains the corrective cargo schema changes and
associated database constraints.

Existing cargo records retain conservative unknown
characteristics unless explicitly populated.

## 14. Verification

The implementation has undergone local verification through:

- Cargo domain and persistence tests.
- Orientation enforcement tests.
- Structural support validation tests.
- Adaptive placement tests.
- Mathematical capacity tests.
- Aggregate payload feasibility tests.
- Computational limit enforcement tests.
- Arrangement persistence and freshness tests.
- Movement concurrency tests.
- Restricted-runtime security regression.
- Sandbox lifecycle and population regression.
- Frontend compilation.
- Targeted local browser acceptance testing.

Browser acceptance testing verified:

- Synthetic dataset population.
- Cargo registration and catalog presentation.
- Floor-first placement.
- Mathematical floor capacity rejection.
- Controlled vertical stacking.
- Equipment payload calculation.
- Equipment overload rejection.
- Arrangement persistence and freshness.
- Interactive cargo visualization.

Dispatch integration fixtures were updated to provide
explicit equipment weight specifications required by
the enhanced loading engine.

Production dispatch and security requirements were not
weakened to accommodate previous test fixtures.

## 15. Alternatives Considered

### Geometry-only placement

Rejected because spatial accommodation alone does not
establish operational loading feasibility.

### Unrestricted vertical stacking

Rejected because packaging and geometry do not establish
structural load-bearing capacity.

### Always optimize vertical utilization

Rejected because unnecessary stacking increases operational
complexity and introduces additional handling requirements.

### External optimization service

Deferred because the current requirements can be supported
within the existing modular monolith.

### Exhaustive placement search

Rejected for the current increment due to computational
cost and uncertain resource requirements.

## 16. Consequences

### Positive

- More realistic cargo placement decisions.
- Explicit handling and structural constraints.
- Equipment-wide payload evaluation.
- Conservative treatment of incomplete information.
- Bounded modeled quantity and computational work.
- Improved operational traceability.
- Reduced client-side visualization resource consumption.
- Foundation for future shipment consolidation.
- No additional infrastructure dependencies.

### Limitations

- Placement is heuristic rather than globally optimal.
- Multi-support cargo bridging is unsupported.
- Load-bearing characteristics depend on declared data.
- Baseline equipment capacity excludes movement-specific
  configuration adjustments.
- Concurrent placement admission control is not implemented.
- Browser performance at maximum modeled quantity has not
  been formally benchmarked.
- Deterministic cargo colors may occasionally be similar.

### Transportation Safety Boundary

The current implementation does not evaluate:

- Axle weight distribution.
- Center of gravity.
- Cargo securement.
- Dynamic transportation forces.
- Contact pressure and material deformation.
- Regulatory transportation weight limits.
- Physical loading accessibility and handling equipment.

Modeled feasibility must not be represented as a
certification of transportation safety.

## 17. Future Evolution

This architecture provides a foundation for:

- Shipment consolidation.
- Multi-equipment cargo allocation.
- Cargo-space selection.
- Multi-stop loading and unloading sequences.
- Route and schedule planning.
- Equipment utilization optimization.
- Operational cost estimation.
- Movement-specific payload assessment.
- Advanced structural and transportation safety analysis.

Future enhancements must preserve the distinction between
modeled feasibility, physical verification, and operational
authorization.

Additional infrastructure and optimization services should
be introduced only when demonstrated requirements justify
their cost and complexity.