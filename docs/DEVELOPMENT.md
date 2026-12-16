# CHARRON — Development Standards

**Status:** Active
**Architecture:** Modular Monolith
**Backend:** Java 21 / Spring Boot

## 1. Development Principles

- Implement one verified increment at a time.
- Prioritize operational correctness over premature optimization.
- Separate domain logic from application frameworks.
- Maintain clear boundaries between logistics domains.
- Avoid unnecessary dependencies and distributed infrastructure.
- Preserve operational traceability.

## 2. Java Conventions

- Follow standard Java naming conventions.
- Use descriptive names representing logistics concepts.
- Organize packages by business domain.
- Keep classes focused on a single responsibility.
- Prefer constructor injection for dependencies.
- Use immutable value objects where appropriate.

## 3. Application Layers

Each business module follows:

- `web`: HTTP controllers and transport contracts.
- `application`: Use cases and transaction coordination.
- `domain`: Business models, rules, and invariants.
- `infrastructure`: Persistence and external integrations.

Domain code must not depend on Spring MVC, JPA, or infrastructure implementations.

Cross-domain access must occur through defined interfaces or application contracts.

## 4. API Standards

- Use explicit request and response DTOs.
- Validate incoming requests.
- Keep HTTP concerns outside domain models.
- Use consistent status codes and error responses.
- Do not expose persistence entities directly through APIs.
- Introduce API versioning when compatibility requirements justify it.

## 5. Persistence Standards

- PostgreSQL is the authoritative operational database.
- Manage database schema changes through versioned Flyway migrations.
- Never modify, rename, or remove an applied migration.
- Correct previously applied migrations through subsequent migrations.
- Preserve historical migration checksums.
- Resolve expected migration versions from the migration inventory
  rather than hardcoding version numbers.
- Validate database migration readiness before integration testing.
- Do not use automatic schema generation as the production migration mechanism.
- Enforce critical invariants through application logic and appropriate database constraints.
- Record significant operational state transitions.
- Use transactions for operations requiring atomic changes.

## 6. Testing Standards

- Unit-test domain invariants and business rules.
- Integration-test persistence and transactional behavior.
- Test HTTP contracts and input validation.
- Include concurrency tests for resource allocation and dispatch.
- Run relevant tests before committing implementation changes.
- Maintain separate persistent, sandbox, and concurrency test databases.
- Verify database identity and migration readiness before restricted
  integration test execution.
- Preserve restricted-runtime privileges during security testing.
- Use realistic operational fixtures with explicit required specifications.
- Do not weaken production invariants to accommodate outdated tests.
- Distinguish missing information from invalid operational conditions.
- Benchmark computationally expensive algorithms against representative
  and adversarial workloads.

### 6.1 Backend Verification

From `apps/api`:

    ./gradlew clean backendRegression

The backend regression includes:

- Persistent database migration preflight.
- Sandbox database migration preflight.
- Standard application and integration tests.
- Restricted-runtime security tests.
- Sandbox runtime tests.

Dedicated concurrency verification:

    ./gradlew runtimeConcurrencyTest

The concurrency database is disposable and provisioned from the
current persistent test database using
`scripts/concurrency-test-db.sh`.

Recreate the concurrency database when its migration inventory
is outdated.

### 6.2 Frontend Verification

From `apps/web`:

    npm run check
    npm run build

Perform targeted browser acceptance testing for user-facing changes.

Compilation success does not establish correct browser behavior.

### 6.3 Placement Performance Benchmark

From `apps/api`:

    ./gradlew cargoPlacementBenchmark -PbenchmarkMaxQuantity=1000

Placement benchmarking measures representative horizontal, mixed,
vertical, and mathematically infeasible workloads.

Benchmark results are environment-specific and do not constitute
production performance guarantees.

## 7. Git Standards

- Use `main` as the primary development branch.
- Make small, focused commits.
- Use descriptive commit messages.
- Do not commit credentials, generated build artifacts, or IDE-specific files.
- Verify the working tree and relevant tests before completing milestones.

## 8. Architecture Evolution

- Begin with a modular monolith.
- Introduce additional infrastructure only when justified by requirements.
- Keep graph databases and optimization engines optional.
- Document significant architectural changes using Architecture Decision Records.
- Maintain backward compatibility when introducing integrations or evolving API contracts.

## 9. Deployment Standards

The normal deployment progression is:

1. Local implementation.
2. Automated regression testing.
3. Local user acceptance testing.
4. Repository and documentation review.
5. Git commit and GitHub push.
6. Deployment host synchronization.
7. Database backup and migration verification.
8. Security provisioning verification.
9. Backend and frontend deployment.
10. Health checks and deployed acceptance testing.

GitHub remains the source distribution mechanism.

Do not implement untracked production changes directly on
the deployment host.

Preserve environment-specific configuration and secrets.

Do not reset operational databases as part of routine deployment.

## 10. Verification

A development milestone is complete only when its implementation and expected behavior have been verified.

Documentation and architectural decisions do not constitute implemented functionality.
