package com.charron.api.security.sandbox.web;

import com.charron.api.security.sandbox.application.SandboxMaintenanceService;
import com.charron.api.security.sandbox.infrastructure.SyntheticDataset;
import com.charron.api.support.AuthenticatedHttpTestFixture;
import com.charron.api.support.OrganizationTestFixture;

import com.charron.api.routing.application.RoadRoutingProvider;
import com.charron.api.routing.domain.RoadRouteGeometry;
import com.charron.api.routing.domain.RoadRouteLeg;
import com.charron.api.routing.domain.RoadRoutingOutcome;
import com.charron.api.routing.domain.RoadRoutingRequest;
import com.charron.api.routing.domain.RoutingProvenance;

import com.charron.api.security.tenant.application.TenantContextHolder;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.annotation.DirtiesContext;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "charron.sandbox.recovery.enabled=false",
                "charron.routing.valhalla.enabled=false"
        }
)
@Import(
        RuntimeSandboxCargoHttpIntegrationTest
                .RoutingTestConfiguration.class
)
@ActiveProfiles({
        "test",
        "restricted-runtime",
        "security-test",
        "sandbox-test"
})
@DirtiesContext(
        classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD
)
class RuntimeSandboxCargoHttpIntegrationTest {

    private static final String WORKSPACES =
            "/api/sandbox/workspaces";

    private static final String TEST_PASSWORD =
            "Charron-Sandbox-HTTP-Test-Only";

    @LocalServerPort
    private int port;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private SandboxMaintenanceService maintenanceService;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private RecordingRoutingProvider routingProvider;

    private JdbcTemplate persistentAdmin;

    private JdbcTemplate sandboxAdmin;

    private final java.util.List<UUID> syntheticGeographicFixtures =
            new java.util.ArrayList<>();

    private UUID userA;
    private UUID userB;

    private UUID organizationId;

    private HttpClient clientA;
    private HttpClient clientB;

    private AuthenticatedHttpTestFixture fixtureA;
    private AuthenticatedHttpTestFixture fixtureB;

    private String csrfA;
    private String csrfB;

    // ========================================================
    // Fixture lifecycle
    // ========================================================

    @BeforeEach
    void setUp() throws Exception {

        persistentAdmin = adminDatabase("charron_test");

        sandboxAdmin = adminDatabase("charron_test_sandbox");

        userA = UUID.randomUUID();
        userB = UUID.randomUUID();

        createUser(userA);
        createUser(userB);

        organizationId =
                OrganizationTestFixture.create(persistentAdmin);

        createMembership(userA, organizationId);

        clientA = createHttpClient();
        clientB = createHttpClient();

        fixtureA = new AuthenticatedHttpTestFixture(
                clientA,
                port
        );

        fixtureB = new AuthenticatedHttpTestFixture(
                clientB,
                port
        );

        csrfA = fixtureA.authenticate(
                userA + "@example.test",
                TEST_PASSWORD
        );

        csrfB = fixtureB.authenticate(
                userB + "@example.test",
                TEST_PASSWORD
        );
    }

    @AfterEach
    void tearDown() throws Exception {

        try {

            if (fixtureA != null) {
                fixtureA.logout();
            }

        } finally {

            try {

                if (fixtureB != null) {
                    fixtureB.logout();
                }

            } finally {

                try {

                    cleanupFixtures();

                    removeSyntheticGeographicFixtures();

                } finally {

                    if (clientA != null) {
                        clientA.close();
                    }

                    if (clientB != null) {
                        clientB.close();
                    }
                }
            }
        }
    }

    // ========================================================
    // Complete authenticated cargo workflow
    // ========================================================

    // ========================================================
    // Equipment-specific transportation assessment
    // ========================================================

    @Test
    void immediateTerminationAndRecoveryCanOverlapSafely()
            throws Exception {

        UUID sessionId = createWorkspace();

        UUID syntheticOrganizationId =
                findSyntheticOrganization(sessionId);

        var executor =
                java.util.concurrent.Executors
                        .newFixedThreadPool(2);

        try (var connection = java.util.Objects.requireNonNull(
                sandboxAdmin.getDataSource()
        ).getConnection()) {

            connection.setAutoCommit(false);

            try {

                // Hold the workspace lock to ensure both
                // termination paths overlap deterministically.

                try (var statement = connection.prepareStatement(
                        """
                        SELECT pg_advisory_xact_lock(
                            public.sandbox_workspace_lock_key(?)
                        )
                        """
                )) {

                    statement.setObject(
                            1,
                            syntheticOrganizationId
                    );

                    statement.execute();
                }

                var immediate = executor.submit(() ->
                        workflowRequest(
                                "DELETE",
                                workspacePath(sessionId),
                                null
                        )
                );

                // Wait until access revocation commits.

                awaitTerminationCondition(() ->
                        "TERMINATING".equals(
                                persistentAdmin.queryForObject(
                                        """
                                        SELECT status::TEXT
                                        FROM public.sandbox_sessions
                                        WHERE id = ?
                                        """,
                                        String.class,
                                        sessionId
                                )
                        )
                );

                var recovery = executor.submit(() ->
                        maintenanceService.execute(
                                100,
                                1000
                        )
                );

                // Both lifecycle requests must be waiting
                // on advisory locks before cleanup proceeds.

                awaitTerminationCondition(() ->

                        sandboxAdmin.queryForObject(
                                """
                                SELECT COUNT(*)::INTEGER
                                FROM pg_stat_activity
                                WHERE datname = current_database()
                                  AND usename =
                                      'charron_test_sandbox_lifecycle'
                                  AND wait_event_type = 'Lock'
                                  AND wait_event = 'advisory'
                                """,
                                Integer.class
                        ) >= 2
                );

                assertFalse(immediate.isDone());
                assertFalse(recovery.isDone());

                connection.commit();

                expectStatus(
                        immediate.get(
                                30,
                                java.util.concurrent.TimeUnit.SECONDS
                        ),
                        204
                );

                var recovered = recovery.get(
                        30,
                        java.util.concurrent.TimeUnit.SECONDS
                );

                assertTrue(
                        recovered.successful(),
                        recovered.toString()
                );

                assertSessionStatus(
                        sessionId,
                        "TERMINATED"
                );

                assertWorkspaceRemoved(
                        sessionId,
                        syntheticOrganizationId
                );

            } finally {

                connection.rollback();
            }

        } finally {

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            30,
                            java.util.concurrent.TimeUnit.SECONDS
                    )
            );
        }
    }

    private void awaitTerminationCondition(

            java.util.function.BooleanSupplier condition

    ) throws InterruptedException {

        long deadline = System.nanoTime()
                + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);

        while (System.nanoTime() < deadline) {

            if (condition.getAsBoolean()) {
                return;
            }

            Thread.sleep(25);
        }

        fail("Expected concurrent termination state was not observed");
    }

    @Test
    void immediateTerminationIsOwnerScopedAndIdempotent()
            throws Exception {

        UUID sessionId = createWorkspace();

        UUID syntheticOrganizationId =
                findSyntheticOrganization(sessionId);

        // A different authenticated user cannot initiate
        // termination, even with a valid CSRF token.

        expectStatus(
                send(
                        clientB,
                        fixtureB,
                        "DELETE",
                        workspacePath(sessionId),
                        csrfB,
                        null
                ),
                403
        );

        assertSessionStatus(sessionId, "ACTIVE");

        // The owning session completes termination immediately.

        var completed = workflowRequest(
                "DELETE",
                workspacePath(sessionId),
                null
        );

        expectStatus(completed, 204);

        assertEquals(
                "no-store",
                completed.headers()
                        .firstValue("Cache-Control")
                        .orElseThrow()
        );

        assertSessionStatus(sessionId, "TERMINATED");

        assertWorkspaceRemoved(
                sessionId,
                syntheticOrganizationId
        );

        // The original authenticated owner can safely retry.

        expectStatus(
                workflowRequest(
                        "DELETE",
                        workspacePath(sessionId),
                        null
                ),
                204
        );

        assertSessionStatus(sessionId, "TERMINATED");

        assertWorkspaceRemoved(
                sessionId,
                syntheticOrganizationId
        );

        // Ownership remains enforced after termination.

        expectStatus(
                send(
                        clientB,
                        fixtureB,
                        "DELETE",
                        workspacePath(sessionId),
                        csrfB,
                        null
                ),
                403
        );
    }

    @Test
    void equipmentAssessmentRespectsCapacityIsolationAndLifecycle()
            throws Exception {

        String persistentBase =
                "/api/organizations/" + organizationId;

        var persistent = seedEquipmentAssessmentFixture(

                persistentAdmin,
                organizationId,
                persistentBase,
                12_000_000L
        );

        UUID sessionId = createWorkspace();

        UUID sandboxOrganizationId =
                findSyntheticOrganization(sessionId);

        String sandboxBase =
                workspacePath(sessionId) + "/operations";

        var sandbox = seedEquipmentAssessmentFixture(

                sandboxAdmin,
                sandboxOrganizationId,
                sandboxBase,
                8_000_000L
        );

        String persistentPath =
                equipmentAssessmentPath(persistentBase, persistent);

        String sandboxPath =
                equipmentAssessmentPath(sandboxBase, sandbox);

        String persistentQuery = equipmentAssessmentQuery(

                persistent,
                persistent.equipmentId(),
                persistent.cargoSpaceId(),
                persistent.referenceRevision()
        );

        String sandboxQuery = equipmentAssessmentQuery(

                sandbox,
                sandbox.equipmentId(),
                sandbox.cargoSpaceId(),
                sandbox.referenceRevision()
        );

        var persistentBefore =
                equipmentAssessmentDatabaseState(
                        persistentAdmin,
                        organizationId
                );

        var sandboxBefore =
                equipmentAssessmentDatabaseState(
                        sandboxAdmin,
                        sandboxOrganizationId
                );

        // Identical cargo, different equipment capacity.

        JsonNode persistentResult = expectJson(

                send(
                        clientA,
                        fixtureA,
                        "GET",
                        persistentPath + persistentQuery,
                        null,
                        null
                ),
                200
        );

        JsonNode sandboxResult = expectJson(

                send(
                        clientA,
                        fixtureA,
                        "GET",
                        sandboxPath + sandboxQuery,
                        null,
                        null
                ),
                200
        );

        assertEquipmentAssessmentResponse(

                persistentResult,
                persistent,
                "12000000",
                "FEASIBLE",
                "SATISFIES_MODELED_CONSTRAINTS"
        );

        assertEquipmentAssessmentResponse(

                sandboxResult,
                sandbox,
                "8000000",
                "EXCEEDS_CAPACITY",
                "EXCEEDS_MODELED_CONSTRAINTS"
        );

        assertEquals(

                "1000000",

                persistentResult.path("payload")
                        .path("minimumRemainingPayloadGrams")
                        .asText()
        );

        assertTrue(

                sandboxResult.path("payload")
                        .path("minimumRemainingPayloadGrams")
                        .isNull()
        );

        assertEquals(

                1,

                sandboxResult.path("payload")
                        .path("overloadedStops")
                        .size()
        );

        assertEquals(

                "SECOND_PICKUP",

                sandboxResult.path("payload")
                        .path("overloadedStops")
                        .get(0)
                        .asText()
        );

        // Repeated assessments do not modify database records.

        assertEquals(

                persistentResult,

                expectJson(
                        send(
                                clientA,
                                fixtureA,
                                "GET",
                                persistentPath + persistentQuery,
                                null,
                                null
                        ),
                        200
                )
        );

        assertEquals(

                sandboxResult,

                expectJson(
                        send(
                                clientA,
                                fixtureA,
                                "GET",
                                sandboxPath + sandboxQuery,
                                null,
                                null
                        ),
                        200
                )
        );

        // Stale shipment demand revision.

        String staleQuery = equipmentAssessmentQuery(

                persistent,
                persistent.equipmentId(),
                persistent.cargoSpaceId(),
                persistent.referenceRevision() + 1L
        );

        JsonNode conflict = expectJson(

                send(
                        clientA,
                        fixtureA,
                        "GET",
                        persistentPath + staleQuery,
                        null,
                        null
                ),
                409
        );

        assertEquals(

                "TRANSPORTATION_SHIPMENT_DEMAND_REVISION_CHANGED",

                conflict.path("code").asText()
        );

        assertTrue(
                conflict.path("refreshRequired").asBoolean()
        );

        // Missing equipment and cargo space.

        expectStatus(

                send(
                        clientA,
                        fixtureA,
                        "GET",
                        persistentPath + equipmentAssessmentQuery(

                                persistent,
                                UUID.randomUUID(),
                                persistent.cargoSpaceId(),
                                persistent.referenceRevision()
                        ),
                        null,
                        null
                ),
                404
        );

        expectStatus(

                send(
                        clientA,
                        fixtureA,
                        "GET",
                        persistentPath + equipmentAssessmentQuery(

                                persistent,
                                persistent.equipmentId(),
                                UUID.randomUUID(),
                                persistent.referenceRevision()
                        ),
                        null,
                        null
                ),
                404
        );

        // Equipment from the persistent database cannot be
        // evaluated against sandbox shipments.

        expectStatus(

                send(
                        clientA,
                        fixtureA,
                        "GET",
                        sandboxPath + equipmentAssessmentQuery(

                                sandbox,
                                persistent.equipmentId(),
                                persistent.cargoSpaceId(),
                                sandbox.referenceRevision()
                        ),
                        null,
                        null
                ),
                404
        );

        // Sandbox equipment cannot be evaluated against
        // persistent organization shipments.

        expectStatus(

                send(
                        clientA,
                        fixtureA,
                        "GET",
                        persistentPath + equipmentAssessmentQuery(

                                persistent,
                                sandbox.equipmentId(),
                                sandbox.cargoSpaceId(),
                                persistent.referenceRevision()
                        ),
                        null,
                        null
                ),
                404
        );

        // Cross-database cargo space identifiers are inaccessible.

        expectStatus(

                send(
                        clientA,
                        fixtureA,
                        "GET",
                        sandboxPath + equipmentAssessmentQuery(

                                sandbox,
                                sandbox.equipmentId(),
                                persistent.cargoSpaceId(),
                                sandbox.referenceRevision()
                        ),
                        null,
                        null
                ),
                404
        );

        // Unauthorized users cannot assess either environment.

        assertPolicyAccessDenied(

                send(
                        clientB,
                        fixtureB,
                        "GET",
                        persistentPath + persistentQuery,
                        null,
                        null
                )
        );

        assertPolicyAccessDenied(

                send(
                        clientB,
                        fixtureB,
                        "GET",
                        sandboxPath + sandboxQuery,
                        null,
                        null
                )
        );

        // Verify complete operational record contents remain
        // unchanged, rather than checking only record counts.

        assertEquals(

                persistentBefore,

                equipmentAssessmentDatabaseState(
                        persistentAdmin,
                        organizationId
                )
        );

        assertEquals(

                sandboxBefore,

                equipmentAssessmentDatabaseState(
                        sandboxAdmin,
                        sandboxOrganizationId
                )
        );

        // Sandbox termination immediately revokes access.

        expectStatus(

                send(
                        clientA,
                        fixtureA,
                        "DELETE",
                        workspacePath(sessionId),
                        csrfA,
                        null
                ),
                204
        );

        assertSessionStatus(
                sessionId,
                "TERMINATED"
        );

        expectStatus(

                send(
                        clientA,
                        fixtureA,
                        "GET",
                        sandboxPath + sandboxQuery,
                        null,
                        null
                ),
                403
        );

        assertSessionStatus(
                sessionId,
                "TERMINATED"
        );

        assertWorkspaceRemoved(
                sessionId,
                sandboxOrganizationId
        );

        // All participating sandbox operational data is removed.

        for (String records : equipmentAssessmentDatabaseState(

                sandboxAdmin,

                sandboxOrganizationId

        ).values()) {

            assertEquals("[]", records);
        }

        // Persistent equipment, cargo and shipment data survive
        // sandbox termination without modification.

        assertEquals(

                persistentBefore,

                equipmentAssessmentDatabaseState(
                        persistentAdmin,
                        organizationId
                )
        );

        assertEquals(

                persistentResult,

                expectJson(
                        send(
                                clientA,
                                fixtureA,
                                "GET",
                                persistentPath + persistentQuery,
                                null,
                                null
                        ),
                        200
                )
        );
    }

    // ========================================================
    // Road routing runtime integration
    // ========================================================

    @Test
    void roadRoutingRespectsAuthorizationIsolationAndTransactionBoundaries()
            throws Exception {

        String persistentBase =
                "/api/organizations/" + organizationId;

        var persistent = seedEquipmentAssessmentFixture(

                persistentAdmin,

                organizationId,

                persistentBase,

                12_000_000L
        );

        UUID sessionId = createWorkspace();

        UUID sandboxOrganizationId =
                findSyntheticOrganization(sessionId);

        String sandboxBase =
                workspacePath(sessionId) + "/operations";

        var sandbox = seedEquipmentAssessmentFixture(

                sandboxAdmin,

                sandboxOrganizationId,

                sandboxBase,

                8_000_000L
        );

        String persistentPath =

                equipmentAssessmentPath(
                        persistentBase,
                        persistent
                ) + "/road-routing";

        String sandboxPath =

                equipmentAssessmentPath(
                        sandboxBase,
                        sandbox
                ) + "/road-routing";

        String persistentRequest = roadRoutingRequest(

                persistent,

                persistent.equipmentId(),

                persistent.cargoSpaceId(),

                persistent.referenceRevision()
        );

        String sandboxRequest = roadRoutingRequest(

                sandbox,

                sandbox.equipmentId(),

                sandbox.cargoSpaceId(),

                sandbox.referenceRevision()
        );

        var persistentBefore = equipmentAssessmentDatabaseState(

                persistentAdmin,

                organizationId
        );

        var sandboxBefore = equipmentAssessmentDatabaseState(

                sandboxAdmin,

                sandboxOrganizationId
        );

        assertTrue(routingProvider.calls.isEmpty());

        // ====================================================
        // Authorized persistent organization routing
        // ====================================================

        JsonNode persistentResult = expectJson(

                send(
                        clientA,
                        fixtureA,
                        "POST",
                        persistentPath,
                        csrfA,
                        persistentRequest
                ),
                200
        );

        assertEquals(

                "SATISFIES_MODELED_CONSTRAINTS",

                persistentResult.path("equipmentAssessment")

                        .path("modeledCapacityStatus")

                        .asText()
        );

        var persistentTransfers = persistentResult

                .path("roadRoutingAssessment")

                .path("transfers");

        assertEquals(3, persistentTransfers.size());

        for (var transfer : persistentTransfers) {

            assertEquals(

                    "SUCCESS",

                    transfer.path("status").asText()
            );

            assertEquals(

                    "Feature",

                    transfer.path("feature")
                            .path("type").asText()
            );

            assertEquals(

                    "LineString",

                    transfer.path("feature")
                            .path("geometry")
                            .path("type")
                            .asText()
            );

            assertEquals(

                    "runtime-test-routing",

                    transfer.path("provenance")
                            .path("provider")
                            .asText()
            );

            assertEquals(

                    5000L,

                    transfer.path("distanceMeters").asLong()
            );
        }

        assertEquals(

                -105.0,

                persistentTransfers.get(0)

                        .path("feature")

                        .path("geometry")

                        .path("coordinates")

                        .get(0)

                        .get(0)

                        .asDouble(),

                0.000001
        );

        assertEquals(

                3,

                routingProvider.calls.size()
        );

        assertEquals(

                List.of(

                        14_000_000L,

                        19_000_000L,

                        13_000_000L
                ),

                routingProvider.calls.stream()

                        .map(call -> call.request()
                                .vehicleProfile()
                                .grossOperatingWeight()
                                .grams()
                        )

                        .toList()
        );

        for (var call : routingProvider.calls) {

            assertEquals(

                    organizationId,

                    call.organizationId()
            );
        }

        var roadTemporal = persistentResult

                .path("roadTemporalAssessment")

                .path("transfers");

        assertEquals(3, roadTemporal.size());

        for (var transfer : roadTemporal) {

            assertEquals(

                    "ROUTING_ESTIMATE",

                    transfer.path("estimate")
                            .path("source")
                            .asText()
            );
        }

        // ====================================================
        // Authorized sandbox routing with overloaded transfer
        // ====================================================

        JsonNode sandboxResult = expectJson(

                send(
                        clientA,
                        fixtureA,
                        "POST",
                        sandboxPath,
                        csrfA,
                        sandboxRequest
                ),
                200
        );

        assertEquals(

                "EXCEEDS_MODELED_CONSTRAINTS",

                sandboxResult.path("equipmentAssessment")

                        .path("modeledCapacityStatus")

                        .asText()
        );

        var sandboxTransfers = sandboxResult

                .path("roadRoutingAssessment")

                .path("transfers");

        assertEquals(3, sandboxTransfers.size());

        assertEquals(

                "SUCCESS",

                sandboxTransfers.get(0)
                        .path("status").asText()
        );

        assertEquals(

                "NOT_ROUTED",

                sandboxTransfers.get(1)
                        .path("status").asText()
        );

        assertEquals(

                "PAYLOAD_EXCEEDS_CAPACITY",

                sandboxTransfers.get(1)
                        .path("notRoutedReason").asText()
        );

        assertEquals(

                "SUCCESS",

                sandboxTransfers.get(2)
                        .path("status").asText()
        );

        assertEquals(

                "UNEVALUABLE",

                sandboxResult.path("roadTemporalAssessment")

                        .path("temporalStatus")

                        .asText()
        );

        assertEquals(

                5,

                routingProvider.calls.size()
        );

        assertEquals(

                List.of(14_000_000L, 13_000_000L),

                routingProvider.calls.subList(3, 5)

                        .stream()

                        .map(call -> call.request()
                                .vehicleProfile()
                                .grossOperatingWeight()
                                .grams()
                        )

                        .toList()
        );

        for (var call :
                routingProvider.calls.subList(3, 5)) {

            assertEquals(

                    sandboxOrganizationId,

                    call.organizationId()
            );
        }

        // ====================================================
        // Unauthorized requests must not reach the provider
        // ====================================================

        assertPolicyAccessDenied(

                send(
                        clientB,
                        fixtureB,
                        "POST",
                        persistentPath,
                        csrfB,
                        persistentRequest
                )
        );

        assertPolicyAccessDenied(

                send(
                        clientB,
                        fixtureB,
                        "POST",
                        sandboxPath,
                        csrfB,
                        sandboxRequest
                )
        );

        // Missing CSRF token.

        expectStatus(

                send(
                        clientA,
                        fixtureA,
                        "POST",
                        persistentPath,
                        null,
                        persistentRequest
                ),
                403
        );

        // No authenticated session or CSRF token.

        try (HttpClient unauthenticated = createHttpClient()) {

            var response = send(

                    unauthenticated,

                    fixtureA,

                    "POST",

                    persistentPath,

                    null,

                    persistentRequest
            );

            assertTrue(

                    response.statusCode() == 401

                            || response.statusCode() == 403,

                    response.body()
            );
        }

        // ====================================================
        // Cross-environment resource isolation
        // ====================================================

        expectStatus(

                send(
                        clientA,
                        fixtureA,
                        "POST",
                        sandboxPath,
                        csrfA,
                        roadRoutingRequest(

                                sandbox,

                                persistent.equipmentId(),

                                persistent.cargoSpaceId(),

                                sandbox.referenceRevision()
                        )
                ),
                404
        );

        expectStatus(

                send(
                        clientA,
                        fixtureA,
                        "POST",
                        persistentPath,
                        csrfA,
                        roadRoutingRequest(

                                persistent,

                                sandbox.equipmentId(),

                                sandbox.cargoSpaceId(),

                                persistent.referenceRevision()
                        )
                ),
                404
        );

        String foreignShipmentPath =

                equipmentAssessmentPath(

                        persistentBase,

                        sandbox

                ) + "/road-routing";

        expectStatus(

                send(
                        clientA,
                        fixtureA,
                        "POST",
                        foreignShipmentPath,
                        csrfA,
                        persistentRequest
                ),
                404
        );

        // ====================================================
        // Shipment demand revision protection
        // ====================================================

        var conflict = expectJson(

                send(
                        clientA,
                        fixtureA,
                        "POST",
                        persistentPath,
                        csrfA,
                        roadRoutingRequest(

                                persistent,

                                persistent.equipmentId(),

                                persistent.cargoSpaceId(),

                                persistent.referenceRevision() + 1L
                        )
                ),
                409
        );

        assertEquals(

                "TRANSPORTATION_SHIPMENT_DEMAND_REVISION_CHANGED",

                conflict.path("code").asText()
        );

        assertTrue(
                conflict.path("refreshRequired").asBoolean()
        );

        // No rejected request initiated routing.

        assertEquals(5, routingProvider.calls.size());

        // ====================================================
        // Verify assessments do not modify operational records
        // ====================================================

        assertEquals(

                persistentBefore,

                equipmentAssessmentDatabaseState(

                        persistentAdmin,

                        organizationId
                )
        );

        assertEquals(

                sandboxBefore,

                equipmentAssessmentDatabaseState(

                        sandboxAdmin,

                        sandboxOrganizationId
                )
        );

        // ====================================================
        // Sandbox lifecycle protection
        // ====================================================

        expectStatus(

                send(
                        clientA,
                        fixtureA,
                        "DELETE",
                        workspacePath(sessionId),
                        csrfA,
                        null
                ),
                204
        );

        expectStatus(

                send(
                        clientA,
                        fixtureA,
                        "POST",
                        sandboxPath,
                        csrfA,
                        sandboxRequest
                ),
                403
        );

        assertEquals(5, routingProvider.calls.size());

        assertSessionStatus(

                sessionId,

                "TERMINATED"
        );

        assertWorkspaceRemoved(

                sessionId,

                sandboxOrganizationId
        );

        for (String records : equipmentAssessmentDatabaseState(

                sandboxAdmin,

                sandboxOrganizationId

        ).values()) {

            assertEquals("[]", records);
        }

        assertEquals(

                persistentBefore,

                equipmentAssessmentDatabaseState(

                        persistentAdmin,

                        organizationId
                )
        );
    }

    // ========================================================
    // Road routing HTTP request fixture
    // ========================================================

    private String roadRoutingRequest(

            EquipmentAssessmentFixture fixture,

            UUID equipmentId,

            UUID cargoSpaceId,

            long referenceRevision

    ) {

        return """
                {
                    "expectedReferenceDemandRevision": %d,
                    "candidateShipmentId": "%s",
                    "expectedCandidateDemandRevision": %d,
                    "sequence": "FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY",
                    "initialArrivalAt": "2027-01-05T08:00:00Z",
                    "equipmentId": "%s",
                    "cargoSpaceId": "%s",
                    "baselineProfile": {
                        "grossOperatingWeightGrams": 8000000,
                        "overallLengthMillimeters": 8000,
                        "overallWidthMillimeters": 2500,
                        "overallHeightMillimeters": 3500,
                        "axleCount": 2
                    }
                }
                """.formatted(

                referenceRevision,

                fixture.candidateShipmentId(),

                fixture.candidateRevision(),

                equipmentId,

                cargoSpaceId
        );
    }

    // ========================================================
    // Test-only recording routing provider
    // ========================================================

    @TestConfiguration(proxyBeanMethods = false)
    static class RoutingTestConfiguration {

        @Bean
        RecordingRoutingProvider recordingRoutingProvider() {

            return new RecordingRoutingProvider();
        }
    }

    private record RoutingCall(

            UUID organizationId,

            RoadRoutingRequest request

    ) {
    }

    static final class RecordingRoutingProvider
            implements RoadRoutingProvider {

        private final List<RoutingCall> calls =
                new CopyOnWriteArrayList<>();

        @Override
        public RoadRoutingOutcome route(
                RoadRoutingRequest request
        ) {

            if (TransactionSynchronizationManager
                    .isActualTransactionActive()) {

                throw new IllegalStateException(
                        "Routing provider invoked inside "
                                + "an active database transaction"
                );
            }

            var organizationId = TenantContextHolder

                    .requireContext()

                    .organizationId();

            calls.add(

                    new RoutingCall(

                            organizationId,

                            request
                    )
            );

            var duration = Duration.ofMinutes(10);

            return new RoadRoutingOutcome.Success(

                    request,

                    new RoutingProvenance(

                            "runtime-test-routing",

                            java.util.Optional.of("1"),

                            java.util.Optional.of("test-dataset"),

                            Instant.parse(
                                    "2027-01-05T08:00:00Z"
                            )
                    ),

                    5000L,

                    duration,

                    List.of(

                            new RoadRouteLeg(

                                    0,

                                    5000L,

                                    duration,

                                    new RoadRouteGeometry(
                                            request.waypoints()
                                    )
                            )
                    ),

                    Set.of(
                            RoadRoutingOutcome.Limitation.NO_LIVE_TRAFFIC
                    )
            );
        }
    }

    // ========================================================
    // Equipment assessment fixture
    // ========================================================

    private record EquipmentAssessmentFixture(

            UUID referenceShipmentId,

            long referenceRevision,

            UUID candidateShipmentId,

            long candidateRevision,

            UUID equipmentId,

            UUID cargoSpaceId

    ) {
    }

    private EquipmentAssessmentFixture seedEquipmentAssessmentFixture(

            JdbcTemplate template,

            UUID ownerOrganizationId,

            String base,

            long availablePayloadGrams

    ) throws Exception {

        UUID referenceShipmentId =
                seedGeographicDiscoveryShipment(

                        template,
                        ownerOrganizationId,
                        -105.0,
                        -104.8
                );

        UUID candidateShipmentId =
                seedGeographicDiscoveryShipment(

                        template,
                        ownerOrganizationId,
                        -104.9,
                        -104.7
                );

        // Native cargo registration followed by deterministic
        // physical characteristics for the test fixture.

        UUID firstCargo = seedEquipmentAssessmentCargo(

                template,
                ownerOrganizationId,
                base,
                3_000_000L
        );

        UUID secondCargo = seedEquipmentAssessmentCargo(

                template,
                ownerOrganizationId,
                base,
                5_000_000L
        );

        insertEquipmentAssessmentCargoLine(

                template,
                ownerOrganizationId,
                referenceShipmentId,
                firstCargo,
                2
        );

        insertEquipmentAssessmentCargoLine(

                template,
                ownerOrganizationId,
                candidateShipmentId,
                secondCargo,
                1
        );

        // Register actual organization-owned equipment.

        JsonNode equipment = expectJson(

                send(
                        clientA,
                        fixtureA,
                        "POST",
                        base + "/equipment",
                        csrfA,
                        """
                        {
                            "name": "Assessment Test Truck",
                            "category": "STRAIGHT_TRUCK"
                        }
                        """
                ),
                201
        );

        UUID equipmentId =
                UUID.fromString(
                        equipment.path("id").asText()
                );

        String equipmentPath =
                base + "/equipment/" + equipmentId;

        long emptyWeightGrams = 8_000_000L;

        long grossWeightRatingGrams =
                Math.addExact(
                        emptyWeightGrams,
                        availablePayloadGrams
                );

        String specifications =
                objectMapper.createObjectNode()

                        .put("lengthMm", 8000L)
                        .put("widthMm", 2500L)
                        .put("heightMm", 3500L)

                        .put("weightSpecificationsPresent", true)

                        .put("emptyWeightGrams", emptyWeightGrams)

                        .put(
                                "grossWeightRatingGrams",
                                grossWeightRatingGrams
                        )

                        .put(
                                "ratedPayloadCapacityGrams",
                                availablePayloadGrams
                        )

                        .toString();

        expectJson(

                send(
                        clientA,
                        fixtureA,
                        "PUT",
                        equipmentPath + "/specifications",
                        csrfA,
                        specifications
                ),
                200
        );

        expectStatus(

                send(
                        clientA,
                        fixtureA,
                        "POST",
                        equipmentPath + "/capabilities",
                        csrfA,
                        """
                        {"capability":"CARGO_TRANSPORT"}
                        """
                ),
                201
        );

        JsonNode cargoSpace = expectJson(

                send(
                        clientA,
                        fixtureA,
                        "POST",
                        equipmentPath + "/cargo-spaces",
                        csrfA,
                        """
                        {
                            "name": "Assessment Cargo Space",
                            "type": "ENCLOSED",
                            "usableLengthMm": 3000,
                            "usableWidthMm": 1000,
                            "usableHeightMm": 1000
                        }
                        """
                ),
                201
        );

        UUID cargoSpaceId =
                UUID.fromString(
                        cargoSpace.path("id").asText()
                );

        long referenceRevision =
                equipmentAssessmentDemandRevision(

                        template,
                        ownerOrganizationId,
                        referenceShipmentId
                );

        long candidateRevision =
                equipmentAssessmentDemandRevision(

                        template,
                        ownerOrganizationId,
                        candidateShipmentId
                );

        return new EquipmentAssessmentFixture(

                referenceShipmentId,
                referenceRevision,
                candidateShipmentId,
                candidateRevision,
                equipmentId,
                cargoSpaceId
        );
    }

    private UUID seedEquipmentAssessmentCargo(

            JdbcTemplate template,

            UUID ownerOrganizationId,

            String base,

            long weightGrams

    ) throws Exception {

        UUID cargoId = registerCargo(

                clientA,
                fixtureA,
                csrfA,
                base + "/cargo",
                "Assessment Cargo " + UUID.randomUUID()
        );

        assertEquals(

                1,

                template.update("""
                        UPDATE public.cargo
                        SET weight_grams = ?,
                            length_mm = 1000,
                            width_mm = 1000,
                            height_mm = 1000,
                            stackable = FALSE,
                            max_supported_weight_grams = NULL,
                            floor_placement_required = TRUE,
                            orientation_policy = 'FIXED_UPRIGHT'
                        WHERE organization_id = ?
                          AND id = ?
                        """,

                        weightGrams,
                        ownerOrganizationId,
                        cargoId
                )
        );

        return cargoId;
    }

    private void insertEquipmentAssessmentCargoLine(

            JdbcTemplate template,

            UUID ownerOrganizationId,

            UUID shipmentId,

            UUID cargoId,

            int quantity

    ) {

        assertEquals(

                1,

                template.update("""
                        INSERT INTO public.shipment_cargo (
                            id,
                            organization_id,
                            shipment_id,
                            cargo_id,
                            quantity
                        )
                        VALUES (?, ?, ?, ?, ?)
                        """,

                        UUID.randomUUID(),
                        ownerOrganizationId,
                        shipmentId,
                        cargoId,
                        quantity
                )
        );
    }

    private long equipmentAssessmentDemandRevision(

            JdbcTemplate template,

            UUID ownerOrganizationId,

            UUID shipmentId

    ) {

        return template.queryForObject("""
                SELECT demand_revision
                FROM public.shipments
                WHERE organization_id = ?
                  AND id = ?
                """,

                Long.class,

                ownerOrganizationId,
                shipmentId
        );
    }

    // ========================================================
    // Assessment request construction
    // ========================================================

    private String equipmentAssessmentPath(

            String base,

            EquipmentAssessmentFixture fixture

    ) {

        return base
                + "/shipments/"
                + fixture.referenceShipmentId()
                + "/transportation-opportunities"
                + "/equipment-assessment";
    }

    private String equipmentAssessmentQuery(

            EquipmentAssessmentFixture fixture,

            UUID equipmentId,

            UUID cargoSpaceId,

            long referenceRevision

    ) {

        return "?expectedReferenceDemandRevision="
                + referenceRevision

                + "&candidateShipmentId="
                + fixture.candidateShipmentId()

                + "&expectedCandidateDemandRevision="
                + fixture.candidateRevision()

                + "&sequence="
                + "FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY"

                + "&initialArrivalAt=2027-01-05T08:00:00Z"

                + "&equipmentId="
                + equipmentId

                + "&cargoSpaceId="
                + cargoSpaceId;
    }

    // ========================================================
    // Read-only operational state evidence
    // ========================================================

    private java.util.Map<String, String>
    equipmentAssessmentDatabaseState(

            JdbcTemplate template,

            UUID ownerOrganizationId

    ) {

        java.util.Map<String, String> state =
                new java.util.LinkedHashMap<>();

        // Fixed test-owned table names, never request input.

        for (String table : java.util.List.of(

                "shipments",
                "shipment_cargo",
                "cargo",
                "equipment",
                "equipment_specifications",
                "equipment_cargo_spaces",
                "handling_duration_profiles",
                "travel_estimation_policies",
                "geographic_compatibility_policies"

        )) {

            String records = template.queryForObject(

                    """
                    SELECT COALESCE(
                        jsonb_agg(
                            to_jsonb(t)
                            ORDER BY to_jsonb(t)::text
                        ),
                        '[]'::jsonb
                    )::text
                    FROM public.%s t
                    WHERE t.organization_id = ?
                    """.formatted(table),

                    String.class,

                    ownerOrganizationId
            );

            state.put(table, records);
        }

        return java.util.Map.copyOf(state);
    }

    // ========================================================
    // Successful HTTP assessment response
    // ========================================================

    private void assertEquipmentAssessmentResponse(

            JsonNode response,

            EquipmentAssessmentFixture fixture,

            String availablePayloadGrams,

            String expectedPayloadStatus,

            String expectedCapacityStatus

    ) {

        assertEquals(

                fixture.referenceShipmentId().toString(),

                response.path("referenceShipment")
                        .path("shipmentId")
                        .asText()
        );

        assertEquals(

                fixture.candidateShipmentId().toString(),

                response.path("candidateShipment")
                        .path("shipmentId")
                        .asText()
        );

        assertEquals(

                fixture.referenceRevision(),

                response.path("referenceShipment")
                        .path("demandRevision")
                        .asLong()
        );

        assertEquals(

                fixture.candidateRevision(),

                response.path("candidateShipment")
                        .path("demandRevision")
                        .asLong()
        );

        assertEquals(

                "charron:equipment-specific-transportation-scenario:v1",

                response.path("scenarioBasisReference").asText()
        );

        JsonNode equipment =
                response.path("equipment");

        assertEquals(

                fixture.equipmentId().toString(),

                equipment.path("equipmentId").asText()
        );

        assertEquals(

                fixture.cargoSpaceId().toString(),

                equipment.path("cargoSpace")
                        .path("cargoSpaceId")
                        .asText()
        );

        assertTrue(

                equipment.path("availablePayloadGrams").isTextual()
        );

        assertEquals(

                availablePayloadGrams,

                equipment.path("availablePayloadGrams").asText()
        );

        assertEquals(

                expectedCapacityStatus,

                response.path("modeledCapacityStatus").asText()
        );

        JsonNode payload =
                response.path("payload");

        assertEquals(

                expectedPayloadStatus,

                payload.path("status").asText()
        );

        assertEquals(

                "11000000",

                payload.path("peakTotalWeightGrams").asText()
        );

        assertTrue(

                payload.path("peakTotalWeightGrams").isTextual()
        );

        assertEquals(

                "FITS",

                response.path("spatialStatus").asText()
        );

        assertEquals(

                "SYSTEM_DEFAULT",

                response.path("geographicPolicy")
                        .path("resolutionLevel")
                        .asText()
        );

        assertEquals(

                "charron:geographic-travel-defaults:v1",

                response.path("travelPolicy")
                        .path("basisReference")
                        .asText()
        );

        JsonNode stops = response.path("stops");

        assertEquals(4, stops.size());

        String[] expectedWeights = {

                "6000000",
                "11000000",
                "5000000",
                "0"
        };

        int[] expectedPlacements = {

                2,
                3,
                1,
                0
        };

        String[] expectedActions = {

                "FIRST_PICKUP",
                "SECOND_PICKUP",
                "FIRST_DELIVERY",
                "SECOND_DELIVERY"
        };

        for (int index = 0; index < 4; index++) {

            JsonNode stop = stops.get(index);

            JsonNode cargo = stop.path("cargoAfter");

            assertEquals(

                    expectedActions[index],

                    stop.path("stopReference").asText()
            );

            assertEquals(

                    expectedWeights[index],

                    cargo.path("payload")
                            .path("totalWeightGrams")
                            .asText()
            );

            assertEquals(

                    expectedPlacements[index],

                    cargo.path("spatial")
                            .path("placements")
                            .size()
            );

            assertEquals(

                    "FITS",

                    cargo.path("spatial")
                            .path("status")
                            .asText()
            );
        }

        JsonNode consolidatedCargo =
                stops.get(1).path("cargoAfter");

        assertEquals(

                "3000000000",

                consolidatedCargo.path("spatial")
                        .path("knownCargoVolumeCubicMm")
                        .asText()
        );

        assertEquals(

                "REQUIRED",

                stops.get(1)
                        .path("transition")
                        .path("reconfigurationAssumption")
                        .asText()
        );

        for (String assessmentName : java.util.List.of(

                "preliminaryAssessment",

                "equipmentAssessment"

        )) {

            JsonNode assessment =
                    response.path(assessmentName);

            assertTrue(
                    assessment.isObject()
            );

            assertTrue(
                    assessment.path("schedule").isObject()
            );

            assertEquals(
                    4,
                    assessment.path("stops").size()
            );

            assertEquals(
                    3,
                    assessment.path("transfers").size()
            );
        }
    }

    @Test
    void transportationAssessmentRespectsExecutionModeAndLifecycle()
            throws Exception {

        UUID persistentReference =
                seedGeographicDiscoveryShipment(
                        persistentAdmin,
                        organizationId,
                        -105.0,
                        -104.8
                );

        UUID persistentCandidate =
                seedGeographicDiscoveryShipment(
                        persistentAdmin,
                        organizationId,
                        -104.9,
                        -104.7
                );

        String persistentBase =
                "/api/organizations/" + organizationId;

        String persistentHandlingPath =
                persistentBase + "/handling-duration-profile";

        String persistentAssessmentPath =
                persistentBase
                        + "/shipments/"
                        + persistentReference
                        + "/transportation-opportunities";

        String query =
                "?windowStart=2027-01-05T08:00:00Z"
                        + "&windowEnd=2027-01-05T17:00:00Z"
                        + "&initialArrivalAt=2027-01-05T08:00:00Z"
                        + "&pattern=CONSOLIDATED"
                        + "&limit=25&offset=0";

        // Establish independent persistent handling assumptions.

        JsonNode persistentProfile = expectJson(
                send(
                        clientA,
                        fixtureA,
                        "PUT",
                        persistentHandlingPath,
                        csrfA,
                        handlingProfileRequest(0, 600, 900)
                ),
                200
        );

        assertHandlingProfile(
                persistentProfile,
                1,
                600,
                900
        );

        Integer persistentShipmentCount =
                persistentAdmin.queryForObject("""
                        SELECT COUNT(*)::INTEGER
                        FROM public.shipments
                        WHERE organization_id = ?
                        """,
                        Integer.class,
                        organizationId
                );

        JsonNode persistentResult = expectJson(
                send(
                        clientA,
                        fixtureA,
                        "GET",
                        persistentAssessmentPath + query,
                        null,
                        null
                ),
                200
        );

        assertTransportationAssessment(
                persistentResult,
                persistentReference,
                persistentCandidate,
                persistentProfile,
                600,
                900
        );

        // Repeated assessment must not modify operational records.

        assertEquals(
                persistentResult,
                expectJson(
                        send(
                                clientA,
                                fixtureA,
                                "GET",
                                persistentAssessmentPath + query,
                                null,
                                null
                        ),
                        200
                )
        );

        assertEquals(
                persistentProfile,
                expectJson(
                        send(
                                clientA,
                                fixtureA,
                                "GET",
                                persistentHandlingPath,
                                null,
                                null
                        ),
                        200
                )
        );

        assertEquals(
                persistentShipmentCount,
                persistentAdmin.queryForObject("""
                        SELECT COUNT(*)::INTEGER
                        FROM public.shipments
                        WHERE organization_id = ?
                        """,
                        Integer.class,
                        organizationId
                )
        );

        assertEquals(
                1,
                countHandlingProfiles(
                        persistentAdmin,
                        organizationId
                )
        );

        // Request validation and cross-user authorization.

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "GET",
                        persistentAssessmentPath
                                + query.replace("limit=25", "limit=101"),
                        null,
                        null
                ),
                400
        );

        assertPolicyAccessDenied(
                send(
                        clientB,
                        fixtureB,
                        "GET",
                        persistentAssessmentPath + query,
                        null,
                        null
                )
        );

        // Establish an independently owned sandbox population.

        UUID sessionId =
                createWorkspace();

        UUID sandboxOrganizationId =
                findSyntheticOrganization(sessionId);

        UUID sandboxReference =
                seedGeographicDiscoveryShipment(
                        sandboxAdmin,
                        sandboxOrganizationId,
                        -105.0,
                        -104.8
                );

        UUID sandboxCandidate =
                seedGeographicDiscoveryShipment(
                        sandboxAdmin,
                        sandboxOrganizationId,
                        -104.9,
                        -104.7
                );

        String sandboxBase =
                workspacePath(sessionId) + "/operations";

        String sandboxHandlingPath =
                sandboxBase + "/handling-duration-profile";

        String sandboxAssessmentPath =
                sandboxBase
                        + "/shipments/"
                        + sandboxReference
                        + "/transportation-opportunities";

        // Sandbox handling assumptions differ from the persistent
        // organization despite using identical geography.

        JsonNode sandboxProfile = expectJson(
                send(
                        clientA,
                        fixtureA,
                        "PUT",
                        sandboxHandlingPath,
                        csrfA,
                        handlingProfileRequest(0, 120, 240)
                ),
                200
        );

        assertHandlingProfile(
                sandboxProfile,
                1,
                120,
                240
        );

        JsonNode sandboxResult = expectJson(
                send(
                        clientA,
                        fixtureA,
                        "GET",
                        sandboxAssessmentPath + query,
                        null,
                        null
                ),
                200
        );

        assertTransportationAssessment(
                sandboxResult,
                sandboxReference,
                sandboxCandidate,
                sandboxProfile,
                120,
                240
        );

        assertEquals(
                1,
                countHandlingProfiles(
                        sandboxAdmin,
                        sandboxOrganizationId
                )
        );

        assertEquals(
                0,
                countHandlingProfiles(
                        sandboxAdmin,
                        organizationId
                )
        );

        assertEquals(
                0,
                countHandlingProfiles(
                        persistentAdmin,
                        sandboxOrganizationId
                )
        );

        // Configure independent travel estimation policies.

        String persistentTravelPath =
                persistentBase + "/travel-estimation-policy";

        String sandboxTravelPath =
                sandboxBase + "/travel-estimation-policy";

        String persistentTravelRequest = """
                {
                    "expectedPolicyRevision": 0,
                    "parameters": {
                        "minimumEffectiveSpeedMetersPerSecond": 10.0,
                        "maximumEffectiveSpeedMetersPerSecond": 20.0,
                        "minimumRoadDistanceMultiplier": 1.1,
                        "maximumRoadDistanceMultiplier": 1.4
                    }
                }
                """;

        String sandboxTravelRequest = """
                {
                    "expectedPolicyRevision": 0,
                    "parameters": {
                        "minimumEffectiveSpeedMetersPerSecond": 5.0,
                        "maximumEffectiveSpeedMetersPerSecond": 10.0,
                        "minimumRoadDistanceMultiplier": 1.5,
                        "maximumRoadDistanceMultiplier": 1.8
                    }
                }
                """;

        JsonNode persistentTravelPolicy = expectJson(
                send(
                        clientA,
                        fixtureA,
                        "PUT",
                        persistentTravelPath,
                        csrfA,
                        persistentTravelRequest
                ),
                200
        );

        JsonNode sandboxTravelPolicy = expectJson(
                send(
                        clientA,
                        fixtureA,
                        "PUT",
                        sandboxTravelPath,
                        csrfA,
                        sandboxTravelRequest
                ),
                200
        );

        assertEquals(
                1L,
                persistentTravelPolicy
                        .path("policyRevision")
                        .asLong()
        );

        assertEquals(
                1L,
                sandboxTravelPolicy
                        .path("policyRevision")
                        .asLong()
        );

        JsonNode persistentConfiguredResult = expectJson(
                send(
                        clientA,
                        fixtureA,
                        "GET",
                        persistentAssessmentPath + query,
                        null,
                        null
                ),
                200
        );

        JsonNode sandboxConfiguredResult = expectJson(
                send(
                        clientA,
                        fixtureA,
                        "GET",
                        sandboxAssessmentPath + query,
                        null,
                        null
                ),
                200
        );

        String persistentTravelBasis =
                "travel-estimation-policy:"
                        + organizationId
                        + ":revision:1";

        String sandboxTravelBasis =
                "travel-estimation-policy:"
                        + sandboxOrganizationId
                        + ":revision:1";

        assertEquals(
                persistentTravelBasis,
                persistentConfiguredResult
                        .path("travelPolicy")
                        .path("basisReference")
                        .asText()
        );

        assertEquals(
                sandboxTravelBasis,
                sandboxConfiguredResult
                        .path("travelPolicy")
                        .path("basisReference")
                        .asText()
        );

        assertTrue(
                persistentConfiguredResult
                        .path("travelPolicy")
                        .path("persisted")
                        .asBoolean()
        );

        assertTrue(
                sandboxConfiguredResult
                        .path("travelPolicy")
                        .path("persisted")
                        .asBoolean()
        );

        JsonNode persistentTransfer =
                firstConsolidatedTransportationTransfer(
                        persistentConfiguredResult
                );

        JsonNode sandboxTransfer =
                firstConsolidatedTransportationTransfer(
                        sandboxConfiguredResult
                );

        assertEquals(
                persistentTravelBasis,
                persistentTransfer.path("basisReference").asText()
        );

        assertEquals(
                sandboxTravelBasis,
                sandboxTransfer.path("basisReference").asText()
        );

        assertEquals(
                "GEOGRAPHIC_APPROXIMATION",
                persistentTransfer.path("source").asText()
        );

        assertEquals(
                "GEOGRAPHIC_APPROXIMATION",
                sandboxTransfer.path("source").asText()
        );

        // Identical geography with a slower travel policy must
        // produce greater travel duration estimates.

        assertTrue(
                sandboxTransfer.path("duration")
                        .path("minimumSeconds").asDouble()
                        >
                        persistentTransfer.path("duration")
                                .path("minimumSeconds").asDouble()
        );

        assertTrue(
                sandboxTransfer.path("duration")
                        .path("maximumSeconds").asDouble()
                        >
                        persistentTransfer.path("duration")
                                .path("maximumSeconds").asDouble()
        );

        assertEquals(
                1,
                countTravelPolicies(
                        persistentAdmin,
                        organizationId
                )
        );

        assertEquals(
                1,
                countTravelPolicies(
                        sandboxAdmin,
                        sandboxOrganizationId
                )
        );

        assertEquals(
                0,
                countTravelPolicies(
                        persistentAdmin,
                        sandboxOrganizationId
                )
        );

        assertEquals(
                0,
                countTravelPolicies(
                        sandboxAdmin,
                        organizationId
                )
        );

        // Cross-database shipment identifiers are inaccessible.

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "GET",
                        sandboxBase
                                + "/shipments/"
                                + persistentReference
                                + "/transportation-opportunities"
                                + query,
                        null,
                        null
                ),
                404
        );

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "GET",
                        persistentBase
                                + "/shipments/"
                                + sandboxReference
                                + "/transportation-opportunities"
                                + query,
                        null,
                        null
                ),
                404
        );

        assertPolicyAccessDenied(
                send(
                        clientB,
                        fixtureB,
                        "GET",
                        sandboxAssessmentPath + query,
                        null,
                        null
                )
        );

        // Termination immediately revokes transportation assessment.

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "DELETE",
                        workspacePath(sessionId),
                        csrfA,
                        null
                ),
                204
        );

        assertSessionStatus(
                sessionId,
                "TERMINATED"
        );

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "GET",
                        sandboxAssessmentPath + query,
                        null,
                        null
                ),
                403
        );

        assertSessionStatus(
                sessionId,
                "TERMINATED"
        );

        assertWorkspaceRemoved(
                sessionId,
                sandboxOrganizationId
        );

        // Sandbox termination removes its travel configuration.

        assertEquals(
                0,
                countTravelPolicies(
                        sandboxAdmin,
                        sandboxOrganizationId
                )
        );

        // Persistent travel configuration is unaffected.

        assertEquals(
                persistentTravelPolicy,
                expectJson(
                        send(
                                clientA,
                                fixtureA,
                                "GET",
                                persistentTravelPath,
                                null,
                                null
                        ),
                        200
                )
        );

        // Persistent transportation assessment is unchanged.

        assertEquals(
                persistentConfiguredResult,
                expectJson(
                        send(
                                clientA,
                                fixtureA,
                                "GET",
                                persistentAssessmentPath + query,
                                null,
                                null
                        ),
                        200
                )
        );
    }

    private JsonNode firstConsolidatedTransportationTransfer(
            JsonNode response
    ) {

        for (JsonNode sequence :
                response.path("candidates")
                        .get(0)
                        .path("sequences")) {

            if ("FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY"
                    .equals(sequence.path("sequence").asText())) {

                JsonNode estimate =
                        sequence.path("transfers")
                                .get(0)
                                .path("estimate");

                assertTrue(estimate.isObject());

                return estimate;
            }
        }

        throw new AssertionError(
                "Consolidated transportation sequence was not returned"
        );
    }

    private void assertTransportationAssessment(

            JsonNode response,

            UUID referenceId,

            UUID candidateId,

            JsonNode handlingProfile,

            long minimumLoadingSeconds,

            long maximumLoadingSeconds

    ) {

        assertEquals(
                referenceId.toString(),
                response.path("referenceShipment")
                        .path("shipmentId")
                        .asText()
        );

        assertEquals(
                1,
                response.path("totalCandidates").asInt()
        );

        assertEquals(
                1,
                response.path("candidates").size()
        );

        assertEquals(
                "charron:preliminary-transportation-scenario:v1",
                response.path("scenarioBasisReference").asText()
        );

        assertEquals(
                1L,
                response.path("organizationHandlingProfileRevision")
                        .asLong()
        );

        assertFalse(
                response.path("travelPolicy")
                        .path("persisted")
                        .asBoolean(true)
        );

        assertEquals(
                "charron:geographic-travel-defaults:v1",
                response.path("travelPolicy")
                        .path("basisReference")
                        .asText()
        );

        JsonNode candidate =
                response.path("candidates").get(0);

        assertEquals(
                candidateId.toString(),
                candidate.path("shipment")
                        .path("shipmentId")
                        .asText()
        );

        assertEquals(
                6,
                candidate.path("sequences").size()
        );

        JsonNode consolidated = null;

        for (JsonNode sequence : candidate.path("sequences")) {

            if ("FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY"
                    .equals(sequence.path("sequence").asText())) {

                consolidated = sequence;

                break;
            }
        }

        assertNotNull(consolidated);

        assertEquals(
                "SATISFIES_POLICY",
                consolidated.path("geographicAssessment")
                        .path("status")
                        .asText()
        );

        // System geographic defaults are effective without
        // creating an organizational configuration record.

        JsonNode geographicPolicy =
                response.path("geographicPolicy");

        assertFalse(
                geographicPolicy.path("configured")
                        .asBoolean(true)
        );

        assertFalse(
                geographicPolicy.path("persisted")
                        .asBoolean(true)
        );

        assertEquals(
                0L,
                geographicPolicy.path("policyRevision")
                        .asLong(-1L)
        );

        assertEquals(
                "SYSTEM_DEFAULT",
                geographicPolicy.path("resolutionLevel")
                        .asText()
        );

        assertEquals(
                "charron:geographic-compatibility-defaults:v1",
                geographicPolicy.path("basisReference")
                        .asText()
        );

        JsonNode effectiveCriteria =
                geographicPolicy.path("effectiveCriteria");

        assertTrue(effectiveCriteria.isObject());

        assertEquals(
                40_233.6,
                effectiveCriteria.path("maximumAdditionalDistanceMeters")
                        .asDouble(Double.NaN),
                0.000001
        );

        assertEquals(
                0.15,
                effectiveCriteria.path("maximumRelativeDistanceIncreaseFraction")
                        .asDouble(Double.NaN),
                0.000001
        );

        assertEquals(
                0.0,
                effectiveCriteria.path("minimumConsolidationDistanceReductionMeters")
                        .asDouble(Double.NaN),
                0.000001
        );

        assertEquals(
                80_467.2,
                effectiveCriteria.path("maximumEmptyTransferDistanceMeters")
                        .asDouble(Double.NaN),
                0.000001
        );

        assertEquals(
                "ROBUSTLY_FEASIBLE",
                consolidated.path("temporalStatus").asText()
        );

        assertEquals(
                4,
                consolidated.path("stops").size()
        );

        assertEquals(
                3,
                consolidated.path("transfers").size()
        );

        JsonNode schedule =
                consolidated.path("schedule");

        assertTrue(schedule.isObject());

        assertEquals(
                4,
                schedule.path("minimumDurationScenario")
                        .path("stops")
                        .size()
        );

        assertEquals(
                4,
                schedule.path("maximumDurationScenario")
                        .path("stops")
                        .size()
        );

        assertTrue(
                schedule.path("elapsedDuration")
                        .path("minimumSeconds")
                        .isNumber()
        );

        JsonNode firstStop =
                consolidated.path("stops").get(0);

        assertEquals(
                "FIRST_PICKUP",
                firstStop.path("stopReference").asText()
        );

        JsonNode loading = null;

        for (JsonNode activity : firstStop.path("handlingActivities")) {

            if ("LOADING".equals(
                    activity.path("activity").asText()
            )) {

                loading = activity;

                break;
            }
        }

        assertNotNull(loading);

        assertEquals(
                minimumLoadingSeconds,
                loading.path("duration")
                        .path("minimumSeconds")
                        .asLong()
        );

        assertEquals(
                maximumLoadingSeconds,
                loading.path("duration")
                        .path("maximumSeconds")
                        .asLong()
        );

        assertEquals(
                "ORGANIZATION_DEFAULT",
                loading.path("resolutionLevel").asText()
        );

        assertEquals(
                "ORGANIZATION_PROVIDED",
                loading.path("source").asText()
        );

        assertEquals(
                "handling-profile:"
                        + handlingProfile.path("profileId").asText()
                        + ":revision:1",
                loading.path("basisReference").asText()
        );

        assertEquals(
                "charron:geographic-travel-defaults:v1",
                consolidated.path("transfers")
                        .get(0)
                        .path("estimate")
                        .path("basisReference")
                        .asText()
        );

        assertEquals(
                0,
                consolidated.path("missingTransferEstimates").size()
        );

        assertEquals(
                0,
                consolidated.path("missingHandlingEstimates").size()
        );

        assertEquals(
                0,
                consolidated.path("undeterminedHandlingActivities").size()
        );
    }


    @Test
    void geographicDiscoveryRespectsExecutionModeAndPagination()
            throws Exception {

        UUID persistentReference =
                seedGeographicDiscoveryShipment(
                        persistentAdmin,
                        organizationId,
                        -105.0,
                        -103.0
                );

        UUID consolidatedCandidate =
                seedGeographicDiscoveryShipment(
                        persistentAdmin,
                        organizationId,
                        -105.0,
                        -103.0
                );

        UUID sequentialCandidate =
                seedGeographicDiscoveryShipment(
                        persistentAdmin,
                        organizationId,
                        -103.0,
                        -101.0
                );

        seedGeographicDiscoveryShipment(
                persistentAdmin,
                organizationId,
                -99.0,
                -97.0
        );

        String policyRequest = """
                {
                    "expectedPolicyRevision": 0,
                    "maximumAdditionalDistanceMeters": 0,
                    "minimumConsolidationDistanceReductionMeters": 1,
                    "maximumEmptyTransferDistanceMeters": 0
                }
                """;

        String persistentBase =
                "/api/organizations/" + organizationId;

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "PUT",
                        persistentBase
                                + "/geographic-compatibility-policy",
                        csrfA,
                        policyRequest
                ),
                200
        );

        String persistentDiscoveryPath =
                persistentBase
                        + "/shipments/"
                        + persistentReference
                        + "/geographic-discovery";

        String window =
                "?windowStart=2027-01-05T08:00:00Z"
                        + "&windowEnd=2027-01-05T17:00:00Z";

        // Consolidation opportunities, first response page.

        JsonNode consolidated = expectJson(
                send(
                        clientA,
                        fixtureA,
                        "GET",
                        persistentDiscoveryPath
                                + window
                                + "&pattern=CONSOLIDATED"
                                + "&limit=1&offset=0",
                        null,
                        null
                ),
                200
        );

        assertEquals(
                persistentReference.toString(),
                consolidated.path("referenceShipment")
                        .path("shipmentId")
                        .asText()
        );

        assertEquals(
                1L,
                consolidated.path("policy")
                        .path("policyRevision")
                        .asLong()
        );

        assertEquals(
                3,
                consolidated.path("totalCandidates")
                        .asInt()
        );

        assertEquals(
                1L,
                consolidated.path("statusCounts")
                        .path("satisfiesPolicy")
                        .asLong()
        );

        assertEquals(
                2L,
                consolidated.path("statusCounts")
                        .path("violatesPolicy")
                        .asLong()
        );

        assertEquals(
                1,
                consolidated.path("candidates").size()
        );

        JsonNode first =
                consolidated.path("candidates").get(0);

        assertEquals(
                consolidatedCandidate.toString(),
                first.path("shipment")
                        .path("shipmentId")
                        .asText()
        );

        assertEquals(
                "SATISFIES_POLICY",
                first.path("status").asText()
        );

        assertEquals(
                6,
                first.path("sequences").size()
        );

        // Policy violations are retained on later pages.

        JsonNode violatingPage = expectJson(
                send(
                        clientA,
                        fixtureA,
                        "GET",
                        persistentDiscoveryPath
                                + window
                                + "&pattern=CONSOLIDATED"
                                + "&limit=2&offset=1",
                        null,
                        null
                ),
                200
        );

        assertEquals(
                3,
                violatingPage.path("totalCandidates")
                        .asInt()
        );

        assertEquals(
                2,
                violatingPage.path("candidates").size()
        );

        for (JsonNode candidate :
                violatingPage.path("candidates")) {

            assertEquals(
                    "VIOLATES_POLICY",
                    candidate.path("status").asText()
            );
        }

        // Sequential opportunity ordering is independent.

        JsonNode sequential = expectJson(
                send(
                        clientA,
                        fixtureA,
                        "GET",
                        persistentDiscoveryPath
                                + window
                                + "&pattern=SEQUENTIAL"
                                + "&limit=1&offset=0",
                        null,
                        null
                ),
                200
        );

        assertEquals(
                sequentialCandidate.toString(),
                sequential.path("candidates")
                        .get(0)
                        .path("shipment")
                        .path("shipmentId")
                        .asText()
        );

        assertEquals(
                "SATISFIES_POLICY",
                sequential.path("candidates")
                        .get(0)
                        .path("status")
                        .asText()
        );

        // Pagination validation and unauthorized access.

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "GET",
                        persistentDiscoveryPath
                                + window
                                + "&limit=101",
                        null,
                        null
                ),
                400
        );

        assertPolicyAccessDenied(
                send(
                        clientB,
                        fixtureB,
                        "GET",
                        persistentDiscoveryPath + window,
                        null,
                        null
                )
        );

        // Create an independently owned sandbox population.

        UUID sessionId = createWorkspace();

        UUID sandboxOrganizationId =
                findSyntheticOrganization(sessionId);

        UUID sandboxReference =
                seedGeographicDiscoveryShipment(
                        sandboxAdmin,
                        sandboxOrganizationId,
                        -105.0,
                        -103.0
                );

        UUID sandboxCandidate =
                seedGeographicDiscoveryShipment(
                        sandboxAdmin,
                        sandboxOrganizationId,
                        -105.0,
                        -103.0
                );

        String sandboxBase =
                workspacePath(sessionId) + "/operations";

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "PUT",
                        sandboxBase
                                + "/geographic-compatibility-policy",
                        csrfA,
                        policyRequest
                ),
                200
        );

        String sandboxDiscoveryPath =
                sandboxBase
                        + "/shipments/"
                        + sandboxReference
                        + "/geographic-discovery";

        JsonNode sandboxResult = expectJson(
                send(
                        clientA,
                        fixtureA,
                        "GET",
                        sandboxDiscoveryPath + window,
                        null,
                        null
                ),
                200
        );

        assertEquals(
                1,
                sandboxResult.path("totalCandidates").asInt()
        );

        assertEquals(
                1L,
                sandboxResult.path("policy")
                        .path("policyRevision")
                        .asLong()
        );

        assertEquals(
                sandboxCandidate.toString(),
                sandboxResult.path("candidates")
                        .get(0)
                        .path("shipment")
                        .path("shipmentId")
                        .asText()
        );

        // A persistent shipment cannot serve as a sandbox reference.

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "GET",
                        sandboxBase
                                + "/shipments/"
                                + persistentReference
                                + "/geographic-discovery"
                                + window,
                        null,
                        null
                ),
                404
        );

        // A sandbox shipment cannot serve as a persistent reference.

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "GET",
                        persistentBase
                                + "/shipments/"
                                + sandboxReference
                                + "/geographic-discovery"
                                + window,
                        null,
                        null
                ),
                404
        );

        assertPolicyAccessDenied(
                send(
                        clientB,
                        fixtureB,
                        "GET",
                        sandboxDiscoveryPath + window,
                        null,
                        null
                )
        );

        // Termination must immediately revoke discovery access.

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "DELETE",
                        workspacePath(sessionId),
                        csrfA,
                        null
                ),
                204
        );

        assertSessionStatus(
                sessionId,
                "TERMINATED"
        );

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "GET",
                        sandboxDiscoveryPath + window,
                        null,
                        null
                ),
                403
        );

        assertSessionStatus(
                sessionId,
                "TERMINATED"
        );

        assertWorkspaceRemoved(
                sessionId,
                sandboxOrganizationId
        );

        // Sandbox termination does not affect the persistent population.

        JsonNode persistentAfterCleanup = expectJson(
                send(
                        clientA,
                        fixtureA,
                        "GET",
                        persistentDiscoveryPath + window,
                        null,
                        null
                ),
                200
        );

        assertEquals(
                3,
                persistentAfterCleanup.path("totalCandidates")
                        .asInt()
        );
    }

    private UUID seedGeographicDiscoveryShipment(

            JdbcTemplate template,

            UUID ownerOrganizationId,

            double originLongitude,

            double destinationLongitude

    ) {

        UUID originId =
                seedGeographicDiscoveryLocation(
                        template,
                        ownerOrganizationId,
                        originLongitude
                );

        UUID destinationId =
                seedGeographicDiscoveryLocation(
                        template,
                        ownerOrganizationId,
                        destinationLongitude
                );

        UUID shipmentId = UUID.randomUUID();

        assertEquals(
                1,
                template.update("""
                        INSERT INTO public.shipments (
                            id,
                            organization_id,
                            reference,
                            origin_location_id,
                            destination_location_id,
                            available_for_pickup_at,
                            delivery_window_start,
                            delivery_window_end
                        )
                        VALUES (
                            ?, ?, ?, ?, ?,
                            TIMESTAMPTZ '2027-01-05 08:00:00+00',
                            TIMESTAMPTZ '2027-01-05 09:00:00+00',
                            TIMESTAMPTZ '2027-01-05 17:00:00+00'
                        )
                        """,
                        shipmentId,
                        ownerOrganizationId,
                        "GEOGRAPHIC-DISCOVERY-" + shipmentId,
                        originId,
                        destinationId
                )
        );

        return shipmentId;
    }

    private UUID seedGeographicDiscoveryLocation(

            JdbcTemplate template,

            UUID ownerOrganizationId,

            double longitude

    ) {

        UUID locationId = UUID.randomUUID();

        assertEquals(
                1,
                template.update("""
                        INSERT INTO public.operational_locations (
                            id,
                            organization_id,
                            name,
                            location_type,
                            country_code,
                            latitude,
                            longitude,
                            coordinate_source
                        )
                        VALUES (
                            ?, ?, ?,
                            'WAREHOUSE',
                            'US',
                            39.75,
                            ?,
                            'SYNTHETIC'
                        )
                        """,
                        locationId,
                        ownerOrganizationId,
                        "Geographic Discovery " + locationId,
                        longitude
                )
        );

        return locationId;
    }

    @Test
    void geographicPolicyRespectsSecurityAndSandboxLifecycle()
            throws Exception {

        String persistentPath =
                "/api/organizations/"
                        + organizationId
                        + "/geographic-compatibility-policy";

        HttpResponse<String> initial = send(
                clientA,
                fixtureA,
                "GET",
                persistentPath,
                null,
                null
        );

        expectStatus(initial, 200);

        JsonNode initialPolicy =
                objectMapper.readTree(initial.body());

        assertEquals(
                0L,
                initialPolicy.path("policyRevision").asLong()
        );

        assertFalse(
                initialPolicy.path("persisted").asBoolean()
        );

        assertFalse(
                initialPolicy.path("configured").asBoolean()
        );

        assertGeographicSystemDefaults(initialPolicy);

        String persistentRequest = """
                {
                    "expectedPolicyRevision": 0,
                    "maximumAdditionalDistanceMeters": 5000,
                    "maximumRelativeDistanceIncreaseFraction": 0.15
                }
                """;

        // Policy modifications require CSRF protection.

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "PUT",
                        persistentPath,
                        null,
                        persistentRequest
                ),
                403
        );

        assertEquals(
                0,
                countGeographicPolicies(
                        persistentAdmin,
                        organizationId
                )
        );

        // Persist an organization-owned policy.

        HttpResponse<String> persistentSaved = send(
                clientA,
                fixtureA,
                "PUT",
                persistentPath,
                csrfA,
                persistentRequest
        );

        expectStatus(persistentSaved, 200);

        JsonNode savedPolicy =
                objectMapper.readTree(
                        persistentSaved.body()
                );

        assertEquals(
                1L,
                savedPolicy.path("policyRevision").asLong()
        );

        assertTrue(
                savedPolicy.path("persisted").asBoolean()
        );

        assertTrue(
                savedPolicy.path("configured").asBoolean()
        );

        assertEquals(
                5000.0,
                savedPolicy.path(
                        "maximumAdditionalDistanceMeters"
                ).asDouble()
        );

        assertEquals(
                "ORGANIZATION_DEFAULT",
                savedPolicy.path("resolutionLevel").asText()
        );

        assertEquals(
                "geographic-compatibility-policy:"
                        + organizationId
                        + ":revision:1",
                savedPolicy.path("basisReference").asText()
        );

        JsonNode persistentEffective =
                savedPolicy.path("effectiveCriteria");

        assertEquals(
                5000.0,
                persistentEffective.path(
                        "maximumAdditionalDistanceMeters"
                ).asDouble()
        );

        assertEquals(
                0.15,
                persistentEffective.path(
                        "maximumRelativeDistanceIncreaseFraction"
                ).asDouble()
        );

        assertFalse(
                persistentEffective.hasNonNull(
                        "minimumConsolidationDistanceReductionMeters"
                )
        );

        assertFalse(
                persistentEffective.hasNonNull(
                        "maximumEmptyTransferDistanceMeters"
                )
        );

        // Verify stale revisions produce an HTTP conflict.

        HttpResponse<String> stale = send(
                clientA,
                fixtureA,
                "PUT",
                persistentPath,
                csrfA,
                persistentRequest
        );

        expectStatus(stale, 409);

        JsonNode conflict =
                objectMapper.readTree(stale.body());

        assertEquals(
                "GEOGRAPHIC_COMPATIBILITY_POLICY_REVISION_CHANGED",
                conflict.path("code").asText()
        );

        assertTrue(
                conflict.path("refreshRequired").asBoolean()
        );

        // Another authenticated user has no membership
        // in this persistent organization.

        assertPolicyAccessDenied(
                send(
                        clientB,
                        fixtureB,
                        "GET",
                        persistentPath,
                        null,
                        null
                )
        );

        assertPolicyAccessDenied(
                send(
                        clientB,
                        fixtureB,
                        "PUT",
                        persistentPath,
                        csrfB,
                        persistentRequest
                )
        );

        // Create a sandbox workspace using the real lifecycle API.

        UUID sessionId = createWorkspace();

        UUID sandboxOrganizationId =
                findSyntheticOrganization(sessionId);

        String sandboxPath =
                workspacePath(sessionId)
                        + "/operations/geographic-compatibility-policy";

        HttpResponse<String> sandboxInitial = send(
                clientA,
                fixtureA,
                "GET",
                sandboxPath,
                null,
                null
        );

        expectStatus(sandboxInitial, 200);

        JsonNode sandboxInitialPolicy =
                objectMapper.readTree(
                        sandboxInitial.body()
                );

        assertEquals(
                0L,
                sandboxInitialPolicy.path(
                        "policyRevision"
                ).asLong()
        );

        assertFalse(
                sandboxInitialPolicy.path(
                        "persisted"
                ).asBoolean()
        );

        assertGeographicSystemDefaults(sandboxInitialPolicy);

        assertEquals(
                0,
                countGeographicPolicies(
                        sandboxAdmin,
                        sandboxOrganizationId
                )
        );

        String sandboxRequest = """
                {
                    "expectedPolicyRevision": 0,
                    "maximumAdditionalDistanceMeters": 10000,
                    "maximumEmptyTransferDistanceMeters": 0
                }
                """;

        HttpResponse<String> sandboxSaved = send(
                clientA,
                fixtureA,
                "PUT",
                sandboxPath,
                csrfA,
                sandboxRequest
        );

        expectStatus(sandboxSaved, 200);

        JsonNode sandboxPolicy =
                objectMapper.readTree(
                        sandboxSaved.body()
                );

        assertEquals(
                1L,
                sandboxPolicy.path("policyRevision").asLong()
        );

        assertEquals(
                10000.0,
                sandboxPolicy.path(
                        "maximumAdditionalDistanceMeters"
                ).asDouble()
        );

        assertEquals(
                0.0,
                sandboxPolicy.path(
                        "maximumEmptyTransferDistanceMeters"
                ).asDouble()
        );

        assertEquals(
                "ORGANIZATION_DEFAULT",
                sandboxPolicy.path("resolutionLevel").asText()
        );

        JsonNode sandboxEffective =
                sandboxPolicy.path("effectiveCriteria");

        assertEquals(
                10000.0,
                sandboxEffective.path(
                        "maximumAdditionalDistanceMeters"
                ).asDouble()
        );

        assertTrue(
                sandboxEffective.path(
                        "maximumEmptyTransferDistanceMeters"
                ).isNumber()
        );

        assertEquals(
                0.0,
                sandboxEffective.path(
                        "maximumEmptyTransferDistanceMeters"
                ).asDouble()
        );

        assertFalse(
                sandboxEffective.hasNonNull(
                        "maximumRelativeDistanceIncreaseFraction"
                )
        );

        assertFalse(
                sandboxEffective.hasNonNull(
                        "minimumConsolidationDistanceReductionMeters"
                )
        );

        // Verify independent physical database ownership.

        assertEquals(
                1,
                countGeographicPolicies(
                        persistentAdmin,
                        organizationId
                )
        );

        assertEquals(
                0,
                countGeographicPolicies(
                        sandboxAdmin,
                        organizationId
                )
        );

        assertEquals(
                1,
                countGeographicPolicies(
                        sandboxAdmin,
                        sandboxOrganizationId
                )
        );

        assertEquals(
                0,
                countGeographicPolicies(
                        persistentAdmin,
                        sandboxOrganizationId
                )
        );

        // Another authenticated user cannot access the workspace.

        assertPolicyAccessDenied(
                send(
                        clientB,
                        fixtureB,
                        "GET",
                        sandboxPath,
                        null,
                        null
                )
        );

        assertPolicyAccessDenied(
                send(
                        clientB,
                        fixtureB,
                        "PUT",
                        sandboxPath,
                        csrfB,
                        sandboxRequest
                )
        );

        // Clearing the policy restores system defaults
        // without removing its persisted revision history.

        String clearRequest = """
                {
                    "expectedPolicyRevision": 1,
                    "maximumAdditionalDistanceMeters": null,
                    "maximumRelativeDistanceIncreaseFraction": null,
                    "minimumConsolidationDistanceReductionMeters": null,
                    "maximumEmptyTransferDistanceMeters": null
                }
                """;

        JsonNode clearedPolicy = expectJson(
                send(
                        clientA,
                        fixtureA,
                        "PUT",
                        sandboxPath,
                        csrfA,
                        clearRequest
                ),
                200
        );

        assertEquals(
                2L,
                clearedPolicy.path("policyRevision").asLong()
        );

        assertTrue(
                clearedPolicy.path("persisted").asBoolean()
        );

        assertGeographicSystemDefaults(clearedPolicy);

        assertEquals(
                1,
                countGeographicPolicies(
                        sandboxAdmin,
                        sandboxOrganizationId
                )
        );

        assertEquals(
                clearedPolicy,
                expectJson(
                        send(
                                clientA,
                                fixtureA,
                                "GET",
                                sandboxPath,
                                null,
                                null
                        ),
                        200
                )
        );

        // Termination immediately revokes operational access.

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "DELETE",
                        workspacePath(sessionId),
                        csrfA,
                        null
                ),
                204
        );

        assertSessionStatus(
                sessionId,
                "TERMINATED"
        );

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "GET",
                        sandboxPath,
                        null,
                        null
                ),
                403
        );

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "PUT",
                        sandboxPath,
                        csrfA,
                        sandboxRequest
                ),
                403
        );


        assertSessionStatus(
                sessionId,
                "TERMINATED"
        );

        assertWorkspaceRemoved(
                sessionId,
                sandboxOrganizationId
        );

        assertEquals(
                0,
                countGeographicPolicies(
                        sandboxAdmin,
                        sandboxOrganizationId
                )
        );

        // Persistent policy remains intact after sandbox cleanup.

        HttpResponse<String> persistentAfterCleanup = send(
                clientA,
                fixtureA,
                "GET",
                persistentPath,
                null,
                null
        );

        expectStatus(
                persistentAfterCleanup,
                200
        );

        JsonNode retainedPolicy =
                objectMapper.readTree(
                        persistentAfterCleanup.body()
                );

        assertEquals(savedPolicy, retainedPolicy);

        assertEquals(
                1L,
                retainedPolicy.path("policyRevision").asLong()
        );

        assertEquals(
                5000.0,
                retainedPolicy.path(
                        "maximumAdditionalDistanceMeters"
                ).asDouble()
        );
    }



    private void assertGeographicSystemDefaults(
            JsonNode policy
    ) {

        assertFalse(policy.path("configured").asBoolean());

        assertEquals(
                "SYSTEM_DEFAULT",
                policy.path("resolutionLevel").asText()
        );

        assertEquals(
                "charron:geographic-compatibility-defaults:v1",
                policy.path("basisReference").asText()
        );

        JsonNode effective = policy.path("effectiveCriteria");

        assertTrue(effective.isObject());

        java.util.Map<String, Double> defaults =
                java.util.Map.of(
                        "maximumAdditionalDistanceMeters",
                        40233.6,
                        "maximumRelativeDistanceIncreaseFraction",
                        0.15,
                        "minimumConsolidationDistanceReductionMeters",
                        0.0,
                        "maximumEmptyTransferDistanceMeters",
                        80467.2
                );

        defaults.forEach((criterion, expected) -> {

            assertFalse(
                    policy.hasNonNull(criterion),
                    criterion
            );

            assertTrue(
                    effective.path(criterion).isNumber(),
                    criterion
            );

            assertEquals(
                    expected.doubleValue(),
                    effective.path(criterion).asDouble(),
                    0.000001,
                    criterion
            );
        });
    }

    // ========================================================
    // Handling duration profile HTTP integration
    // ========================================================

    @Test
    void handlingProfilesRespectSecurityAndSandboxLifecycle()
            throws Exception {

        String persistentPath =
                "/api/organizations/"
                        + organizationId
                        + "/handling-duration-profile";

        UUID persistentLocation = createShipmentLocation(
                persistentAdmin,
                organizationId
        );

        String persistentLocationPath =
                "/api/organizations/"
                        + organizationId
                        + "/locations/"
                        + persistentLocation
                        + "/handling-duration-profile";

        // Missing profiles must not contain invented estimates.

        JsonNode initial = expectJson(
                send(clientA, fixtureA, "GET",
                        persistentPath, null, null),
                200
        );

        assertEquals(0L, initial.path("profileRevision").asLong());

        assertFalse(initial.path("persisted").asBoolean());

        assertFalse(initial.path("configured").asBoolean());

        assertFalse(initial.hasNonNull("loading"));

        JsonNode initialLocation = expectJson(
                send(clientA, fixtureA, "GET",
                        persistentLocationPath, null, null),
                200
        );

        assertEquals(
                persistentLocation.toString(),
                initialLocation.path("locationId").asText()
        );

        assertEquals(
                0L,
                initialLocation.path("profileRevision").asLong()
        );

        assertFalse(
                initialLocation.path("persisted").asBoolean()
        );

        assertEffectiveLoading(

                expectJson(

                        send(clientA, fixtureA, "GET",

                                persistentPath + "?view=effective",

                                null, null),

                        200
                ),

                1800L,

                3600L,

                "FALLBACK"
        );

        assertEffectiveLoading(

                expectJson(

                        send(clientA, fixtureA, "GET",

                                persistentLocationPath + "?view=effective",

                                null, null),

                        200
                ),

                1800L,

                3600L,

                "FALLBACK"
        );

        // Configuration changes require CSRF protection.

        String defaultRequest =
                handlingProfileRequest(0, 1800, 2700);

        expectStatus(
                send(clientA, fixtureA, "PUT",
                        persistentPath, null, defaultRequest),
                403
        );

        assertEquals(
                0,
                countHandlingProfiles(
                        persistentAdmin,
                        organizationId
                )
        );

        // Invalid and incomplete configurations must be rejected.

        expectStatus(
                send(clientA, fixtureA, "PUT",
                        persistentPath, csrfA,
                        handlingProfileRequest(0, 2700, 1800)),
                400
        );

        String fractionalRequest = """
                {
                    "expectedProfileRevision": 0,
                    "loading": {
                        "minimumSeconds": 30.5,
                        "maximumSeconds": 60
                    }
                }
                """;

        expectStatus(
                send(clientA, fixtureA, "PUT",
                        persistentPath, csrfA, fractionalRequest),
                400
        );

        expectStatus(
                send(clientA, fixtureA, "PUT",
                        persistentPath, csrfA, "{}"),
                400
        );

        assertEquals(
                0,
                countHandlingProfiles(
                        persistentAdmin,
                        organizationId
                )
        );

        // Save the organization default.

        JsonNode persistentDefault = expectJson(
                send(clientA, fixtureA, "PUT",
                        persistentPath, csrfA, defaultRequest),
                200
        );

        assertHandlingProfile(
                persistentDefault,
                1,
                1800,
                2700
        );

        assertEffectiveLoading(

                expectJson(

                        send(clientA, fixtureA, "GET",

                                persistentLocationPath + "?view=effective",

                                null, null),

                        200
                ),

                1800L,

                2700L,

                "ORGANIZATION_DEFAULT"
        );

        // Persist an independent location override.

        JsonNode persistentOverride = expectJson(
                send(clientA, fixtureA, "PUT",
                        persistentLocationPath, csrfA,
                        handlingProfileRequest(0, 600, 1200)),
                200
        );

        assertHandlingProfile(
                persistentOverride,
                1,
                600,
                1200
        );

        assertNotEquals(
                persistentDefault.path("profileId").asText(),
                persistentOverride.path("profileId").asText()
        );

        assertEquals(
                persistentLocation.toString(),
                persistentOverride.path("locationId").asText()
        );

        // Updating one scope must not change the other.

        JsonNode revisedOverride = expectJson(
                send(clientA, fixtureA, "PUT",
                        persistentLocationPath, csrfA,
                        handlingProfileRequest(1, 0, 900)),
                200
        );

        assertHandlingProfile(
                revisedOverride,
                2,
                0,
                900
        );

        assertEquals(
                persistentOverride.path("profileId").asText(),
                revisedOverride.path("profileId").asText()
        );

        assertEquals(
                persistentDefault,
                expectJson(
                        send(clientA, fixtureA, "GET",
                                persistentPath, null, null),
                        200
                )
        );

        assertEffectiveLoading(

                expectJson(

                        send(clientA, fixtureA, "GET",

                                persistentLocationPath + "?view=effective",

                                null, null),

                        200
                ),

                0L,

                900L,

                "LOCATION_SPECIFIC"
        );

        // Stale revisions must produce meaningful conflicts.

        JsonNode conflict = expectJson(
                send(clientA, fixtureA, "PUT",
                        persistentLocationPath, csrfA,
                        handlingProfileRequest(1, 1200, 1800)),
                409
        );

        assertEquals(
                "HANDLING_PROFILE_REVISION_CHANGED",
                conflict.path("code").asText()
        );

        assertTrue(
                conflict.path("refreshRequired").asBoolean()
        );

        assertFalse(
                conflict.path("retryable").asBoolean(true)
        );

        // A missing location is not an unconfigured profile.

        String missingLocationPath =
                "/api/organizations/"
                        + organizationId
                        + "/locations/"
                        + UUID.randomUUID()
                        + "/handling-duration-profile";

        expectStatus(
                send(clientA, fixtureA, "GET",
                        missingLocationPath, null, null),
                404
        );

        expectStatus(
                send(clientA, fixtureA, "PUT",
                        missingLocationPath, csrfA,
                        defaultRequest),
                404
        );

        expectStatus(
                send(clientA, fixtureA, "GET",
                        missingLocationPath + "?view=effective",
                        null, null),
                404
        );

        // Another organization's location must be inaccessible.

        UUID otherOrganization =
                OrganizationTestFixture.create(persistentAdmin);

        try {

            UUID otherLocation = createShipmentLocation(
                    persistentAdmin,
                    otherOrganization
            );

            String otherLocationPath =
                    "/api/organizations/"
                            + organizationId
                            + "/locations/"
                            + otherLocation
                            + "/handling-duration-profile";

            expectStatus(
                    send(clientA, fixtureA, "GET",
                            otherLocationPath, null, null),
                    404
            );

            expectStatus(
                    send(clientA, fixtureA, "GET",
                            otherLocationPath + "?view=effective",
                            null, null),
                    404
            );

            expectStatus(
                    send(clientA, fixtureA, "PUT",
                            otherLocationPath, csrfA,
                            defaultRequest),
                    404
            );

        } finally {

            OrganizationTestFixture.deleteOperationalFixtures(
                    persistentAdmin,
                    otherOrganization
            );
        }

        // User B has no persistent organization membership.

        for (String path : java.util.List.of(
                persistentPath,
                persistentLocationPath
        )) {

            assertPolicyAccessDenied(
                    send(clientB, fixtureB, "GET",
                            path, null, null)
            );

            assertPolicyAccessDenied(
                    send(clientB, fixtureB, "GET",
                            path + "?view=effective",
                            null, null)
            );

            assertPolicyAccessDenied(
                    send(clientB, fixtureB, "PUT",
                            path, csrfB, defaultRequest)
            );
        }

        // Establish a real authorized sandbox workspace.

        UUID sessionId = createWorkspace();

        UUID sandboxOrganizationId =
                findSyntheticOrganization(sessionId);

        UUID sandboxLocation = createShipmentLocation(
                sandboxAdmin,
                sandboxOrganizationId
        );

        String sandboxPath =
                workspacePath(sessionId)
                        + "/operations/handling-duration-profile";

        String sandboxLocationPath =
                workspacePath(sessionId)
                        + "/operations/locations/"
                        + sandboxLocation
                        + "/handling-duration-profile";

        JsonNode sandboxInitial = expectJson(
                send(clientA, fixtureA, "GET",
                        sandboxPath, null, null),
                200
        );

        assertEquals(
                0L,
                sandboxInitial.path("profileRevision").asLong()
        );

        assertFalse(
                sandboxInitial.path("persisted").asBoolean()
        );

        assertEffectiveLoading(

                expectJson(

                        send(clientA, fixtureA, "GET",

                                sandboxPath + "?view=effective",

                                null, null),

                        200
                ),

                1800L,

                3600L,

                "FALLBACK"
        );

        assertEffectiveLoading(

                expectJson(

                        send(clientA, fixtureA, "GET",

                                sandboxLocationPath + "?view=effective",

                                null, null),

                        200
                ),

                1800L,

                3600L,

                "FALLBACK"
        );

        assertEquals(
                0,
                countHandlingProfiles(
                        sandboxAdmin,
                        sandboxOrganizationId
                )
        );

        // Sandbox modifications require CSRF protection too.

        expectStatus(
                send(clientA, fixtureA, "PUT",
                        sandboxPath, null, defaultRequest),
                403
        );

        JsonNode sandboxDefault = expectJson(
                send(clientA, fixtureA, "PUT",
                        sandboxPath, csrfA,
                        handlingProfileRequest(0, 3600, 5400)),
                200
        );

        assertHandlingProfile(
                sandboxDefault,
                1,
                3600,
                5400
        );

        JsonNode sandboxOverride = expectJson(
                send(clientA, fixtureA, "PUT",
                        sandboxLocationPath, csrfA,
                        handlingProfileRequest(0, 120, 600)),
                200
        );

        assertHandlingProfile(
                sandboxOverride,
                1,
                120,
                600
        );

        assertEffectiveLoading(

                expectJson(

                        send(clientA, fixtureA, "GET",

                                sandboxPath + "?view=effective",

                                null, null),

                        200
                ),

                3600L,

                5400L,

                "ORGANIZATION_DEFAULT"
        );

        assertEffectiveLoading(

                expectJson(

                        send(clientA, fixtureA, "GET",

                                sandboxLocationPath + "?view=effective",

                                null, null),

                        200
                ),

                120L,

                600L,

                "LOCATION_SPECIFIC"
        );

        // Persistent locations cannot be resolved inside a sandbox.

        String inaccessibleSandboxLocation =
                workspacePath(sessionId)
                        + "/operations/locations/"
                        + persistentLocation
                        + "/handling-duration-profile";

        expectStatus(
                send(clientA, fixtureA, "GET",
                        inaccessibleSandboxLocation, null, null),
                404
        );

        expectStatus(
                send(clientA, fixtureA, "GET",
                        inaccessibleSandboxLocation + "?view=effective",
                        null, null),
                404
        );

        // Verify physical database separation.

        assertEquals(
                2,
                countHandlingProfiles(
                        persistentAdmin,
                        organizationId
                )
        );

        assertEquals(
                0,
                countHandlingProfiles(
                        sandboxAdmin,
                        organizationId
                )
        );

        assertEquals(
                2,
                countHandlingProfiles(
                        sandboxAdmin,
                        sandboxOrganizationId
                )
        );

        assertEquals(
                0,
                countHandlingProfiles(
                        persistentAdmin,
                        sandboxOrganizationId
                )
        );

        // Another user cannot access either sandbox profile.

        for (String path : java.util.List.of(
                sandboxPath,
                sandboxLocationPath
        )) {

            assertPolicyAccessDenied(
                    send(clientB, fixtureB, "GET",
                            path, null, null)
            );

            assertPolicyAccessDenied(
                    send(clientB, fixtureB, "GET",
                            path + "?view=effective",
                            null, null)
            );

            assertPolicyAccessDenied(
                    send(clientB, fixtureB, "PUT",
                            path, csrfB, defaultRequest)
            );
        }

        // Termination must immediately revoke operational access.

        expectStatus(
                send(clientA, fixtureA, "DELETE",
                        workspacePath(sessionId), csrfA, null),
                204
        );

        assertSessionStatus(sessionId, "TERMINATED");

        for (String path : java.util.List.of(
                sandboxPath,
                sandboxLocationPath
        )) {

            expectStatus(
                    send(clientA, fixtureA, "GET",
                            path, null, null),
                    403
            );

            expectStatus(
                    send(clientA, fixtureA, "PUT",
                            path, csrfA, defaultRequest),
                    403
            );
        }

        for (String path : java.util.List.of(
                sandboxPath,
                sandboxLocationPath
        )) {

            expectStatus(
                    send(clientA, fixtureA, "GET",
                            path + "?view=effective",
                            null, null),
                    403
            );
        }


        assertSessionStatus(sessionId, "TERMINATED");

        assertWorkspaceRemoved(
                sessionId,
                sandboxOrganizationId
        );

        assertEquals(
                0,
                countHandlingProfiles(
                        sandboxAdmin,
                        sandboxOrganizationId
                )
        );

        for (String path : java.util.List.of(
                sandboxPath,
                sandboxLocationPath
        )) {

            expectStatus(
                    send(clientA, fixtureA, "GET",
                            path + "?view=effective",
                            null, null),
                    403
            );
        }

        // Persistent configuration and revisions remain identical.

        assertEquals(
                persistentDefault,
                expectJson(
                        send(clientA, fixtureA, "GET",
                                persistentPath, null, null),
                        200
                )
        );

        assertEquals(
                revisedOverride,
                expectJson(
                        send(clientA, fixtureA, "GET",
                                persistentLocationPath, null, null),
                        200
                )
        );

        // Clearing a persisted profile does not delete its identity.

        String clearRequest = """
                {
                    "expectedProfileRevision": 2
                }
                """;

        JsonNode cleared = expectJson(
                send(clientA, fixtureA, "PUT",
                        persistentLocationPath, csrfA, clearRequest),
                200
        );

        assertEquals(
                3L,
                cleared.path("profileRevision").asLong()
        );

        assertTrue(cleared.path("persisted").asBoolean());

        assertFalse(cleared.path("configured").asBoolean());

        assertEffectiveLoading(

                expectJson(

                        send(clientA, fixtureA, "GET",

                                persistentLocationPath + "?view=effective",

                                null, null),

                        200
                ),

                1800L,

                2700L,

                "ORGANIZATION_DEFAULT"
        );

        assertFalse(cleared.hasNonNull("loading"));

        assertEquals(
                revisedOverride.path("profileId").asText(),
                cleared.path("profileId").asText()
        );

        assertEquals(
                2,
                countHandlingProfiles(
                        persistentAdmin,
                        organizationId
                )
        );
    }

    // ========================================================
    // Travel estimation policy lifecycle
    // ========================================================

    @Test
    void travelEstimationPoliciesRespectSecurityAndSandboxLifecycle()
            throws Exception {

        String persistentPath =
                "/api/organizations/"
                        + organizationId
                        + "/travel-estimation-policy";

        try {

            JsonNode initial = expectJson(

                    send(clientA, fixtureA, "GET",
                            persistentPath, null, null),

                    200
            );

            assertTravelSystemDefaults(initial, 0L);

            assertFalse(initial.path("persisted").asBoolean());

            assertEquals(
                    0,
                    countTravelPolicies(
                            persistentAdmin,
                            organizationId
                    )
            );

            String request =
                    travelPolicyRequest(0, 10, 20);

            // Modifications require CSRF protection.

            expectStatus(

                    send(clientA, fixtureA, "PUT",
                            persistentPath, null, request),

                    403
            );

            // Reject invalid and incomplete requests.

            expectStatus(

                    send(clientA, fixtureA, "PUT",
                            persistentPath, csrfA,
                            travelPolicyRequest(0, 30, 20)),

                    400
            );

            expectStatus(

                    send(clientA, fixtureA, "PUT",
                            persistentPath, csrfA,
                            """
                            {
                                "expectedPolicyRevision": 0,
                                "parameters": {}
                            }
                            """),

                    400
            );

            expectStatus(

                    send(clientA, fixtureA, "PUT",
                            persistentPath, csrfA,
                            """
                            {
                                "expectedPolicyRevision": 0
                            }
                            """),

                    400
            );

            assertEquals(
                    0,
                    countTravelPolicies(
                            persistentAdmin,
                            organizationId
                    )
            );

            // Owner persists the initial policy.

            JsonNode persistent = expectJson(

                    send(clientA, fixtureA, "PUT",
                            persistentPath, csrfA, request),

                    200
            );

            assertConfiguredTravelPolicy(
                    persistent, 1L, 10.0, 20.0
            );

            assertEquals(

                    persistent,

                    expectJson(

                            send(clientA, fixtureA, "GET",
                                    persistentPath, null, null),

                            200
                    )
            );

            // A stale revision cannot overwrite configuration.

            JsonNode conflict = expectJson(

                    send(clientA, fixtureA, "PUT",
                            persistentPath, csrfA,
                            travelPolicyRequest(0, 12, 24)),

                    409
            );

            assertEquals(

                    "TRAVEL_ESTIMATION_POLICY_REVISION_CHANGED",

                    conflict.path("code").asText()
            );

            assertTrue(
                    conflict.path("refreshRequired").asBoolean()
            );

            assertFalse(
                    conflict.path("retryable").asBoolean(true)
            );

            // User B has no membership in the organization.

            assertPolicyAccessDenied(

                    send(clientB, fixtureB, "GET",
                            persistentPath, null, null)
            );

            assertPolicyAccessDenied(

                    send(clientB, fixtureB, "PUT",
                            persistentPath, csrfB, request)
            );

            // Create an authorized sandbox workspace.

            UUID sessionId = createWorkspace();

            UUID sandboxOrganizationId =
                    findSyntheticOrganization(sessionId);

            String sandboxPath =
                    workspacePath(sessionId)
                            + "/operations/travel-estimation-policy";

            JsonNode sandboxInitial = expectJson(

                    send(clientA, fixtureA, "GET",
                            sandboxPath, null, null),

                    200
            );

            assertTravelSystemDefaults(
                    sandboxInitial, 0L
            );

            assertEquals(

                    0,

                    countTravelPolicies(
                            sandboxAdmin,
                            sandboxOrganizationId
                    )
            );

            // Sandbox configuration requires CSRF protection.

            expectStatus(

                    send(clientA, fixtureA, "PUT",
                            sandboxPath, null, request),

                    403
            );

            JsonNode sandboxPolicy = expectJson(

                    send(clientA, fixtureA, "PUT",
                            sandboxPath, csrfA,
                            travelPolicyRequest(0, 15, 25)),

                    200
            );

            assertConfiguredTravelPolicy(
                    sandboxPolicy, 1L, 15.0, 25.0
            );

            // Physical database separation.

            assertEquals(

                    1,

                    countTravelPolicies(
                            persistentAdmin,
                            organizationId
                    )
            );

            assertEquals(

                    0,

                    countTravelPolicies(
                            sandboxAdmin,
                            organizationId
                    )
            );

            assertEquals(

                    1,

                    countTravelPolicies(
                            sandboxAdmin,
                            sandboxOrganizationId
                    )
            );

            assertEquals(

                    0,

                    countTravelPolicies(
                            persistentAdmin,
                            sandboxOrganizationId
                    )
            );

            assertEquals(

                    persistent,

                    expectJson(

                            send(clientA, fixtureA, "GET",
                                    persistentPath, null, null),

                            200
                    )
            );

            // A different user cannot access the workspace.

            assertPolicyAccessDenied(

                    send(clientB, fixtureB, "GET",
                            sandboxPath, null, null)
            );

            assertPolicyAccessDenied(

                    send(clientB, fixtureB, "PUT",
                            sandboxPath, csrfB, request)
            );

            // Termination immediately revokes access.

            expectStatus(

                    send(clientA, fixtureA, "DELETE",
                            workspacePath(sessionId),
                            csrfA, null),

                    204
            );

            assertSessionStatus(sessionId, "TERMINATED");

            expectStatus(

                    send(clientA, fixtureA, "GET",
                            sandboxPath, null, null),

                    403
            );

            expectStatus(

                    send(clientA, fixtureA, "PUT",
                            sandboxPath, csrfA, request),

                    403
            );


            assertSessionStatus(sessionId, "TERMINATED");

            assertWorkspaceRemoved(
                    sessionId,
                    sandboxOrganizationId
            );

            assertEquals(

                    0,

                    countTravelPolicies(
                            sandboxAdmin,
                            sandboxOrganizationId
                    )
            );

            expectStatus(

                    send(clientA, fixtureA, "GET",
                            sandboxPath, null, null),

                    403
            );

            assertEquals(

                    persistent,

                    expectJson(

                            send(clientA, fixtureA, "GET",
                                    persistentPath, null, null),

                            200
                    )
            );

            // Clearing the persistent policy restores defaults.

            JsonNode cleared = expectJson(

                    send(clientA, fixtureA, "PUT",
                            persistentPath, csrfA,
                            """
                            {
                                "expectedPolicyRevision": 1,
                                "parameters": null
                            }
                            """),

                    200
            );

            assertTravelSystemDefaults(cleared, 2L);

            assertTrue(cleared.path("persisted").asBoolean());

            assertEquals(

                    1,

                    countTravelPolicies(
                            persistentAdmin,
                            organizationId
                    )
            );

        } finally {

            deletePersistentTravelPolicy();
        }
    }

    @Test
    void administratorCanConfigureTravelEstimationPolicies()
            throws Exception {

        assertTravelPolicyRole("ADMIN", true);
    }

    @Test
    void operatorCanReadButCannotConfigureTravelEstimationPolicies()
            throws Exception {

        assertTravelPolicyRole("OPERATOR", false);
    }

    @Test
    void viewerCanReadButCannotConfigureTravelEstimationPolicies()
            throws Exception {

        assertTravelPolicyRole("VIEWER", false);
    }

    private void assertTravelPolicyRole(

            String role,

            boolean canManage

    ) throws Exception {

        assertEquals(

                1,

                persistentAdmin.update("""
                        INSERT INTO public.organization_memberships (

                            id,

                            organization_id,

                            user_id,

                            role,

                            status,

                            joined_at,

                            updated_at
                        )

                        VALUES (

                            ?, ?, ?, ?, 'ACTIVE',

                            CURRENT_TIMESTAMP,

                            CURRENT_TIMESTAMP
                        )
                        """,

                        UUID.randomUUID(),

                        organizationId,

                        userB,

                        role
                )
        );

        String path =
                "/api/organizations/"
                        + organizationId
                        + "/travel-estimation-policy";

        try {

            JsonNode initial = expectJson(

                    send(clientB, fixtureB, "GET",
                            path, null, null),

                    200
            );

            assertTravelSystemDefaults(initial, 0L);

            HttpResponse<String> modification = send(

                    clientB,

                    fixtureB,

                    "PUT",

                    path,

                    csrfB,

                    travelPolicyRequest(0, 10, 20)
            );

            if (canManage) {

                assertConfiguredTravelPolicy(

                        expectJson(modification, 200),

                        1L,

                        10.0,

                        20.0
                );

            } else {

                expectStatus(modification, 403);

                assertEquals(

                        initial,

                        expectJson(

                                send(clientB, fixtureB, "GET",
                                        path, null, null),

                                200
                        )
                );
            }

            assertEquals(

                    canManage ? 1 : 0,

                    countTravelPolicies(
                            persistentAdmin,
                            organizationId
                    )
            );

        } finally {

            deletePersistentTravelPolicy();
        }
    }

    // ========================================================
    // Travel estimation policy assertions
    // ========================================================

    private void assertTravelSystemDefaults(

            JsonNode policy,

            long revision

    ) {

        assertEquals(
                revision,
                policy.path("policyRevision").asLong()
        );

        assertFalse(
                policy.path("configured").asBoolean()
        );

        assertFalse(
                policy.hasNonNull("parameters")
        );

        assertEquals(

                "SYSTEM_DEFAULT",

                policy.path("resolutionLevel").asText()
        );

        assertEquals(

                "charron:geographic-travel-defaults:v1",

                policy.path("basisReference").asText()
        );

        var effective =
                policy.path("effectiveParameters");

        assertTrue(effective.isObject());

        assertEquals(

                15.6464,

                effective.path(
                        "minimumEffectiveSpeedMetersPerSecond"
                ).asDouble(),

                1.0e-9
        );

        assertEquals(

                24.5872,

                effective.path(
                        "maximumEffectiveSpeedMetersPerSecond"
                ).asDouble(),

                1.0e-9
        );

        assertEquals(

                1.15,

                effective.path(
                        "minimumRoadDistanceMultiplier"
                ).asDouble(),

                1.0e-9
        );

        assertEquals(

                1.45,

                effective.path(
                        "maximumRoadDistanceMultiplier"
                ).asDouble(),

                1.0e-9
        );
    }

    private void assertConfiguredTravelPolicy(

            JsonNode policy,

            long revision,

            double minimumSpeed,

            double maximumSpeed

    ) {

        assertTrue(policy.path("persisted").asBoolean());

        assertTrue(policy.path("configured").asBoolean());

        assertEquals(

                revision,

                policy.path("policyRevision").asLong()
        );

        assertEquals(

                "ORGANIZATION_DEFAULT",

                policy.path("resolutionLevel").asText()
        );

        assertTrue(

                policy.path("basisReference")
                        .asText()
                        .startsWith("travel-estimation-policy:")
        );

        var effective =
                policy.path("effectiveParameters");

        assertEquals(

                policy.path("parameters"),

                effective
        );

        assertEquals(

                minimumSpeed,

                effective.path(
                        "minimumEffectiveSpeedMetersPerSecond"
                ).asDouble(),

                1.0e-9
        );

        assertEquals(

                maximumSpeed,

                effective.path(
                        "maximumEffectiveSpeedMetersPerSecond"
                ).asDouble(),

                1.0e-9
        );

        assertEquals(

                1.1,

                effective.path(
                        "minimumRoadDistanceMultiplier"
                ).asDouble(),

                1.0e-9
        );

        assertEquals(

                1.6,

                effective.path(
                        "maximumRoadDistanceMultiplier"
                ).asDouble(),

                1.0e-9
        );
    }

    private String travelPolicyRequest(

            long revision,

            long minimumSpeed,

            long maximumSpeed

    ) {

        return """
                {
                    "expectedPolicyRevision": %d,
                    "parameters": {
                        "minimumEffectiveSpeedMetersPerSecond": %d,
                        "maximumEffectiveSpeedMetersPerSecond": %d,
                        "minimumRoadDistanceMultiplier": 1.1,
                        "maximumRoadDistanceMultiplier": 1.6
                    }
                }
                """.formatted(

                        revision,

                        minimumSpeed,

                        maximumSpeed
                );
    }

    private int countTravelPolicies(

            JdbcTemplate template,

            UUID ownerOrganizationId

    ) {

        return template.queryForObject("""
                SELECT COUNT(*)

                FROM public.travel_estimation_policies

                WHERE organization_id = ?
                """,

                Integer.class,

                ownerOrganizationId
        );
    }

    private void deletePersistentTravelPolicy() {

        persistentAdmin.update("""
                DELETE FROM public.travel_estimation_policies

                WHERE organization_id = ?
                """,

                organizationId
        );
    }


    @Test
    void administratorCanConfigureHandlingProfiles()
            throws Exception {

        assertHandlingProfileRole("ADMIN", true);
    }

    @Test
    void operatorCanReadButCannotConfigureHandlingProfiles()
            throws Exception {

        assertHandlingProfileRole("OPERATOR", false);
    }

    @Test
    void viewerCanReadButCannotConfigureHandlingProfiles()
            throws Exception {

        assertHandlingProfileRole("VIEWER", false);
    }

    // ========================================================
    // Role authorization and profile assertions
    // ========================================================

    private void assertHandlingProfileRole(

            String role,

            boolean canManage

    ) throws Exception {

        assertEquals(
                1,
                persistentAdmin.update("""
                        INSERT INTO public.organization_memberships (
                            id,
                            organization_id,
                            user_id,
                            role,
                            status,
                            joined_at,
                            updated_at
                        )
                        VALUES (
                            ?, ?, ?, ?, 'ACTIVE',
                            CURRENT_TIMESTAMP,
                            CURRENT_TIMESTAMP
                        )
                        """,
                        UUID.randomUUID(),
                        organizationId,
                        userB,
                        role
                )
        );

        UUID location = createShipmentLocation(
                persistentAdmin,
                organizationId
        );

        String defaultPath =
                "/api/organizations/"
                        + organizationId
                        + "/handling-duration-profile";

        String locationPath =
                "/api/organizations/"
                        + organizationId
                        + "/locations/"
                        + location
                        + "/handling-duration-profile";

        for (String path : java.util.List.of(
                defaultPath,
                locationPath
        )) {

            JsonNode initial = expectJson(
                    send(clientB, fixtureB, "GET",
                            path, null, null),
                    200
            );

            assertEquals(
                    0L,
                    initial.path("profileRevision").asLong()
            );

            assertFalse(
                    initial.path("persisted").asBoolean()
            );

            boolean inheritsOrganization =
                    canManage && path.equals(locationPath);

            JsonNode effectiveBefore = expectJson(

                    send(clientB, fixtureB, "GET",

                            path + "?view=effective",

                            null, null),

                    200
            );

            assertEffectiveLoading(

                    effectiveBefore,

                    inheritsOrganization ? 300L : 1800L,

                    inheritsOrganization ? 600L : 3600L,

                    inheritsOrganization
                            ? "ORGANIZATION_DEFAULT"
                            : "FALLBACK"
            );

            assertEquals(

                    inheritsOrganization ? 1 : 0,

                    countHandlingProfiles(
                            persistentAdmin,
                            organizationId
                    )
            );

            HttpResponse<String> modification = send(
                    clientB,
                    fixtureB,
                    "PUT",
                    path,
                    csrfB,
                    handlingProfileRequest(0, 300, 600)
            );

            if (canManage) {

                assertHandlingProfile(
                        expectJson(modification, 200),
                        1,
                        300,
                        600
                );

                JsonNode effectiveAfter = expectJson(

                        send(clientB, fixtureB, "GET",

                                path + "?view=effective",

                                null, null),

                        200
                );

                assertEffectiveLoading(

                        effectiveAfter,

                        300L,

                        600L,

                        path.equals(locationPath)
                                ? "LOCATION_SPECIFIC"
                                : "ORGANIZATION_DEFAULT"
                );

            } else {

                expectStatus(modification, 403);

                JsonNode unchanged = expectJson(
                        send(clientB, fixtureB, "GET",
                                path, null, null),
                        200
                );

                assertEquals(initial, unchanged);

                JsonNode effectiveAfter = expectJson(

                        send(clientB, fixtureB, "GET",

                                path + "?view=effective",

                                null, null),

                        200
                );

                assertEquals(effectiveBefore, effectiveAfter);
            }
        }

        assertEquals(
                canManage ? 2 : 0,
                countHandlingProfiles(
                        persistentAdmin,
                        organizationId
                )
        );
    }

    private void assertEffectiveLoading(

            JsonNode profile,

            long minimumSeconds,

            long maximumSeconds,

            String resolutionLevel

    ) {

        var loading = profile.path("loading");

        assertEquals(

                minimumSeconds,

                loading.path("minimumSeconds").asLong()
        );

        assertEquals(

                maximumSeconds,

                loading.path("maximumSeconds").asLong()
        );

        assertEquals(

                resolutionLevel,

                loading.path("resolutionLevel").asText()
        );

        assertEquals(

                "FALLBACK".equals(resolutionLevel)
                        ? "CHARRON_ESTIMATED"
                        : "ORGANIZATION_PROVIDED",

                loading.path("source").asText()
        );

        String basis = loading.path("basisReference").asText();

        if ("FALLBACK".equals(resolutionLevel)) {

            assertEquals("charron:handling-defaults:v1", basis);

        } else {

            assertTrue(basis.startsWith("handling-profile:"));
        }
    }

    private void assertHandlingProfile(

            JsonNode profile,

            long revision,

            long minimumSeconds,

            long maximumSeconds

    ) {

        assertTrue(profile.hasNonNull("profileId"));

        assertEquals(
                revision,
                profile.path("profileRevision").asLong()
        );

        assertTrue(profile.path("persisted").asBoolean());

        assertTrue(profile.path("configured").asBoolean());

        assertTrue(profile.path("loading").isObject());

        assertTrue(
                profile.path("loading")
                        .path("minimumSeconds")
                        .isIntegralNumber()
        );

        assertTrue(
                profile.path("loading")
                        .path("maximumSeconds")
                        .isIntegralNumber()
        );

        assertEquals(
                minimumSeconds,
                profile.path("loading")
                        .path("minimumSeconds")
                        .asLong()
        );

        assertEquals(
                maximumSeconds,
                profile.path("loading")
                        .path("maximumSeconds")
                        .asLong()
        );
    }

    private String handlingProfileRequest(

            long revision,

            long minimumSeconds,

            long maximumSeconds

    ) {

        return """
                {
                    "expectedProfileRevision": %d,
                    "loading": {
                        "minimumSeconds": %d,
                        "maximumSeconds": %d
                    }
                }
                """.formatted(
                        revision,
                        minimumSeconds,
                        maximumSeconds
                );
    }

    private int countHandlingProfiles(

            JdbcTemplate template,

            UUID ownerOrganizationId

    ) {

        return template.queryForObject("""
                SELECT COUNT(*)
                FROM public.handling_duration_profiles
                WHERE organization_id = ?
                """,
                Integer.class,
                ownerOrganizationId
        );
    }

    private int countGeographicPolicies(
            JdbcTemplate template,
            UUID organizationId
    ) {

        return template.queryForObject("""
                SELECT COUNT(*)
                FROM public.geographic_compatibility_policies
                WHERE organization_id = ?
                """,
                Integer.class,
                organizationId
        );
    }

    private void assertPolicyAccessDenied(
            HttpResponse<String> response
    ) {

        assertTrue(
                response.statusCode() == 403
                        || response.statusCode() == 404,
                "Expected access denial, received "
                        + response.statusCode()
                        + ": "
                        + response.body()
        );
    }

    @Test
    void persistentAndSandboxCargoRemainPhysicallyIsolated()
            throws Exception {

        // Create persistent cargo through the existing API.

        String persistentCargoPath =
                "/api/organizations/"
                        + organizationId
                        + "/cargo";

        UUID persistentCargoId = registerCargo(
                clientA,
                fixtureA,
                csrfA,
                persistentCargoPath,
                "Persistent Test Cargo"
        );

        assertCargoOwnership(
                persistentAdmin,
                persistentCargoId,
                organizationId
        );

        assertEquals(
                0,
                countCargo(sandboxAdmin, persistentCargoId)
        );

        // Create the sandbox through the actual lifecycle API.

        UUID sessionId = createWorkspace();

        UUID syntheticOrganizationId =
                findSyntheticOrganization(sessionId);

        assertNotEquals(
                organizationId,
                syntheticOrganizationId
        );

        assertEquals(
                sessionId,
                createWorkspace(),
                "Workspace creation must be idempotent"
        );

        String sandboxCargoPath =
                sandboxCargoPath(sessionId);

        assertEquals(
                0,
                readCargoList(
                        clientA,
                        fixtureA,
                        sandboxCargoPath
                ).size()
        );

        UUID sandboxCargoId = registerCargo(
                clientA,
                fixtureA,
                csrfA,
                sandboxCargoPath,
                "Sandbox Test Cargo"
        );

        // Verify both physical databases independently.

        assertCargoOwnership(
                sandboxAdmin,
                sandboxCargoId,
                syntheticOrganizationId
        );

        assertEquals(
                0,
                countCargo(persistentAdmin, sandboxCargoId)
        );

        assertEquals(
                0,
                countCargo(sandboxAdmin, persistentCargoId)
        );

        // Validate both list endpoints.

        JsonNode persistentCargo = readCargoList(
                clientA,
                fixtureA,
                persistentCargoPath
        );

        assertEquals(1, persistentCargo.size());

        assertEquals(
                persistentCargoId.toString(),
                persistentCargo.get(0).get("id").asText()
        );

        JsonNode sandboxCargo = readCargoList(
                clientA,
                fixtureA,
                sandboxCargoPath
        );

        assertEquals(1, sandboxCargo.size());

        assertEquals(
                sandboxCargoId.toString(),
                sandboxCargo.get(0).get("id").asText()
        );

        // Validate individual retrieval.

        JsonNode retrieved = expectJson(
                send(
                        clientA,
                        fixtureA,
                        "GET",
                        sandboxCargoPath + "/" + sandboxCargoId,
                        null,
                        null
                ),
                200
        );

        assertEquals(
                sandboxCargoId.toString(),
                retrieved.get("id").asText()
        );

        assertEquals(
                "Sandbox Test Cargo",
                retrieved.get("name").asText()
        );

        // A persistent resource must not be visible in sandbox.

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "GET",
                        sandboxCargoPath + "/" + persistentCargoId,
                        null,
                        null
                ),
                404
        );

        // A sandbox resource must not be visible in persistent.

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "GET",
                        persistentCargoPath + "/" + sandboxCargoId,
                        null,
                        null
                ),
                404
        );

        // Successful termination includes physical removal.

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "DELETE",
                        workspacePath(sessionId),
                        csrfA,
                        null
                ),
                204
        );

        assertSessionStatus(
                sessionId,
                "TERMINATED"
        );

        assertEquals(
                0,
                countCargo(sandboxAdmin, sandboxCargoId)
        );

        // Entitlement must be revoked immediately.

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "GET",
                        sandboxCargoPath,
                        null,
                        null
                ),
                403
        );


        assertSessionStatus(
                sessionId,
                "TERMINATED"
        );

        assertEquals(
                0,
                countCargo(sandboxAdmin, sandboxCargoId)
        );

        assertWorkspaceRemoved(
                sessionId,
                syntheticOrganizationId
        );

        // Sandbox recovery must not affect persistent cargo.

        assertCargoOwnership(
                persistentAdmin,
                persistentCargoId,
                organizationId
        );

        assertEquals(
                1,
                readCargoList(
                        clientA,
                        fixtureA,
                        persistentCargoPath
                ).size()
        );
    }

    // ========================================================
    // Cross-user HTTP authorization
    // ========================================================

    @Test
    void anotherUserCannotAccessOrTerminateWorkspace()
            throws Exception {

        UUID sessionId = createWorkspace();

        String cargoPath =
                sandboxCargoPath(sessionId);

        UUID cargoId = registerCargo(
                clientA,
                fixtureA,
                csrfA,
                cargoPath,
                "Protected Sandbox Cargo"
        );

        expectStatus(
                send(
                        clientB,
                        fixtureB,
                        "GET",
                        workspacePath(sessionId),
                        null,
                        null
                ),
                403
        );

        expectStatus(
                send(
                        clientB,
                        fixtureB,
                        "GET",
                        cargoPath,
                        null,
                        null
                ),
                403
        );

        expectStatus(
                send(
                        clientB,
                        fixtureB,
                        "GET",
                        cargoPath + "/" + cargoId,
                        null,
                        null
                ),
                403
        );

        expectStatus(
                send(
                        clientB,
                        fixtureB,
                        "POST",
                        cargoPath,
                        csrfB,
                        cargoRequest("Unauthorized Cargo")
                ),
                403
        );

        expectStatus(
                send(
                        clientB,
                        fixtureB,
                        "DELETE",
                        workspacePath(sessionId),
                        csrfB,
                        null
                ),
                403
        );

        assertSessionStatus(
                sessionId,
                "ACTIVE"
        );

        assertEquals(
                1,
                readCargoList(
                        clientA,
                        fixtureA,
                        cargoPath
                ).size()
        );
    }

    @Test
    void syntheticOrganizationCannotUsePersistentRoute()
            throws Exception {

        UUID sessionId = createWorkspace();

        UUID syntheticOrganizationId =
                findSyntheticOrganization(sessionId);

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "GET",
                        "/api/organizations/"
                                + syntheticOrganizationId
                                + "/cargo",
                        null,
                        null
                ),
                403
        );

        assertEquals(
                0,
                readCargoList(
                        clientA,
                        fixtureA,
                        sandboxCargoPath(sessionId)
                ).size()
        );
    }

    // ========================================================
    // Authentication and CSRF enforcement
    // ========================================================

    @Test
    void unauthenticatedWorkspaceAccessIsRejected()
            throws Exception {

        UUID sessionId = createWorkspace();

        try (HttpClient anonymous = createHttpClient()) {

            var anonymousFixture =
                    new AuthenticatedHttpTestFixture(
                            anonymous,
                            port
                    );

            expectStatus(
                    send(
                            anonymous,
                            anonymousFixture,
                            "GET",
                            workspacePath(sessionId),
                            null,
                            null
                    ),
                    401
            );

            expectStatus(
                    send(
                            anonymous,
                            anonymousFixture,
                            "GET",
                            sandboxCargoPath(sessionId),
                            null,
                            null
                    ),
                    401
            );
        }
    }

    @Test
    void workspaceCreationRequiresCsrf()
            throws Exception {

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "POST",
                        WORKSPACES,
                        null,
                        null
                ),
                403
        );

        assertEquals(
                0,
                persistentAdmin.queryForObject("""
                        SELECT COUNT(*)::INTEGER
                        FROM public.sandbox_sessions
                        WHERE user_id = ?
                        """,
                        Integer.class,
                        userA
                )
        );
    }

    @Test
    void cargoRegistrationAndTerminationRequireCsrf()
            throws Exception {

        UUID sessionId = createWorkspace();

        String cargoPath =
                sandboxCargoPath(sessionId);

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "POST",
                        cargoPath,
                        null,
                        cargoRequest("Rejected Cargo")
                ),
                403
        );

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "DELETE",
                        workspacePath(sessionId),
                        null,
                        null
                ),
                403
        );

        assertSessionStatus(
                sessionId,
                "ACTIVE"
        );

        assertEquals(
                0,
                readCargoList(
                        clientA,
                        fixtureA,
                        cargoPath
                ).size()
        );
    }

    // ========================================================
    // Authentication invalidation and recovery
    // ========================================================

    @Test
    void logoutRevokesEntitlementAndEnablesRecovery()
            throws Exception {

        UUID sessionId = createWorkspace();

        UUID syntheticOrganizationId =
                findSyntheticOrganization(sessionId);

        UUID cargoId = registerCargo(
                clientA,
                fixtureA,
                csrfA,
                sandboxCargoPath(sessionId),
                "Logout Cleanup Cargo"
        );

        fixtureA.logout();

        assertSessionStatus(
                sessionId,
                "TERMINATING"
        );

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "GET",
                        sandboxCargoPath(sessionId),
                        null,
                        null
                ),
                401
        );

        var maintenance =
                maintenanceService.execute(100, 1000);

        assertTrue(
                maintenance.successful(),
                maintenance.toString()
        );

        assertSessionStatus(
                sessionId,
                "TERMINATED"
        );

        assertWorkspaceRemoved(
                sessionId,
                syntheticOrganizationId
        );

        assertEquals(
                0,
                countCargo(sandboxAdmin, cargoId)
        );
    }


    // ========================================================
    // Fleet operational integration
    // ========================================================

    @Test
    void fleetOperationsRemainPhysicallyIsolated()
            throws Exception {

        UUID sessionId = createWorkspace();

        UUID syntheticOrganizationId =
                findSyntheticOrganization(sessionId);

        String equipmentPath =
                workspacePath(sessionId)
                        + "/operations/equipment";

        String persistentEquipmentPath =
                "/api/organizations/"
                        + organizationId
                        + "/equipment";

        // Register equipment without external VIN dependencies.

        String registration = """
                {
                    "name": "Sandbox Test Truck",
                    "category": "STRAIGHT_TRUCK"
                }
                """;

        JsonNode equipment = expectJson(
                send(
                        clientA,
                        fixtureA,
                        "POST",
                        equipmentPath,
                        csrfA,
                        registration
                ),
                201
        );

        UUID equipmentId = UUID.fromString(
                equipment.get("id").asText()
        );

        String resourcePath =
                equipmentPath + "/" + equipmentId;

        assertEquals(
                syntheticOrganizationId,
                sandboxAdmin.queryForObject("""
                        SELECT organization_id
                        FROM public.equipment
                        WHERE id = ?
                        """,
                        UUID.class,
                        equipmentId
                )
        );

        assertEquals(
                0,
                persistentAdmin.queryForObject("""
                        SELECT COUNT(*)::INTEGER
                        FROM public.equipment
                        WHERE id = ?
                        """,
                        Integer.class,
                        equipmentId
                )
        );

        // Verify equipment listing.

        JsonNode equipmentList = expectJson(
                send(
                        clientA,
                        fixtureA,
                        "GET",
                        equipmentPath,
                        null,
                        null
                ),
                200
        );

        assertEquals(1, equipmentList.size());

        assertEquals(
                equipmentId.toString(),
                equipmentList.get(0).get("id").asText()
        );

        // Configure dimensions and weight specifications.

        String specifications = """
                {
                    "lengthMm": 8000,
                    "widthMm": 2500,
                    "heightMm": 3500,
                    "weightSpecificationsPresent": true,
                    "emptyWeightGrams": 8000000,
                    "grossWeightRatingGrams": 16000000,
                    "ratedPayloadCapacityGrams": 8000000
                }
                """;

        expectJson(
                send(
                        clientA,
                        fixtureA,
                        "PUT",
                        resourcePath + "/specifications",
                        csrfA,
                        specifications
                ),
                200
        );

        JsonNode savedSpecifications = expectJson(
                send(
                        clientA,
                        fixtureA,
                        "GET",
                        resourcePath + "/specifications",
                        null,
                        null
                ),
                200
        );

        assertEquals(
                8000L,
                savedSpecifications.get("lengthMm").asLong()
        );

        // Create equipment capability.

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "POST",
                        resourcePath + "/capabilities",
                        csrfA,
                        """
                        {"capability":"CARGO_TRANSPORT"}
                        """
                ),
                201
        );

        JsonNode capabilities = expectJson(
                send(
                        clientA,
                        fixtureA,
                        "GET",
                        resourcePath + "/capabilities",
                        null,
                        null
                ),
                200
        );

        assertEquals(1, capabilities.size());

        assertEquals(
                "CARGO_TRANSPORT",
                capabilities.get(0).asText()
        );

        // Create a cargo space.

        JsonNode cargoSpace = expectJson(
                send(
                        clientA,
                        fixtureA,
                        "POST",
                        resourcePath + "/cargo-spaces",
                        csrfA,
                        """
                        {
                            "name": "Main Cargo Space",
                            "type": "ENCLOSED",
                            "usableLengthMm": 6500,
                            "usableWidthMm": 2300,
                            "usableHeightMm": 2500
                        }
                        """
                ),
                201
        );

        assertTrue(cargoSpace.hasNonNull("id"));

        assertEquals(
                equipmentId.toString(),
                cargoSpace.get("equipmentId").asText()
        );

        // Create an equipment configuration.

        JsonNode configuration = expectJson(
                send(
                        clientA,
                        fixtureA,
                        "POST",
                        resourcePath + "/configurations",
                        csrfA,
                        """
                        {
                            "name": "Standard Configuration",
                            "active": true
                        }
                        """
                ),
                201
        );

        UUID configurationId = UUID.fromString(
                configuration.get("id").asText()
        );

        String configurationPath =
                resourcePath
                        + "/configurations/"
                        + configurationId;

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "POST",
                        configurationPath + "/capabilities",
                        csrfA,
                        """
                        {"capability":"ENCLOSED_CARGO"}
                        """
                ),
                201
        );

        // Verify derived operating weights.

        expectJson(
                send(
                        clientA,
                        fixtureA,
                        "GET",
                        configurationPath + "/operating-weights",
                        null,
                        null
                ),
                200
        );

        // Record an immutable modification event.

        JsonNode modification = expectJson(
                send(
                        clientA,
                        fixtureA,
                        "POST",
                        resourcePath + "/modifications",
                        csrfA,
                        """
                        {
                            "type": "INSTALLATION",
                            "description": "Test cargo restraint",
                            "effectiveAt": "2026-01-01T00:00:00Z"
                        }
                        """
                ),
                201
        );

        assertTrue(modification.hasNonNull("id"));
        assertTrue(modification.hasNonNull("eventId"));

        // Verify operational and historical records.

        String[] populatedTables = {
                "equipment",
                "equipment_specifications",
                "equipment_capabilities",
                "equipment_cargo_spaces",
                "equipment_configurations",
                "equipment_configuration_capabilities",
                "equipment_modifications",
                "equipment_modification_events"
        };

        for (String table : populatedTables) {

            assertEquals(
                    1,
                    countFleetRows(
                            sandboxAdmin,
                            table,
                            syntheticOrganizationId
                    ),
                    "Missing sandbox record: " + table
            );

            assertEquals(
                    0,
                    countFleetRows(
                            persistentAdmin,
                            table,
                            syntheticOrganizationId
                    ),
                    "Persistent database contamination: " + table
            );
        }

        // No VIN was supplied, so no snapshot is expected.

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "GET",
                        resourcePath + "/vin-decodes/latest",
                        null,
                        null
                ),
                204
        );

        // Persistent routes cannot retrieve sandbox equipment.

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "GET",
                        persistentEquipmentPath
                                + "/" + equipmentId
                                + "/specifications",
                        null,
                        null
                ),
                404
        );

        // Another authenticated user cannot access fleet data.

        expectStatus(
                send(
                        clientB,
                        fixtureB,
                        "GET",
                        equipmentPath,
                        null,
                        null
                ),
                403
        );

        // Terminate the workspace.

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "DELETE",
                        workspacePath(sessionId),
                        csrfA,
                        null
                ),
                204
        );

        assertSessionStatus(sessionId, "TERMINATED");

        assertSessionStatus(sessionId, "TERMINATED");

        // Confirm all operational and historical data was removed.

        for (String table : populatedTables) {

            assertEquals(
                    0,
                    countFleetRows(
                            sandboxAdmin,
                            table,
                            syntheticOrganizationId
                    ),
                    "Residual sandbox records: " + table
            );
        }

        assertWorkspaceRemoved(
                sessionId,
                syntheticOrganizationId
        );
    }

    private int countFleetRows(
            JdbcTemplate jdbc,
            String table,
            UUID organizationId
    ) {

        if (!java.util.Set.of(
                "equipment",
                "equipment_specifications",
                "equipment_capabilities",
                "equipment_cargo_spaces",
                "equipment_configurations",
                "equipment_configuration_capabilities",
                "equipment_modifications",
                "equipment_modification_events"
        ).contains(table)) {

            throw new IllegalArgumentException(
                    "Unexpected fleet table"
            );
        }

        return jdbc.queryForObject(
                "SELECT COUNT(*)::INTEGER FROM public."
                        + table
                        + " WHERE organization_id = ?",
                Integer.class,
                organizationId
        );
    }


    // ========================================================
    // Combined movement and loading workflow
    // ========================================================

    @Test
    void movementAndLoadingWorkflowRemainsIsolated()
            throws Exception {

        UUID sessionId = createWorkspace();

        UUID syntheticOrganizationId =
                findSyntheticOrganization(sessionId);

        String base =
                workspacePath(sessionId) + "/operations";

        String persistentBase =
                "/api/organizations/" + organizationId;

        // Preserve a persistent cargo record throughout cleanup.

        UUID persistentCargoId = registerCargo(
                clientA,
                fixtureA,
                csrfA,
                persistentBase + "/cargo",
                "Persistent Workflow Control"
        );

        // Register equipment without third-party dependencies.

        JsonNode equipment = workflowJson(
                "POST",
                base + "/equipment",
                """
                {
                    "name": "Workflow Truck",
                    "category": "STRAIGHT_TRUCK"
                }
                """,
                201
        );

        UUID equipmentId = UUID.fromString(
                equipment.get("id").asText()
        );

        String equipmentPath =
                base + "/equipment/" + equipmentId;

        workflowJson(
                "PUT",
                equipmentPath + "/specifications",
                """
                {
                    "lengthMm": 8000,
                    "widthMm": 2500,
                    "heightMm": 3500,
                    "weightSpecificationsPresent": true,
                    "emptyWeightGrams": 8000000,
                    "grossWeightRatingGrams": 16000000,
                    "ratedPayloadCapacityGrams": 8000000
                }
                """,
                200
        );

        expectStatus(
                workflowRequest(
                        "POST",
                        equipmentPath + "/capabilities",
                        """
                        {"capability":"PROPULSION"}
                        """
                ),
                201
        );

        expectStatus(
                workflowRequest(
                        "POST",
                        equipmentPath + "/capabilities",
                        """
                        {"capability":"CARGO_TRANSPORT"}
                        """
                ),
                201
        );

        JsonNode cargoSpace = workflowJson(
                "POST",
                equipmentPath + "/cargo-spaces",
                """
                {
                    "name": "Workflow Cargo Space",
                    "type": "ENCLOSED",
                    "usableLengthMm": 6500,
                    "usableWidthMm": 2300,
                    "usableHeightMm": 2500
                }
                """,
                201
        );

        UUID cargoSpaceId = UUID.fromString(
                cargoSpace.get("id").asText()
        );

        // Register native CHARRON cargo.

        UUID cargoId = registerCargo(
                clientA,
                fixtureA,
                csrfA,
                base + "/cargo",
                "Workflow Test Cargo"
        );

        // Create a movement through its actual API.

        String movementReference =
                "MOV-" + UUID.randomUUID()
                        .toString().substring(0, 8);

        java.time.Instant departure =
                java.time.Instant.now().plus(
                        Duration.ofDays(1)
                );

        java.time.Instant arrival =
                departure.plus(Duration.ofDays(1));

        String movementRequest =
                objectMapper.createObjectNode()
                        .put("reference", movementReference)
                        .put("origin", "Denver, CO")
                        .put("destination", "Dallas, TX")
                        .put("plannedDeparture", departure.toString())
                        .put("plannedArrival", arrival.toString())
                        .toString();

        HttpResponse<String> movementResponse =
                workflowRequest(
                        "POST",
                        base + "/movements",
                        movementRequest
                );

        JsonNode movement =
                expectJson(movementResponse, 201);

        UUID movementId = UUID.fromString(
                movement.get("id").asText()
        );

        String movementPath =
                base + "/movements/" + movementId;

        assertEquals(
                movementPath,
                movementResponse.headers()
                        .firstValue("Location")
                        .orElseThrow()
        );

        assertEquals(
                "PLANNED",
                movement.get("status").asText()
        );

        assertEquals(
                movementId.toString(),
                workflowJson(
                        "GET",
                        movementPath,
                        null,
                        200
                ).get("id").asText()
        );

        assertEquals(
                1,
                workflowJson(
                        "GET",
                        base + "/movements",
                        null,
                        200
                ).size()
        );

        // A loading plan cannot precede equipment assignment.

        String planRequest =
                objectMapper.createObjectNode()
                        .put("equipmentId", equipmentId.toString())
                        .put("cargoSpaceId", cargoSpaceId.toString())
                        .toString();

        expectStatus(
                workflowRequest(
                        "POST",
                        movementPath + "/loading-plans",
                        planRequest
                ),
                409
        );

        // Assign equipment to the movement.

        String assignmentRequest =
                objectMapper.createObjectNode()
                        .put("equipmentId", equipmentId.toString())
                        .put("role", "POWER_UNIT")
                        .toString();

        HttpResponse<String> assignmentResponse =
                workflowRequest(
                        "POST",
                        movementPath + "/equipment",
                        assignmentRequest
                );

        JsonNode assignment =
                expectJson(assignmentResponse, 201);

        UUID assignmentId = UUID.fromString(
                assignment.get("id").asText()
        );

        assertEquals(
                movementPath + "/equipment/" + assignmentId,
                assignmentResponse.headers()
                        .firstValue("Location")
                        .orElseThrow()
        );

        assertEquals(
                equipmentId.toString(),
                assignment.get("equipmentId").asText()
        );

        assertEquals(
                1,
                workflowJson(
                        "GET",
                        movementPath + "/equipment",
                        null,
                        200
                ).size()
        );

        // Create and retrieve a loading plan.

        JsonNode plan = workflowJson(
                "POST",
                movementPath + "/loading-plans",
                planRequest,
                201
        );

        UUID planId = UUID.fromString(
                plan.get("id").asText()
        );

        String planPath =
                base + "/loading-plans/" + planId;

        assertEquals(
                movementId.toString(),
                plan.get("movementId").asText()
        );

        assertEquals(
                planId.toString(),
                workflowJson(
                        "GET",
                        planPath,
                        null,
                        200
                ).get("id").asText()
        );

        assertEquals(
                1,
                workflowJson(
                        "GET",
                        movementPath + "/loading-plans",
                        null,
                        200
                ).size()
        );

        // Reject arrangement generation without assigned cargo.

        expectStatus(
                workflowRequest(
                        "POST",
                        planPath + "/arrangement/generate",
                        null
                ),
                400
        );

        // Persistent cargo must not be assignable in sandbox.

        expectStatus(
                workflowRequest(
                        "POST",
                        planPath + "/cargo",
                        objectMapper.createObjectNode()
                                .put(
                                        "cargoId",
                                        persistentCargoId.toString()
                                )
                                .put("quantity", 1)
                                .toString()
                ),
                404
        );

        // Assign sandbox cargo.

        JsonNode cargoLine = workflowJson(
                "POST",
                planPath + "/cargo",
                objectMapper.createObjectNode()
                        .put("cargoId", cargoId.toString())
                        .put("quantity", 2)
                        .toString(),
                201
        );

        UUID cargoLineId = UUID.fromString(
                cargoLine.get("id").asText()
        );

        assertEquals(
                2,
                cargoLine.get("quantity").asInt()
        );

        // Generate a native CHARRON loading arrangement.

        JsonNode arrangement = workflowJson(
                "POST",
                planPath + "/arrangement/generate",
                null,
                200
        );

        assertEquals(
                planId.toString(),
                arrangement.get("loadingPlanId").asText()
        );

        assertEquals(
                "VALID",
                arrangement.get("status").asText()
        );

        assertTrue(
                arrangement.hasNonNull("requestSnapshot")
        );

        assertTrue(
                arrangement.hasNonNull("previewSnapshot")
        );

        // Verify saved arrangement and freshness.

        workflowJson(
                "GET",
                planPath + "/arrangement",
                null,
                200
        );

        workflowJson(
                "GET",
                planPath + "/arrangement/current",
                null,
                200
        );

        // Generate the original historical manifest.

        String manifestsPath = movementPath + "/manifests";

        JsonNode originalManifest = workflowJson(
                "POST",
                manifestsPath,
                null,
                201
        );

        UUID originalManifestId = UUID.fromString(
                originalManifest.get("id").asText()
        );

        String originalManifestPath =
                manifestsPath + "/" + originalManifestId;

        assertEquals(
                movementId.toString(),
                originalManifest.get("movementId").asText()
        );

        assertEquals(
                1,
                originalManifest.get("version").asInt()
        );

        assertEquals(
                2,
                originalManifest.get("cargo")
                        .get(0).get("quantity").asInt()
        );

        assertEquals(
                originalManifest,
                workflowJson(
                        "GET",
                        originalManifestPath,
                        null,
                        200
                )
        );

        assertEquals(
                1,
                workflowJson(
                        "GET",
                        manifestsPath,
                        null,
                        200
                ).size()
        );

        assertEquals(
                "DRAFT",
                workflowJson(
                        "GET",
                        originalManifestPath + "/lifecycle",
                        null,
                        200
                ).get("status").asText()
        );

        assertEquals(
                "CURRENT",
                workflowJson(
                        "GET",
                        originalManifestPath + "/freshness",
                        null,
                        200
                ).get("status").asText()
        );

        // Resolve the authoritative synthetic actor independently.

        UUID syntheticUserId = persistentAdmin.queryForObject("""
                SELECT synthetic_user_id
                FROM public.sandbox_sessions
                WHERE id = ?
                """,
                UUID.class,
                sessionId
        );

        assertNotNull(syntheticUserId);

        // Supply an unrelated actor to confirm that the
        // controller ignores caller-supplied actor identities.

        String transitionRequest = objectMapper.createObjectNode()
                .put("actorId", UUID.randomUUID().toString())
                .put("remarks", "Sandbox manifest validation")
                .toString();

        JsonNode reviewedManifest = workflowJson(
                "POST",
                originalManifestPath + "/review",
                transitionRequest,
                200
        );

        assertEquals(
                "REVIEWED",
                reviewedManifest.get("status").asText()
        );

        assertEquals(
                syntheticUserId.toString(),
                reviewedManifest.get("events")
                        .get(0).get("actorId").asText()
        );

        JsonNode issuedManifest = workflowJson(
                "POST",
                originalManifestPath + "/issue",
                transitionRequest,
                200
        );

        assertEquals(
                "ISSUED",
                issuedManifest.get("status").asText()
        );

        assertEquals(
                2,
                issuedManifest.get("events").size()
        );

        for (JsonNode event : issuedManifest.get("events")) {

            assertEquals(
                    syntheticUserId.toString(),
                    event.get("actorId").asText()
            );
        }

        // Dispatch authorization requires quality verification.

        String dispatchAssessmentPath =
                movementPath + "/dispatch-assessment";

        String dispatchAuthorizationPath =
                movementPath + "/dispatch-authorization";

        JsonNode blockedAssessment = workflowJson(
                "GET",
                dispatchAssessmentPath,
                null,
                200
        );

        boolean verificationBlockerFound = false;

        for (JsonNode finding : blockedAssessment.get("findings")) {

            if ("QUALITY_VERIFICATION_REQUIRED".equals(
                    finding.get("code").asText()
            )) {

                assertEquals(
                        "BLOCKER",
                        finding.get("severity").asText()
                );

                verificationBlockerFound = true;
            }
        }

        assertTrue(verificationBlockerFound);

        JsonNode blockedAuthorizationContext = workflowJson(
                "GET",
                dispatchAuthorizationPath + "/context",
                null,
                200
        );

        assertFalse(
                blockedAuthorizationContext
                        .get("eligibleForAuthorization").asBoolean()
        );

        long blockedRevision = blockedAuthorizationContext
                .get("operationalRevision").asLong();

        var authorizationRequest =
                objectMapper.createObjectNode()
                        .put(
                                "expectedManifestId",
                                originalManifestId.toString()
                        )
                        .put(
                                "authorizedBy",
                                UUID.randomUUID().toString()
                        )
                        .put(
                                "expectedOperationalRevision",
                                blockedRevision
                        )
                        .put(
                                "remarks",
                                "Sandbox dispatch authorization"
                        );

        assertEquals(
                "DISPATCH_READINESS_BLOCKED",
                workflowJson(
                        "POST",
                        dispatchAuthorizationPath,
                        authorizationRequest.toString(),
                        409
                ).get("code").asText()
        );

        // Verify the original issued manifest.

        String originalVerificationPath =
                originalManifestPath + "/quality-verifications";

        JsonNode originalVerificationContext = workflowJson(
                "GET",
                originalVerificationPath + "/context",
                null,
                200
        );

        assertEquals(
                "VERIFICATION_REQUIRED",
                originalVerificationContext.get("status").asText()
        );

        assertEquals(
                movementId.toString(),
                originalVerificationContext.get("movementId").asText()
        );

        assertEquals(
                originalManifestId.toString(),
                originalVerificationContext.get("manifestId").asText()
        );

        assertTrue(
                originalVerificationContext.hasNonNull(
                        "operationalRevision"
                )
        );

        long originalRevision =
                originalVerificationContext
                        .get("operationalRevision").asLong();

        assertTrue(originalRevision >= 0);

        assertEquals(
                0,
                workflowJson(
                        "GET",
                        originalVerificationPath,
                        null,
                        200
                ).size()
        );

        var verificationRequest =
                objectMapper.createObjectNode()
                        .put("reviewerId", UUID.randomUUID().toString())
                        .put("expectedOperationalRevision", originalRevision)
                        .put("equipmentAssignmentVerified", true)
                        .put("equipmentInspectionCompleted", true)
                        .put("cargoReconciliationVerified", true)
                        .put("loadingArrangementVerified", true)
                        .put("cargoSecurementVerified", true)
                        .put("documentationVerified", true)
                        .put("remarks", "Sandbox quality inspection");

        // Reject incomplete quality checks.

        verificationRequest.put(
                "cargoSecurementVerified",
                false
        );

        expectStatus(
                workflowRequest(
                        "POST",
                        originalVerificationPath,
                        verificationRequest.toString()
                ),
                400
        );

        verificationRequest.put(
                "cargoSecurementVerified",
                true
        );

        // Reject an incorrect expected operational revision.

        verificationRequest.put(
                "expectedOperationalRevision",
                originalRevision + 1
        );

        JsonNode revisionConflict = workflowJson(
                "POST",
                originalVerificationPath,
                verificationRequest.toString(),
                409
        );

        assertEquals(
                "OPERATIONAL_REVISION_CHANGED",
                revisionConflict.get("code").asText()
        );

        assertEquals(
                0,
                workflowJson(
                        "GET",
                        originalVerificationPath,
                        null,
                        200
                ).size()
        );

        verificationRequest.put(
                "expectedOperationalRevision",
                originalRevision
        );

        String originalVerificationRequest =
                verificationRequest.toString();

        JsonNode originalVerification = workflowJson(
                "POST",
                originalVerificationPath,
                originalVerificationRequest,
                201
        );

        UUID originalVerificationId = UUID.fromString(
                originalVerification.get("id").asText()
        );

        assertEquals(
                syntheticUserId.toString(),
                originalVerification.get("reviewerId").asText()
        );

        assertEquals(
                originalManifestId.toString(),
                originalVerification.get("manifestId").asText()
        );

        for (String check : new String[]{
                "equipmentAssignmentVerified",
                "equipmentInspectionCompleted",
                "cargoReconciliationVerified",
                "loadingArrangementVerified",
                "cargoSecurementVerified",
                "documentationVerified"
        }) {

            assertTrue(
                    originalVerification.get(check).asBoolean(),
                    check
            );
        }

        assertEquals(
                "VERIFIED",
                workflowJson(
                        "GET",
                        originalVerificationPath + "/status",
                        null,
                        200
                ).get("status").asText()
        );

        assertEquals(
                originalVerification,
                workflowJson(
                        "GET",
                        originalVerificationPath,
                        null,
                        200
                ).get(0)
        );

        // Assess dispatch readiness after quality verification.

        JsonNode readyAssessment = workflowJson(
                "GET",
                dispatchAssessmentPath,
                null,
                200
        );

        assertEquals(
                movementId.toString(),
                readyAssessment.get("movementId").asText()
        );

        assertEquals(
                0,
                readyAssessment.get("findings").size()
        );

        JsonNode originalDispatchContext = workflowJson(
                "GET",
                dispatchAuthorizationPath + "/context",
                null,
                200
        );

        assertTrue(
                originalDispatchContext
                        .get("eligibleForAuthorization").asBoolean()
        );

        assertEquals(
                originalManifestId.toString(),
                originalDispatchContext.get("manifestId").asText()
        );

        long originalDispatchRevision = originalDispatchContext
                .get("operationalRevision").asLong();

        assertEquals(
                0,
                workflowJson(
                        "GET",
                        dispatchAuthorizationPath + "/history",
                        null,
                        200
                ).size()
        );

        // Dispatch execution cannot reference a nonexistent authorization.

        var dispatchRequest =
                objectMapper.createObjectNode()
                        .put(
                                "expectedAuthorizationId",
                                UUID.randomUUID().toString()
                        )
                        .put(
                                "expectedOperationalRevision",
                                originalDispatchRevision
                        );

        assertEquals(
                "DISPATCH_AUTHORIZATION_NOT_FOUND",
                workflowJson(
                        "POST",
                        movementPath + "/dispatch",
                        dispatchRequest.toString(),
                        409
                ).get("code").asText()
        );

        // Reject an incorrect operational revision.

        authorizationRequest.put(
                "expectedOperationalRevision",
                originalDispatchRevision + 1
        );

        assertEquals(
                "OPERATIONAL_REVISION_CHANGED",
                workflowJson(
                        "POST",
                        dispatchAuthorizationPath,
                        authorizationRequest.toString(),
                        409
                ).get("code").asText()
        );

        authorizationRequest.put(
                "expectedOperationalRevision",
                originalDispatchRevision
        );

        // Reject authorization against a different manifest.

        authorizationRequest.put(
                "expectedManifestId",
                UUID.randomUUID().toString()
        );

        assertEquals(
                "ISSUED_MANIFEST_CHANGED",
                workflowJson(
                        "POST",
                        dispatchAuthorizationPath,
                        authorizationRequest.toString(),
                        409
                ).get("code").asText()
        );

        authorizationRequest.put(
                "expectedManifestId",
                originalManifestId.toString()
        );

        assertEquals(
                0,
                workflowJson(
                        "GET",
                        dispatchAuthorizationPath + "/history",
                        null,
                        200
                ).size()
        );

        JsonNode originalAuthorization = workflowJson(
                "POST",
                dispatchAuthorizationPath,
                authorizationRequest.toString(),
                201
        );

        UUID originalAuthorizationId = UUID.fromString(
                originalAuthorization.get("id").asText()
        );

        assertEquals(
                syntheticUserId.toString(),
                originalAuthorization.get("authorizedBy").asText()
        );

        assertEquals(
                originalManifestId.toString(),
                originalAuthorization.get("manifestId").asText()
        );

        assertEquals(
                originalDispatchRevision,
                originalAuthorization.get("operationalRevision").asLong()
        );

        // Authorization alone must not dispatch the movement.

        assertEquals(
                "PLANNED",
                workflowJson(
                        "GET",
                        movementPath,
                        null,
                        200
                ).get("status").asText()
        );

        dispatchRequest.put(
                "expectedAuthorizationId",
                originalAuthorizationId.toString()
        );

        String originalDispatchRequest =
                dispatchRequest.toString();

        // Changing cargo quantity invalidates the arrangement.

        JsonNode updatedLine = workflowJson(
                "PUT",
                planPath + "/cargo/" + cargoLineId,
                """
                {"quantity":3}
                """,
                200
        );

        assertEquals(
                3,
                updatedLine.get("quantity").asInt()
        );

        expectStatus(
                workflowRequest(
                        "GET",
                        planPath + "/arrangement/current",
                        null
                ),
                409
        );

        // The issued manifest must now be stale.

        JsonNode staleManifest = workflowJson(
                "GET",
                originalManifestPath + "/freshness",
                null,
                200
        );

        assertEquals(
                "STALE",
                staleManifest.get("status").asText()
        );

        boolean cargoChangeDetected = false;

        for (JsonNode change : staleManifest.get("changes")) {

            if ("CARGO".equals(change.asText())) {
                cargoChangeDetected = true;
            }
        }

        assertTrue(cargoChangeDetected);

        // Freshness does not modify historical manifest content.

        assertEquals(
                originalManifest,
                workflowJson(
                        "GET",
                        originalManifestPath,
                        null,
                        200
                )
        );

        // The stale manifest is no longer eligible for
        // quality verification.

        JsonNode invalidatedVerificationContext = workflowJson(
                "GET",
                originalVerificationPath + "/context",
                null,
                200
        );

        assertEquals(
                "NOT_ELIGIBLE",
                invalidatedVerificationContext.get("status").asText()
        );

        long changedRevision = invalidatedVerificationContext
                .get("operationalRevision").asLong();

        assertTrue(changedRevision > originalRevision);

        // Reject the previously accepted revision.

        assertEquals(
                "OPERATIONAL_REVISION_CHANGED",
                workflowJson(
                        "POST",
                        originalVerificationPath,
                        originalVerificationRequest,
                        409
                ).get("code").asText()
        );

        // A current revision cannot make a stale manifest eligible.

        verificationRequest.put(
                "expectedOperationalRevision",
                changedRevision
        );

        assertEquals(
                "MANIFEST_FRESHNESS_CONFLICT",
                workflowJson(
                        "POST",
                        originalVerificationPath,
                        verificationRequest.toString(),
                        409
                ).get("code").asText()
        );

        // Preserve the original immutable verification record.

        JsonNode historicalVerification = workflowJson(
                "GET",
                originalVerificationPath,
                null,
                200
        );

        assertEquals(1, historicalVerification.size());

        assertEquals(
                originalVerification,
                historicalVerification.get(0)
        );

        // Operational changes invalidate dispatch authorization.

        JsonNode invalidatedDispatchContext = workflowJson(
                "GET",
                dispatchAuthorizationPath + "/context",
                null,
                200
        );

        assertFalse(
                invalidatedDispatchContext
                        .get("eligibleForAuthorization").asBoolean()
        );

        long invalidatedDispatchRevision =
                invalidatedDispatchContext
                        .get("operationalRevision").asLong();

        assertTrue(
                invalidatedDispatchRevision > originalDispatchRevision
        );

        // Reject execution using the original reviewed revision.

        assertEquals(
                "OPERATIONAL_REVISION_CHANGED",
                workflowJson(
                        "POST",
                        movementPath + "/dispatch",
                        originalDispatchRequest,
                        409
                ).get("code").asText()
        );

        // A new revision cannot make an old authorization current.

        dispatchRequest.put(
                "expectedOperationalRevision",
                invalidatedDispatchRevision
        );

        assertEquals(
                "DISPATCH_AUTHORIZATION_STALE",
                workflowJson(
                        "POST",
                        movementPath + "/dispatch",
                        dispatchRequest.toString(),
                        409
                ).get("code").asText()
        );

        assertEquals(
                "PLANNED",
                workflowJson(
                        "GET",
                        movementPath,
                        null,
                        200
                ).get("status").asText()
        );

        // Regeneration restores freshness.

        JsonNode regenerated = workflowJson(
                "POST",
                planPath + "/arrangement/generate",
                null,
                200
        );

        assertEquals(
                "VALID",
                regenerated.get("status").asText()
        );

        workflowJson(
                "GET",
                planPath + "/arrangement/current",
                null,
                200
        );

        // Regenerating an arrangement does not refresh
        // an immutable historical manifest.

        assertEquals(
                "STALE",
                workflowJson(
                        "GET",
                        originalManifestPath + "/freshness",
                        null,
                        200
                ).get("status").asText()
        );

        JsonNode replacementManifest = workflowJson(
                "POST",
                manifestsPath,
                null,
                201
        );

        UUID replacementManifestId = UUID.fromString(
                replacementManifest.get("id").asText()
        );

        assertNotEquals(
                originalManifestId,
                replacementManifestId
        );

        String replacementManifestPath =
                manifestsPath + "/" + replacementManifestId;

        assertEquals(
                2,
                replacementManifest.get("version").asInt()
        );

        assertEquals(
                3,
                replacementManifest.get("cargo")
                        .get(0).get("quantity").asInt()
        );

        assertEquals(
                "CURRENT",
                workflowJson(
                        "GET",
                        replacementManifestPath + "/freshness",
                        null,
                        200
                ).get("status").asText()
        );

        // Issuing a draft without review must be rejected.

        expectStatus(
                workflowRequest(
                        "POST",
                        replacementManifestPath + "/issue",
                        transitionRequest
                ),
                409
        );

        assertEquals(
                "REVIEWED",
                workflowJson(
                        "POST",
                        replacementManifestPath + "/review",
                        transitionRequest,
                        200
                ).get("status").asText()
        );

        assertEquals(
                "ISSUED",
                workflowJson(
                        "POST",
                        replacementManifestPath + "/issue",
                        transitionRequest,
                        200
                ).get("status").asText()
        );

        JsonNode supersededLifecycle = workflowJson(
                "GET",
                originalManifestPath + "/lifecycle",
                null,
                200
        );

        assertEquals(
                "SUPERSEDED",
                supersededLifecycle.get("status").asText()
        );

        assertEquals(
                3,
                supersededLifecycle.get("events").size()
        );

        for (JsonNode event : supersededLifecycle.get("events")) {

            assertEquals(
                    syntheticUserId.toString(),
                    event.get("actorId").asText()
            );
        }

        assertEquals(
                originalManifest,
                workflowJson(
                        "GET",
                        originalManifestPath,
                        null,
                        200
                )
        );

        assertEquals(
                2,
                workflowJson(
                        "GET",
                        manifestsPath,
                        null,
                        200
                ).size()
        );

        // Verify the replacement manifest independently.

        String replacementVerificationPath =
                replacementManifestPath + "/quality-verifications";

        JsonNode replacementVerificationContext = workflowJson(
                "GET",
                replacementVerificationPath + "/context",
                null,
                200
        );

        assertEquals(
                "VERIFICATION_REQUIRED",
                replacementVerificationContext.get("status").asText()
        );

        long replacementRevision =
                replacementVerificationContext
                        .get("operationalRevision").asLong();

        assertTrue(replacementRevision >= changedRevision);

        verificationRequest.put(
                "expectedOperationalRevision",
                replacementRevision
        );

        JsonNode replacementVerification = workflowJson(
                "POST",
                replacementVerificationPath,
                verificationRequest.toString(),
                201
        );

        UUID replacementVerificationId = UUID.fromString(
                replacementVerification.get("id").asText()
        );

        assertNotEquals(
                originalVerificationId,
                replacementVerificationId
        );

        assertEquals(
                syntheticUserId.toString(),
                replacementVerification.get("reviewerId").asText()
        );

        assertEquals(
                replacementManifestId.toString(),
                replacementVerification.get("manifestId").asText()
        );

        assertEquals(
                "VERIFIED",
                workflowJson(
                        "GET",
                        replacementVerificationPath + "/status",
                        null,
                        200
                ).get("status").asText()
        );

        assertEquals(
                "NOT_ELIGIBLE",
                workflowJson(
                        "GET",
                        originalVerificationPath + "/status",
                        null,
                        200
                ).get("status").asText()
        );

        assertEquals(
                originalVerification,
                workflowJson(
                        "GET",
                        originalVerificationPath,
                        null,
                        200
                ).get(0)
        );

        // Change an operational equipment specification
        // without modifying manifest content or cargo capacity.

        workflowJson(
                "PUT",
                equipmentPath + "/specifications",
                """
                {
                    "lengthMm": 8000,
                    "widthMm": 2500,
                    "heightMm": 3600,
                    "weightSpecificationsPresent": true,
                    "emptyWeightGrams": 8000000,
                    "grossWeightRatingGrams": 16000000,
                    "ratedPayloadCapacityGrams": 8000000
                }
                """,
                200
        );

        // The manifest and loading arrangement remain current.

        assertEquals(
                "CURRENT",
                workflowJson(
                        "GET",
                        replacementManifestPath + "/freshness",
                        null,
                        200
                ).get("status").asText()
        );

        workflowJson(
                "GET",
                planPath + "/arrangement/current",
                null,
                200
        );

        assertEquals(
                replacementManifest,
                workflowJson(
                        "GET",
                        replacementManifestPath,
                        null,
                        200
                )
        );

        // Operational revision tracking is broader than
        // manifest content freshness.

        JsonNode reverificationContext = workflowJson(
                "GET",
                replacementVerificationPath + "/context",
                null,
                200
        );

        assertEquals(
                "REVERIFICATION_REQUIRED",
                reverificationContext.get("status").asText()
        );

        long reverificationRevision =
                reverificationContext
                        .get("operationalRevision").asLong();

        assertTrue(
                reverificationRevision > replacementRevision
        );

        assertEquals(
                "REVERIFICATION_REQUIRED",
                workflowJson(
                        "GET",
                        replacementVerificationPath + "/status",
                        null,
                        200
                ).get("status").asText()
        );

        // Dispatch readiness must be blocked until reverification.

        JsonNode reverificationDispatchContext = workflowJson(
                "GET",
                dispatchAuthorizationPath + "/context",
                null,
                200
        );

        assertFalse(
                reverificationDispatchContext
                        .get("eligibleForAuthorization").asBoolean()
        );

        boolean reverificationBlockerFound = false;

        for (JsonNode finding :
                reverificationDispatchContext
                        .get("assessment").get("findings")) {

            if ("QUALITY_VERIFICATION_REQUIRED".equals(
                    finding.get("code").asText()
            )) {

                assertEquals(
                        "BLOCKER",
                        finding.get("severity").asText()
                );

                reverificationBlockerFound = true;
            }
        }

        assertTrue(reverificationBlockerFound);

        // A current manifest does not bypass revision enforcement.

        verificationRequest.put(
                "expectedOperationalRevision",
                replacementRevision
        );

        assertEquals(
                "OPERATIONAL_REVISION_CHANGED",
                workflowJson(
                        "POST",
                        replacementVerificationPath,
                        verificationRequest.toString(),
                        409
                ).get("code").asText()
        );

        JsonNode previousVerificationHistory = workflowJson(
                "GET",
                replacementVerificationPath,
                null,
                200
        );

        assertEquals(1, previousVerificationHistory.size());

        assertEquals(
                replacementVerification,
                previousVerificationHistory.get(0)
        );

        // Complete reverification against the new revision.

        verificationRequest.put(
                "expectedOperationalRevision",
                reverificationRevision
        );

        JsonNode repeatedVerification = workflowJson(
                "POST",
                replacementVerificationPath,
                verificationRequest.toString(),
                201
        );

        UUID repeatedVerificationId = UUID.fromString(
                repeatedVerification.get("id").asText()
        );

        assertNotEquals(
                replacementVerificationId,
                repeatedVerificationId
        );

        assertEquals(
                syntheticUserId.toString(),
                repeatedVerification.get("reviewerId").asText()
        );

        assertEquals(
                replacementManifestId.toString(),
                repeatedVerification.get("manifestId").asText()
        );

        assertEquals(
                "VERIFIED",
                workflowJson(
                        "GET",
                        replacementVerificationPath + "/status",
                        null,
                        200
                ).get("status").asText()
        );

        // Both historical verification records must be retained.

        JsonNode repeatedVerificationHistory = workflowJson(
                "GET",
                replacementVerificationPath,
                null,
                200
        );

        assertEquals(2, repeatedVerificationHistory.size());

        boolean previousVerificationPreserved = false;
        boolean repeatedVerificationPreserved = false;

        for (JsonNode record : repeatedVerificationHistory) {

            if (record.equals(replacementVerification)) {
                previousVerificationPreserved = true;
            }

            if (record.equals(repeatedVerification)) {
                repeatedVerificationPreserved = true;
            }
        }

        assertTrue(previousVerificationPreserved);
        assertTrue(repeatedVerificationPreserved);

        // No additional manifest version was required.

        assertEquals(
                2,
                workflowJson(
                        "GET",
                        manifestsPath,
                        null,
                        200
                ).size()
        );

        // Authorize the replacement verified manifest.

        JsonNode replacementDispatchContext = workflowJson(
                "GET",
                dispatchAuthorizationPath + "/context",
                null,
                200
        );

        assertTrue(
                replacementDispatchContext
                        .get("eligibleForAuthorization").asBoolean()
        );

        assertEquals(
                replacementManifestId.toString(),
                replacementDispatchContext.get("manifestId").asText()
        );

        long replacementDispatchRevision =
                replacementDispatchContext
                        .get("operationalRevision").asLong();

        assertTrue(
                replacementDispatchRevision > originalDispatchRevision
        );

        // Superseded manifest authorization cannot be reused.

        dispatchRequest.put(
                "expectedOperationalRevision",
                replacementDispatchRevision
        );

        assertEquals(
                "DISPATCH_AUTHORIZATION_STALE",
                workflowJson(
                        "POST",
                        movementPath + "/dispatch",
                        dispatchRequest.toString(),
                        409
                ).get("code").asText()
        );

        authorizationRequest.put(
                "expectedManifestId",
                replacementManifestId.toString()
        );

        authorizationRequest.put(
                "expectedOperationalRevision",
                replacementDispatchRevision
        );

        JsonNode replacementAuthorization = workflowJson(
                "POST",
                dispatchAuthorizationPath,
                authorizationRequest.toString(),
                201
        );

        UUID replacementAuthorizationId = UUID.fromString(
                replacementAuthorization.get("id").asText()
        );

        assertNotEquals(
                originalAuthorizationId,
                replacementAuthorizationId
        );

        assertEquals(
                syntheticUserId.toString(),
                replacementAuthorization.get("authorizedBy").asText()
        );

        assertEquals(
                replacementManifestId.toString(),
                replacementAuthorization.get("manifestId").asText()
        );

        // Execute against the explicitly selected authorization.

        dispatchRequest.put(
                "expectedAuthorizationId",
                replacementAuthorizationId.toString()
        );

        JsonNode dispatchedMovement = workflowJson(
                "POST",
                movementPath + "/dispatch",
                dispatchRequest.toString(),
                200
        );

        assertEquals(
                "DISPATCHED",
                dispatchedMovement.get("status").asText()
        );

        assertEquals(
                "IN_TRANSIT",
                workflowJson(
                        "POST",
                        movementPath + "/start",
                        null,
                        200
                ).get("status").asText()
        );

        assertEquals(
                "COMPLETED",
                workflowJson(
                        "POST",
                        movementPath + "/complete",
                        null,
                        200
                ).get("status").asText()
        );

        assertEquals(
                "COMPLETED",
                workflowJson(
                        "GET",
                        movementPath,
                        null,
                        200
                ).get("status").asText()
        );

        // Completed movements must no longer be dispatch eligible.

        assertFalse(
                workflowJson(
                        "GET",
                        dispatchAuthorizationPath + "/context",
                        null,
                        200
                ).get("eligibleForAuthorization").asBoolean()
        );

        // Preserve both historical authorizations.

        JsonNode authorizationHistory = workflowJson(
                "GET",
                dispatchAuthorizationPath + "/history",
                null,
                200
        );

        assertEquals(2, authorizationHistory.size());

        boolean originalAuthorizationPreserved = false;
        boolean replacementAuthorizationPreserved = false;

        for (JsonNode record : authorizationHistory) {

            if (record.equals(originalAuthorization)) {
                originalAuthorizationPreserved = true;
            }

            if (record.equals(replacementAuthorization)) {
                replacementAuthorizationPreserved = true;
            }
        }

        assertTrue(originalAuthorizationPreserved);
        assertTrue(replacementAuthorizationPreserved);

        // Verify physical authorization ownership.

        for (UUID authorizationId : new UUID[]{
                originalAuthorizationId,
                replacementAuthorizationId
        }) {

            assertEquals(
                    syntheticOrganizationId,
                    sandboxAdmin.queryForObject("""
                            SELECT organization_id
                            FROM public.movement_dispatch_authorizations
                            WHERE id = ?
                            """,
                            UUID.class,
                            authorizationId
                    )
            );

            assertEquals(
                    syntheticUserId,
                    sandboxAdmin.queryForObject("""
                            SELECT authorized_by
                            FROM public.movement_dispatch_authorizations
                            WHERE id = ?
                            """,
                            UUID.class,
                            authorizationId
                    )
            );

            assertEquals(
                    0,
                    persistentAdmin.queryForObject("""
                            SELECT COUNT(*)::INTEGER
                            FROM public.movement_dispatch_authorizations
                            WHERE id = ?
                            """,
                            Integer.class,
                            authorizationId
                    )
            );
        }

        assertEquals(
                "COMPLETED",
                sandboxAdmin.queryForObject("""
                        SELECT status
                        FROM public.movements
                        WHERE id = ?
                        """,
                        String.class,
                        movementId
                )
        );

        // Verify physical verification ownership and actor identity.

        for (UUID verificationId : new UUID[]{
                originalVerificationId,
                replacementVerificationId,
                repeatedVerificationId
        }) {

            assertEquals(
                    syntheticOrganizationId,
                    sandboxAdmin.queryForObject("""
                            SELECT organization_id
                            FROM public.movement_quality_verifications
                            WHERE id = ?
                            """,
                            UUID.class,
                            verificationId
                    )
            );

            assertEquals(
                    syntheticUserId,
                    sandboxAdmin.queryForObject("""
                            SELECT reviewer_id
                            FROM public.movement_quality_verifications
                            WHERE id = ?
                            """,
                            UUID.class,
                            verificationId
                    )
            );

            assertEquals(
                    0,
                    persistentAdmin.queryForObject("""
                            SELECT COUNT(*)::INTEGER
                            FROM public.movement_quality_verifications
                            WHERE id = ?
                            """,
                            Integer.class,
                            verificationId
                    )
            );
        }

        // Verify physical manifest isolation.

        for (UUID manifestId : new UUID[]{
                originalManifestId,
                replacementManifestId
        }) {

            assertEquals(
                    syntheticOrganizationId,
                    sandboxAdmin.queryForObject("""
                            SELECT organization_id
                            FROM public.movement_manifests
                            WHERE id = ?
                            """,
                            UUID.class,
                            manifestId
                    )
            );

            assertEquals(
                    0,
                    persistentAdmin.queryForObject("""
                            SELECT COUNT(*)::INTEGER
                            FROM public.movement_manifests
                            WHERE id = ?
                            """,
                            Integer.class,
                            manifestId
                    )
            );
        }

        // Verify physical ownership independently of the API.

        assertEquals(
                syntheticOrganizationId,
                sandboxAdmin.queryForObject("""
                        SELECT organization_id
                        FROM public.movements
                        WHERE id = ?
                        """,
                        UUID.class,
                        movementId
                )
        );

        assertEquals(
                syntheticOrganizationId,
                sandboxAdmin.queryForObject("""
                        SELECT organization_id
                        FROM public.loading_plans
                        WHERE id = ?
                        """,
                        UUID.class,
                        planId
                )
        );

        assertCargoOwnership(
                sandboxAdmin,
                cargoId,
                syntheticOrganizationId
        );

        assertEquals(
                0,
                countCargo(sandboxAdmin, persistentCargoId)
        );

        assertEquals(
                0,
                countCargo(persistentAdmin, cargoId)
        );

        // Verify persistent routes cannot access sandbox records.

        expectStatus(
                workflowRequest(
                        "GET",
                        persistentBase + "/movements/" + movementId,
                        null
                ),
                404
        );

        expectStatus(
                workflowRequest(
                        "GET",
                        persistentBase + "/loading-plans/" + planId,
                        null
                ),
                404
        );

        // Verify cross-user isolation.

        expectStatus(
                send(
                        clientB,
                        fixtureB,
                        "GET",
                        planPath + "/arrangement",
                        null,
                        null
                ),
                403
        );

        expectStatus(
                send(
                        clientB,
                        fixtureB,
                        "GET",
                        originalManifestPath + "/freshness",
                        null,
                        null
                ),
                403
        );

        expectStatus(
                workflowRequest(
                        "GET",
                        persistentBase + "/movements/"
                                + movementId + "/manifests/"
                                + originalManifestId,
                        null
                ),
                404
        );

        expectStatus(
                send(
                        clientB,
                        fixtureB,
                        "GET",
                        replacementVerificationPath + "/context",
                        null,
                        null
                ),
                403
        );

        expectStatus(
                workflowRequest(
                        "GET",
                        persistentBase + "/movements/"
                                + movementId + "/manifests/"
                                + replacementManifestId
                                + "/quality-verifications",
                        null
                ),
                404
        );

        expectStatus(
                send(
                        clientB,
                        fixtureB,
                        "GET",
                        dispatchAuthorizationPath + "/history",
                        null,
                        null
                ),
                403
        );

        expectStatus(
                workflowRequest(
                        "GET",
                        persistentBase + "/movements/"
                                + movementId
                                + "/dispatch-authorization/history",
                        null
                ),
                404
        );

        // Exercise protected lifecycle cleanup.

        expectStatus(
                workflowRequest(
                        "DELETE",
                        workspacePath(sessionId),
                        null
                ),
                204
        );

        assertSessionStatus(sessionId, "TERMINATED");

        assertSessionStatus(sessionId, "TERMINATED");

        // Verify removal of every populated operational table.

        String[] tables = {
                "cargo",
                "equipment",
                "equipment_specifications",
                "equipment_capabilities",
                "equipment_cargo_spaces",
                "movements",
                "movement_equipment_assignments",
                "loading_plans",
                "loading_plan_cargo",
                "loading_plan_arrangements",
                "movement_manifests",
                "manifest_lifecycle_events",
                "movement_quality_verifications",
                "movement_dispatch_authorizations"
        };

        for (String table : tables) {

            assertEquals(
                    0,
                    sandboxAdmin.queryForObject(
                            "SELECT COUNT(*)::INTEGER FROM public."
                                    + table
                                    + " WHERE organization_id = ?",
                            Integer.class,
                            syntheticOrganizationId
                    ),
                    "Residual sandbox records: " + table
            );

            assertEquals(
                    0,
                    persistentAdmin.queryForObject(
                            "SELECT COUNT(*)::INTEGER FROM public."
                                    + table
                                    + " WHERE organization_id = ?",
                            Integer.class,
                            syntheticOrganizationId
                    ),
                    "Persistent contamination: " + table
            );
        }

        assertWorkspaceRemoved(
                sessionId,
                syntheticOrganizationId
        );

        assertCargoOwnership(
                persistentAdmin,
                persistentCargoId,
                organizationId
        );
    }

    // ========================================================
    // Shipment operational integration
    // ========================================================

    @Test
    void shipmentOperationsRemainAuthorizedIsolatedAndRemovable()
            throws Exception {

        UUID sessionId = createWorkspace();

        UUID syntheticOrganizationId =
                findSyntheticOrganization(sessionId);

        String sandboxPath =
                workspacePath(sessionId)
                        + "/operations/shipments";

        String persistentPath =
                "/api/organizations/"
                        + organizationId
                        + "/shipments";

        // Establish independent operational references.

        UUID persistentOrigin = createShipmentLocation(
                persistentAdmin,
                organizationId
        );

        UUID persistentDestination = createShipmentLocation(
                persistentAdmin,
                organizationId
        );

        UUID sandboxOrigin = createShipmentLocation(
                sandboxAdmin,
                syntheticOrganizationId
        );

        UUID sandboxDestination = createShipmentLocation(
                sandboxAdmin,
                syntheticOrganizationId
        );

        UUID persistentCargo = registerCargo(
                clientA,
                fixtureA,
                csrfA,
                "/api/organizations/"
                        + organizationId + "/cargo",
                "Persistent Shipment Cargo"
        );

        UUID sandboxCargo = registerCargo(
                clientA,
                fixtureA,
                csrfA,
                sandboxCargoPath(sessionId),
                "Sandbox Shipment Cargo"
        );

        String persistentDemand = shipmentDemandJson(
                "PERSISTENT-SHIP-001",
                persistentOrigin,
                persistentDestination,
                persistentCargo,
                10
        );

        String sandboxDemand = shipmentDemandJson(
                "SANDBOX-SHIP-001",
                sandboxOrigin,
                sandboxDestination,
                sandboxCargo,
                25
        );

        // Shipment creation requires authentication,
        // workspace authorization and CSRF protection.

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "POST",
                        sandboxPath,
                        null,
                        sandboxDemand
                ),
                403
        );

        expectStatus(
                send(
                        clientB,
                        fixtureB,
                        "POST",
                        sandboxPath,
                        csrfB,
                        sandboxDemand
                ),
                403
        );

        assertEquals(
                0,
                workflowJson(
                        "GET",
                        sandboxPath,
                        null,
                        200
                ).size()
        );

        // Create persistent and sandbox transportation demand.

        JsonNode persistentShipment = workflowJson(
                "POST",
                persistentPath,
                persistentDemand,
                201
        );

        UUID persistentShipmentId = UUID.fromString(
                persistentShipment.get("id").asText()
        );

        JsonNode sandboxShipment = workflowJson(
                "POST",
                sandboxPath,
                sandboxDemand,
                201
        );

        UUID sandboxShipmentId = UUID.fromString(
                sandboxShipment.get("id").asText()
        );

        String resourcePath =
                sandboxPath + "/" + sandboxShipmentId;

        assertEquals(
                "PENDING",
                sandboxShipment.get("status").asText()
        );

        long originalRevision =
                sandboxShipment.get("demandRevision").asLong();

        assertEquals(1L, originalRevision);

        String originalLineId = sandboxShipment
                .get("cargo").get(0).get("id").asText();

        assertEquals(
                25,
                sandboxShipment.get("cargo")
                        .get(0).get("quantity").asInt()
        );

        // Verify actual database ownership.

        assertEquals(
                organizationId,
                persistentAdmin.queryForObject("""
                        SELECT organization_id
                        FROM public.shipments
                        WHERE id = ?
                        """,
                        UUID.class,
                        persistentShipmentId
                )
        );

        assertEquals(
                syntheticOrganizationId,
                sandboxAdmin.queryForObject("""
                        SELECT organization_id
                        FROM public.shipments
                        WHERE id = ?
                        """,
                        UUID.class,
                        sandboxShipmentId
                )
        );

        for (SyntheticDataset.Table table : java.util.List.of(
                SyntheticDataset.Table.SHIPMENTS,
                SyntheticDataset.Table.SHIPMENT_CARGO
        )) {

            assertEquals(
                    1,
                    countSyntheticRows(
                            sandboxAdmin,
                            table,
                            syntheticOrganizationId
                    )
            );

            assertEquals(
                    0,
                    countSyntheticRows(
                            persistentAdmin,
                            table,
                            syntheticOrganizationId
                    )
            );

            assertEquals(
                    1,
                    countSyntheticRows(
                            persistentAdmin,
                            table,
                            organizationId
                    )
            );

            assertEquals(
                    0,
                    countSyntheticRows(
                            sandboxAdmin,
                            table,
                            organizationId
                    )
            );
        }

        // Verify retrieval, filtering and pagination.

        assertEquals(
                sandboxShipment,
                workflowJson(
                        "GET",
                        resourcePath,
                        null,
                        200
                )
        );

        assertEquals(
                1,
                workflowJson(
                        "GET",
                        sandboxPath
                                + "?status=PENDING&limit=1&offset=0",
                        null,
                        200
                ).size()
        );

        assertEquals(
                0,
                workflowJson(
                        "GET",
                        sandboxPath + "?limit=1&offset=1",
                        null,
                        200
                ).size()
        );

        expectStatus(
                workflowRequest(
                        "GET",
                        sandboxPath + "?limit=101",
                        null
                ),
                400
        );

        // Physical isolation must also hold at the HTTP boundary.

        expectStatus(
                workflowRequest(
                        "GET",
                        persistentPath + "/" + sandboxShipmentId,
                        null
                ),
                404
        );

        expectStatus(
                workflowRequest(
                        "GET",
                        sandboxPath + "/" + persistentShipmentId,
                        null
                ),
                404
        );

        expectStatus(
                workflowRequest(
                        "GET",
                        "/api/organizations/"
                                + syntheticOrganizationId
                                + "/shipments",
                        null
                ),
                403
        );

        expectStatus(
                send(
                        clientB,
                        fixtureB,
                        "GET",
                        resourcePath,
                        null,
                        null
                ),
                403
        );

        // A persistent cargo type is unavailable in sandbox.

        JsonNode invalidResource = workflowJson(
                "POST",
                sandboxPath,
                shipmentDemandJson(
                        "INVALID-RESOURCE",
                        sandboxOrigin,
                        sandboxDestination,
                        persistentCargo,
                        5
                ),
                400
        );

        assertEquals(
                "INVALID_SHIPMENT_RESOURCE",
                invalidResource.get("code").asText()
        );

        // Duplicate shipment references must be rejected.

        assertEquals(
                "SHIPMENT_DATA_CONFLICT",
                workflowJson(
                        "POST",
                        sandboxPath,
                        sandboxDemand,
                        409
                ).get("code").asText()
        );

        // Modify cargo quantity without replacing its identity.

        String revisedDemand = shipmentDemandJson(
                "SANDBOX-SHIP-001",
                sandboxOrigin,
                sandboxDestination,
                sandboxCargo,
                50
        );

        String modification = """
                {
                    "expectedDemandRevision": %d,
                    "demand": %s
                }
                """.formatted(
                        originalRevision,
                        revisedDemand
                );

        JsonNode modified = workflowJson(
                "PUT",
                resourcePath,
                modification,
                200
        );

        assertEquals(
                originalRevision + 1,
                modified.get("demandRevision").asLong()
        );

        assertEquals(
                originalLineId,
                modified.get("cargo")
                        .get(0).get("id").asText()
        );

        assertEquals(
                50,
                modified.get("cargo")
                        .get(0).get("quantity").asInt()
        );

        // Stale requests require a refreshed shipment.

        JsonNode revisionConflict = workflowJson(
                "PUT",
                resourcePath,
                modification,
                409
        );

        assertEquals(
                "SHIPMENT_DEMAND_REVISION_CHANGED",
                revisionConflict.get("code").asText()
        );

        assertTrue(
                revisionConflict.get("refreshRequired").asBoolean()
        );

        assertFalse(
                revisionConflict.get("retryable").asBoolean()
        );

        assertEquals(
                modified,
                workflowJson(
                        "GET",
                        resourcePath,
                        null,
                        200
                )
        );

        // Pending shipment demand is exposed to spatial analytics.

        assertEquals(
                1L,
                workflowJson(
                        "GET",
                        spatialDemandPath(sessionId, 7),
                        null,
                        200
                ).get("totalShipments").asLong()
        );

        long modifiedRevision =
                modified.get("demandRevision").asLong();

        String cancellation = objectMapper.createObjectNode()
                .put("expectedDemandRevision", modifiedRevision)
                .toString();

        JsonNode cancelled = workflowJson(
                "POST",
                resourcePath + "/cancel",
                cancellation,
                200
        );

        assertEquals(
                "CANCELLED",
                cancelled.get("status").asText()
        );

        assertEquals(
                modifiedRevision + 1,
                cancelled.get("demandRevision").asLong()
        );

        assertEquals(
                modified.get("cargo"),
                cancelled.get("cargo")
        );

        assertEquals(
                0,
                workflowJson(
                        "GET",
                        sandboxPath + "?status=PENDING",
                        null,
                        200
                ).size()
        );

        assertEquals(
                1,
                workflowJson(
                        "GET",
                        sandboxPath + "?status=CANCELLED",
                        null,
                        200
                ).size()
        );

        assertEquals(
                0L,
                workflowJson(
                        "GET",
                        spatialDemandPath(sessionId, 7),
                        null,
                        200
                ).get("totalShipments").asLong()
        );

        // Cancellation preserves historical shipment demand.

        long cancelledRevision =
                cancelled.get("demandRevision").asLong();

        String invalidModification = """
                {
                    "expectedDemandRevision": %d,
                    "demand": %s
                }
                """.formatted(
                        cancelledRevision,
                        revisedDemand
                );

        assertEquals(
                "SHIPMENT_LIFECYCLE_CONFLICT",
                workflowJson(
                        "PUT",
                        resourcePath,
                        invalidModification,
                        409
                ).get("code").asText()
        );

        assertEquals(
                cancelled,
                workflowJson(
                        "GET",
                        resourcePath,
                        null,
                        200
                )
        );

        // Grant the second user read-only access to the
        // persistent organization.

        assertEquals(
                1,
                persistentAdmin.update("""
                        INSERT INTO public.organization_memberships (
                            id,
                            organization_id,
                            user_id,
                            role,
                            status,
                            joined_at,
                            updated_at
                        )
                        VALUES (
                            ?, ?, ?, 'VIEWER', 'ACTIVE',
                            CURRENT_TIMESTAMP,
                            CURRENT_TIMESTAMP
                        )
                        """,
                        UUID.randomUUID(),
                        organizationId,
                        userB
                )
        );

        assertEquals(
                persistentShipment,
                expectJson(
                        send(
                                clientB,
                                fixtureB,
                                "GET",
                                persistentPath
                                        + "/" + persistentShipmentId,
                                null,
                                null
                        ),
                        200
                )
        );

        expectStatus(
                send(
                        clientB,
                        fixtureB,
                        "POST",
                        persistentPath,
                        csrfB,
                        persistentDemand
                ),
                403
        );

        String viewerModification = """
                {
                    "expectedDemandRevision": %d,
                    "demand": %s
                }
                """.formatted(
                        persistentShipment
                                .get("demandRevision").asLong(),
                        persistentDemand
                );

        expectStatus(
                send(
                        clientB,
                        fixtureB,
                        "PUT",
                        persistentPath
                                + "/" + persistentShipmentId,
                        csrfB,
                        viewerModification
                ),
                403
        );

        expectStatus(
                send(
                        clientB,
                        fixtureB,
                        "POST",
                        persistentPath
                                + "/" + persistentShipmentId
                                + "/cancel",
                        csrfB,
                        objectMapper.createObjectNode()
                                .put(
                                        "expectedDemandRevision",
                                        persistentShipment
                                                .get("demandRevision")
                                                .asLong()
                                )
                                .toString()
                ),
                403
        );

        // Persistent viewer access must not grant sandbox access.

        expectStatus(
                send(
                        clientB,
                        fixtureB,
                        "GET",
                        resourcePath,
                        null,
                        null
                ),
                403
        );

        // Exercise real sandbox termination and cleanup.

        expectStatus(
                workflowRequest(
                        "DELETE",
                        workspacePath(sessionId),
                        null
                ),
                204
        );

        assertSessionStatus(
                sessionId,
                "TERMINATED"
        );

        expectStatus(
                workflowRequest(
                        "GET",
                        resourcePath,
                        null
                ),
                403
        );

        assertSessionStatus(
                sessionId,
                "TERMINATED"
        );

        assertSyntheticPopulationCounts(
                sandboxAdmin,
                syntheticOrganizationId,
                false
        );

        assertWorkspaceRemoved(
                sessionId,
                syntheticOrganizationId
        );

        // Persistent shipment remains unchanged.

        assertEquals(
                persistentShipment,
                workflowJson(
                        "GET",
                        persistentPath + "/" + persistentShipmentId,
                        null,
                        200
                )
        );
    }

    private UUID createShipmentLocation(
            JdbcTemplate jdbc,
            UUID organizationId
    ) {

        UUID id = UUID.randomUUID();

        assertEquals(
                1,
                jdbc.update("""
                        INSERT INTO public.operational_locations (
                            id,
                            organization_id,
                            name,
                            location_type,
                            country_code,
                            latitude,
                            longitude,
                            coordinate_source
                        )
                        VALUES (
                            ?, ?, ?,
                            'WAREHOUSE',
                            'US',
                            39.7392,
                            -104.9903,
                            'SYNTHETIC'
                        )
                        """,
                        id,
                        organizationId,
                        "Shipment Test Location " + id
                )
        );

        return id;
    }

    private String shipmentDemandJson(
            String reference,
            UUID originId,
            UUID destinationId,
            UUID cargoId,
            int quantity
    ) {

        return """
                {
                    "reference": "%s",
                    "originLocationId": "%s",
                    "destinationLocationId": "%s",
                    "availableForPickupAt": "2027-01-04T08:00:00Z",
                    "deliveryWindowStart": "2027-01-05T08:00:00Z",
                    "deliveryWindowEnd": "2027-01-05T17:00:00Z",
                    "cargo": [
                        {
                            "cargoId": "%s",
                            "quantity": %d
                        }
                    ]
                }
                """.formatted(
                        reference,
                        originId,
                        destinationId,
                        cargoId,
                        quantity
                );
    }

    // ========================================================
    // Synthetic logistics population
    // ========================================================

    @Test
    void syntheticPopulationIsAuthorizedIsolatedAndRemovable()
            throws Exception {

        installSyntheticGeographicFixtures();

        UUID sessionId = createWorkspace();

        UUID syntheticOrganizationId =
                findSyntheticOrganization(sessionId);

        String path = syntheticPopulationPath(sessionId);

        assertSyntheticPopulationCounts(
                sandboxAdmin,
                syntheticOrganizationId,
                false
        );

        int sharedReferences = countGeographicReferences();

        // Another authenticated user cannot populate this workspace.

        expectStatus(
                send(
                        clientB,
                        fixtureB,
                        "POST",
                        path,
                        csrfB,
                        null
                ),
                403
        );

        // Population requires CSRF protection.

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "POST",
                        path,
                        null,
                        null
                ),
                403
        );

        assertSyntheticPopulationCounts(
                sandboxAdmin,
                syntheticOrganizationId,
                false
        );

        // Populate through the real protected HTTP endpoint.

        long startedAt = System.nanoTime();

        JsonNode populated = workflowJson(
                "POST",
                path,
                null,
                201
        );

        long elapsedMilliseconds =
                (System.nanoTime() - startedAt) / 1_000_000;

        assertEquals(
                "colorado-distribution-v1",
                populated.get("dataset").asText()
        );

        assertEquals(
                "POPULATED",
                populated.get("status").asText()
        );

        assertEquals(
                13943,
                populated.get("totalRecords").asInt()
        );

        assertEquals(
                103,
                populated.get("operationalLocations").asInt()
        );

        assertEquals(
                20,
                populated.get("equipment").asInt()
        );

        assertEquals(
                50,
                populated.get("cargoCatalogEntries").asInt()
        );

        assertEquals(
                5000,
                populated.get("shipments").asInt()
        );

        assertEquals(
                8735,
                populated.get("shipmentCargoLines").asInt()
        );

        assertSyntheticPopulationCounts(
                sandboxAdmin,
                syntheticOrganizationId,
                true
        );

        assertSyntheticPopulationCounts(
                persistentAdmin,
                syntheticOrganizationId,
                false
        );

        assertSyntheticCargoCharacteristics(
                syntheticOrganizationId
        );

        // Existing application endpoints must expose loaded data.

        assertEquals(
                50,
                readCargoList(
                        clientA,
                        fixtureA,
                        sandboxCargoPath(sessionId)
                ).size()
        );

        assertEquals(
                20,
                workflowJson(
                        "GET",
                        workspacePath(sessionId)
                                + "/operations/equipment",
                        null,
                        200
                ).size()
        );

        // Verify shipment relationships independently.

        assertEquals(
                8735,
                sandboxAdmin.queryForObject("""
                        SELECT COUNT(*)::INTEGER
                        FROM public.shipment_cargo sc
                        JOIN public.shipments s
                          ON s.id = sc.shipment_id
                         AND s.organization_id = sc.organization_id
                        JOIN public.cargo c
                          ON c.id = sc.cargo_id
                         AND c.organization_id = sc.organization_id
                        WHERE sc.organization_id = ?
                        """,
                        Integer.class,
                        syntheticOrganizationId
                )
        );

        assertEquals(
                5000,
                sandboxAdmin.queryForObject("""
                        SELECT COUNT(*)::INTEGER
                        FROM public.shipments s
                        JOIN public.operational_locations origin
                          ON origin.id = s.origin_location_id
                         AND origin.organization_id = s.organization_id
                        JOIN public.operational_locations destination
                          ON destination.id = s.destination_location_id
                         AND destination.organization_id = s.organization_id
                        WHERE s.organization_id = ?
                        """,
                        Integer.class,
                        syntheticOrganizationId
                )
        );

        // Duplicate population must not modify existing records.

        expectStatus(
                workflowRequest("POST", path, null),
                409
        );

        assertSyntheticPopulationCounts(
                sandboxAdmin,
                syntheticOrganizationId,
                true
        );

        assertEquals(
                sharedReferences,
                countGeographicReferences()
        );

        System.out.println(
                "Synthetic population: 13943 records in "
                        + elapsedMilliseconds + " ms"
        );

        // Terminate through the real sandbox lifecycle.

        expectStatus(
                workflowRequest(
                        "DELETE",
                        workspacePath(sessionId),
                        null
                ),
                204
        );

        assertSessionStatus(sessionId, "TERMINATED");

        assertSyntheticPopulationCounts(
                sandboxAdmin,
                syntheticOrganizationId,
                false
        );

        assertWorkspaceRemoved(
                sessionId,
                syntheticOrganizationId
        );

        assertEquals(
                sharedReferences,
                countGeographicReferences(),
                "Shared geographic references must survive termination"
        );
    }

    @Test
    void syntheticPopulationRejectsNonemptyWorkspace()
            throws Exception {

        UUID sessionId = createWorkspace();

        UUID syntheticOrganizationId =
                findSyntheticOrganization(sessionId);

        UUID existingCargoId = registerCargo(
                clientA,
                fixtureA,
                csrfA,
                sandboxCargoPath(sessionId),
                "Existing User Cargo"
        );

        expectStatus(
                workflowRequest(
                        "POST",
                        syntheticPopulationPath(sessionId),
                        null
                ),
                409
        );

        assertCargoOwnership(
                sandboxAdmin,
                existingCargoId,
                syntheticOrganizationId
        );

        for (SyntheticDataset.Table table
                : SyntheticDataset.Table.values()) {

            int expected =
                    table == SyntheticDataset.Table.CARGO
                            ? 1
                            : 0;

            assertEquals(
                    expected,
                    countSyntheticRows(
                            sandboxAdmin,
                            table,
                            syntheticOrganizationId
                    ),
                    table.tableName()
            );
        }
    }

    @Test
    void concurrentSyntheticPopulationSucceedsExactlyOnce()
            throws Exception {

        installSyntheticGeographicFixtures();

        UUID sessionId = createWorkspace();

        UUID syntheticOrganizationId =
                findSyntheticOrganization(sessionId);

        String path = syntheticPopulationPath(sessionId);

        var executor =
                java.util.concurrent.Executors
                        .newFixedThreadPool(2);

        var start =
                new java.util.concurrent.CountDownLatch(1);

        var ready =
                new java.util.concurrent.CountDownLatch(2);

        try {

            java.util.concurrent.Callable<Integer> request =
                    () -> {

                        ready.countDown();

                        if (!start.await(
                                5,
                                java.util.concurrent.TimeUnit.SECONDS
                        )) {
                            throw new IllegalStateException(
                                    "Population start timed out"
                            );
                        }

                        return workflowRequest(
                                "POST",
                                path,
                                null
                        ).statusCode();
                    };

            var first = executor.submit(request);
            var second = executor.submit(request);

            assertTrue(
                    ready.await(
                            5,
                            java.util.concurrent.TimeUnit.SECONDS
                    )
            );

            start.countDown();

            var statuses = java.util.List.of(
                    first.get(
                            30,
                            java.util.concurrent.TimeUnit.SECONDS
                    ),
                    second.get(
                            30,
                            java.util.concurrent.TimeUnit.SECONDS
                    )
            );

            assertEquals(
                    1L,
                    statuses.stream()
                            .filter(status -> status == 201)
                            .count(),
                    statuses.toString()
            );

            assertEquals(
                    1L,
                    statuses.stream()
                            .filter(status -> status == 409)
                            .count(),
                    statuses.toString()
            );

            assertSyntheticPopulationCounts(
                    sandboxAdmin,
                    syntheticOrganizationId,
                    true
            );

            assertSyntheticPopulationCounts(
                    persistentAdmin,
                    syntheticOrganizationId,
                    false
            );

        } finally {

            start.countDown();

            executor.shutdownNow();

            assertTrue(
                    executor.awaitTermination(
                            30,
                            java.util.concurrent.TimeUnit.SECONDS
                    )
            );
        }
    }

    @Test
    void populatedSyntheticWorkspacesRemainIndependent()
            throws Exception {

        installSyntheticGeographicFixtures();

        UUID sessionA = createWorkspace();

        UUID organizationA =
                findSyntheticOrganization(sessionA);

        JsonNode workspaceB = expectJson(
                send(
                        clientB,
                        fixtureB,
                        "POST",
                        WORKSPACES,
                        csrfB,
                        null
                ),
                200
        );

        UUID sessionB = UUID.fromString(
                workspaceB.get("sessionId").asText()
        );

        UUID organizationB =
                sandboxAdmin.queryForObject("""
                        SELECT synthetic_organization_id
                        FROM public.sandbox_workspaces
                        WHERE session_id = ?
                        """,
                        UUID.class,
                        sessionB
                );

        assertNotNull(organizationB);

        assertNotEquals(sessionA, sessionB);
        assertNotEquals(organizationA, organizationB);

        long storageBefore = syntheticTableStorageBytes();

        expectStatus(
                workflowRequest(
                        "POST",
                        syntheticPopulationPath(sessionA),
                        null
                ),
                201
        );

        long storageAfterFirst =
                syntheticTableStorageBytes();

        expectStatus(
                send(
                        clientB,
                        fixtureB,
                        "POST",
                        syntheticPopulationPath(sessionB),
                        csrfB,
                        null
                ),
                201
        );

        long storageAfterSecond =
                syntheticTableStorageBytes();

        assertSyntheticPopulationCounts(
                sandboxAdmin,
                organizationA,
                true
        );

        assertSyntheticPopulationCounts(
                sandboxAdmin,
                organizationB,
                true
        );

        assertSyntheticPopulationCounts(
                persistentAdmin,
                organizationA,
                false
        );

        assertSyntheticPopulationCounts(
                persistentAdmin,
                organizationB,
                false
        );

        // Verify that each workspace has independent identifiers.

        for (SyntheticDataset.Table table
                : SyntheticDataset.Table.values()) {

            String identifier =
                    table == SyntheticDataset.Table
                            .EQUIPMENT_SPECIFICATIONS
                            ? "equipment_id"
                            : "id";

            String sql =
                    "SELECT " + identifier
                            + " FROM public."
                            + table.tableName()
                            + " WHERE organization_id = ?";

            var identifiersA =
                    new java.util.HashSet<>(
                            sandboxAdmin.queryForList(
                                    sql,
                                    UUID.class,
                                    organizationA
                            )
                    );

            var identifiersB =
                    new java.util.HashSet<>(
                            sandboxAdmin.queryForList(
                                    sql,
                                    UUID.class,
                                    organizationB
                            )
                    );

            assertEquals(
                    table.expectedCount(),
                    identifiersA.size()
            );

            assertEquals(
                    table.expectedCount(),
                    identifiersB.size()
            );

            assertTrue(
                    java.util.Collections.disjoint(
                            identifiersA,
                            identifiersB
                    ),
                    table.tableName()
            );
        }

        // Existing cargo endpoints must expose only owned records.

        JsonNode cargoA = readCargoList(
                clientA,
                fixtureA,
                sandboxCargoPath(sessionA)
        );

        JsonNode cargoB = readCargoList(
                clientB,
                fixtureB,
                sandboxCargoPath(sessionB)
        );

        assertEquals(50, cargoA.size());
        assertEquals(50, cargoB.size());

        var cargoIdentifiersA =
                new java.util.HashSet<String>();

        for (JsonNode cargo : cargoA) {
            cargoIdentifiersA.add(
                    cargo.get("id").asText()
            );
        }

        for (JsonNode cargo : cargoB) {
            assertFalse(
                    cargoIdentifiersA.contains(
                            cargo.get("id").asText()
                    )
            );
        }

        expectStatus(
                send(
                        clientB,
                        fixtureB,
                        "GET",
                        sandboxCargoPath(sessionA),
                        null,
                        null
                ),
                403
        );

        // Terminating A must leave B completely intact.

        expectStatus(
                workflowRequest(
                        "DELETE",
                        workspacePath(sessionA),
                        null
                ),
                204
        );

        assertSessionStatus(sessionA, "TERMINATED");
        assertSessionStatus(sessionB, "ACTIVE");

        assertSyntheticPopulationCounts(
                sandboxAdmin,
                organizationA,
                false
        );

        assertSyntheticPopulationCounts(
                sandboxAdmin,
                organizationB,
                true
        );

        assertWorkspaceRemoved(
                sessionA,
                organizationA
        );

        System.out.println(
                "Synthetic table storage before population: "
                        + storageBefore + " bytes"
        );

        System.out.println(
                "Synthetic table storage after first workspace: "
                        + storageAfterFirst + " bytes"
        );

        System.out.println(
                "Synthetic table storage after second workspace: "
                        + storageAfterSecond + " bytes"
        );

        System.out.println(
                "First workspace physical storage growth: "
                        + (storageAfterFirst - storageBefore)
                        + " bytes"
        );

        System.out.println(
                "Second workspace physical storage growth: "
                        + (storageAfterSecond - storageAfterFirst)
                        + " bytes"
        );
    }

    @Test
    void syntheticPopulationRollsBackAfterLateInsertionFailure()
            throws Exception {

        installSyntheticGeographicFixtures();

        UUID sessionId = createWorkspace();

        UUID syntheticOrganizationId =
                findSyntheticOrganization(sessionId);

        int sharedReferences = countGeographicReferences();

        assertSyntheticPopulationCounts(
                sandboxAdmin,
                syntheticOrganizationId,
                false
        );

        // Restrict fault injection to the isolated test database.

        assertEquals(
                "charron_test_sandbox",
                sandboxAdmin.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        String constraint =
                "test_reject_synthetic_"
                        + UUID.randomUUID()
                        .toString()
                        .replace("-", "");

        // Reject shipment cargo only for this test organization.
        // NOT VALID avoids scanning unrelated existing records.

        sandboxAdmin.execute(
                "ALTER TABLE public.shipment_cargo "
                        + "ADD CONSTRAINT " + constraint
                        + " CHECK (organization_id <> '"
                        + syntheticOrganizationId
                        + "'::uuid) NOT VALID"
        );

        try {

            expectStatus(
                    workflowRequest(
                            "POST",
                            syntheticPopulationPath(sessionId),
                            null
                    ),
                    500
            );

            // All preceding table insertions must roll back.

            assertSyntheticPopulationCounts(
                    sandboxAdmin,
                    syntheticOrganizationId,
                    false
            );

            assertSyntheticPopulationCounts(
                    persistentAdmin,
                    syntheticOrganizationId,
                    false
            );

            assertEquals(
                    sharedReferences,
                    countGeographicReferences()
            );

            assertSessionStatus(sessionId, "ACTIVE");

        } finally {

            sandboxAdmin.execute(
                    "ALTER TABLE public.shipment_cargo "
                            + "DROP CONSTRAINT "
                            + constraint
            );
        }

        // A subsequent valid population must succeed.

        expectStatus(
                workflowRequest(
                        "POST",
                        syntheticPopulationPath(sessionId),
                        null
                ),
                201
        );

        assertSyntheticPopulationCounts(
                sandboxAdmin,
                syntheticOrganizationId,
                true
        );
    }

    // ========================================================
    // Spatial demand intelligence
    // ========================================================

    @Test
    void emptySandboxReturnsEmptySpatialDemand()
            throws Exception {

        UUID sessionId = createWorkspace();

        JsonNode snapshot = workflowJson(
                "GET",
                spatialDemandPath(sessionId, 7),
                null,
                200
        );

        assertEquals(0L, snapshot.get("totalShipments").asLong());
        assertEquals(0, snapshot.get("totalLocations").asInt());
        assertEquals(0, snapshot.get("activeDestinations").asInt());

        assertTrue(snapshot.get("locations").isEmpty());
        assertTrue(snapshot.get("cells").isEmpty());
    }

    @Test
    void populatedSandboxReturnsSpatialDemandAtMultipleResolutions()
            throws Exception {

        installSyntheticGeographicFixtures();

        UUID sessionId = createWorkspace();

        workflowJson(
                "POST",
                syntheticPopulationPath(sessionId),
                null,
                201
        );

        int previousCellCount = 0;

        for (int resolution : new int[]{3, 5, 7, 9}) {

            JsonNode snapshot = workflowJson(
                    "GET",
                    spatialDemandPath(sessionId, resolution),
                    null,
                    200
            );

            assertEquals(
                    resolution,
                    snapshot.get("resolution").asInt()
            );

            assertEquals(
                    5000L,
                    snapshot.get("totalShipments").asLong()
            );

            assertEquals(
                    103,
                    snapshot.get("totalLocations").asInt()
            );

            assertEquals(
                    103,
                    snapshot.get("locations").size()
            );

            long locationTotal = 0;
            long outboundTotal = 0;

            int activeDestinations = 0;
            int activeOrigins = 0;
            int distributionCenters = 0;

            for (JsonNode location : snapshot.get("locations")) {

                long count =
                        location.get("shipmentCount").asLong();

                locationTotal += count;

                JsonNode outboundNode =
                        location.get("outboundShipmentCount");

                assertNotNull(outboundNode);
                assertTrue(outboundNode.isIntegralNumber());

                long outboundCount = outboundNode.asLong();

                assertTrue(outboundCount >= 0);

                outboundTotal += outboundCount;

                if (outboundCount > 0) {
                    activeOrigins++;
                }

                if (count > 0) {
                    activeDestinations++;
                }

                if ("DISTRIBUTION_CENTER".equals(
                        location.get("locationType").asText())) {

                    distributionCenters++;

                    assertTrue(outboundCount > 0);
                    assertEquals(0L, count);

                } else {

                    assertEquals(0L, outboundCount);
                }
            }

            assertEquals(5000L, locationTotal);
            assertEquals(5000L, outboundTotal);

            assertEquals(locationTotal, outboundTotal);

            assertEquals(3, distributionCenters);
            assertEquals(3, activeOrigins);

            assertEquals(
                    activeDestinations,
                    snapshot.get("activeDestinations").asInt()
            );

            long cellTotal = 0;
            int cellDestinationTotal = 0;

            for (JsonNode cell : snapshot.get("cells")) {

                assertEquals(
                        resolution,
                        cell.get("resolution").asInt()
                );

                assertTrue(
                        cell.get("shipmentCount").asLong() > 0
                );

                assertTrue(
                        cell.get("boundary").size() >= 3
                );

                cellTotal +=
                        cell.get("shipmentCount").asLong();

                cellDestinationTotal +=
                        cell.get("destinationCount").asInt();
            }

            assertEquals(5000L, cellTotal);

            assertEquals(
                    activeDestinations,
                    cellDestinationTotal
            );

            int cellCount = snapshot.get("cells").size();

            assertTrue(cellCount > 0);

            assertTrue(
                    cellCount >= previousCellCount,
                    "Finer resolution should not reduce occupied cells "
                            + "for the demonstration dataset"
            );

            previousCellCount = cellCount;
        }

        // Persistent mode must not expose sandbox demand.

        JsonNode persistent = workflowJson(
                "GET",
                persistentSpatialDemandPath(organizationId, 7),
                null,
                200
        );

        assertEquals(
                0L,
                persistent.get("totalShipments").asLong()
        );

        assertEquals(
                0,
                persistent.get("totalLocations").asInt()
        );
    }

    @Test
    void anotherUserCannotReadSandboxSpatialDemand()
            throws Exception {

        UUID sessionId = createWorkspace();

        expectStatus(
                send(
                        clientB,
                        fixtureB,
                        "GET",
                        spatialDemandPath(sessionId, 7),
                        null,
                        null
                ),
                403
        );
    }

    @Test
    void unauthorizedUserCannotReadOrganizationSpatialDemand()
            throws Exception {

        expectStatus(
                send(
                        clientB,
                        fixtureB,
                        "GET",
                        persistentSpatialDemandPath(
                                organizationId,
                                7
                        ),
                        null,
                        null
                ),
                403
        );
    }

    @Test
    void invalidSpatialDemandParametersAreRejected()
            throws Exception {

        UUID sessionId = createWorkspace();

        for (int resolution : new int[]{-1, 16}) {

            expectStatus(
                    workflowRequest(
                            "GET",
                            spatialDemandPath(
                                    sessionId,
                                    resolution
                            ),
                            null
                    ),
                    400
            );
        }

        String invalidWindow =
                workspacePath(sessionId)
                        + "/operations/spatial-demand"
                        + "?windowStart=2027-04-04T00:00:00Z"
                        + "&windowEnd=2027-01-04T00:00:00Z"
                        + "&resolution=7";

        expectStatus(
                workflowRequest(
                        "GET",
                        invalidWindow,
                        null
                ),
                400
        );
    }

    @Test
    void unauthenticatedSpatialDemandAccessIsRejected()
            throws Exception {

        UUID sessionId = createWorkspace();

        try (HttpClient anonymous = createHttpClient()) {

            var anonymousFixture =
                    new AuthenticatedHttpTestFixture(
                            anonymous,
                            port
                    );

            expectStatus(
                    send(
                            anonymous,
                            anonymousFixture,
                            "GET",
                            spatialDemandPath(sessionId, 7),
                            null,
                            null
                    ),
                    401
            );

            expectStatus(
                    send(
                            anonymous,
                            anonymousFixture,
                            "GET",
                            persistentSpatialDemandPath(
                                    organizationId,
                                    7
                            ),
                            null,
                            null
                    ),
                    401
            );
        }
    }

    @Test
    void persistentSpatialDemandRemainsIsolatedFromSandbox()
            throws Exception {

        UUID originId = UUID.randomUUID();
        UUID destinationId = UUID.randomUUID();

        assertEquals(
                1,
                persistentAdmin.update("""
                        INSERT INTO public.operational_locations (
                            id,
                            organization_id,
                            name,
                            location_type,
                            country_code,
                            latitude,
                            longitude,
                            coordinate_source
                        )
                        VALUES (
                            ?, ?, 'Persistent Distribution Center',
                            'DISTRIBUTION_CENTER', 'US',
                            39.7392, -104.9903, 'SYNTHETIC'
                        )
                        """,
                        originId,
                        organizationId
                )
        );

        assertEquals(
                1,
                persistentAdmin.update("""
                        INSERT INTO public.operational_locations (
                            id,
                            organization_id,
                            name,
                            location_type,
                            country_code,
                            latitude,
                            longitude,
                            coordinate_source
                        )
                        VALUES (
                            ?, ?, 'Persistent Customer',
                            'CUSTOMER_SITE', 'US',
                            38.8339, -104.8214, 'SYNTHETIC'
                        )
                        """,
                        destinationId,
                        organizationId
                )
        );

        for (int index = 0; index < 3; index++) {

            UUID shipmentId = UUID.randomUUID();

            assertEquals(
                    1,
                    persistentAdmin.update("""
                            INSERT INTO public.shipments (
                                id,
                                organization_id,
                                reference,
                                origin_location_id,
                                destination_location_id,
                                available_for_pickup_at,
                                delivery_window_start,
                                delivery_window_end,
                                status
                            )
                            VALUES (
                                ?, ?, ?, ?, ?,
                                TIMESTAMPTZ '2027-01-10 08:00:00+00',
                                TIMESTAMPTZ '2027-01-10 12:00:00+00',
                                TIMESTAMPTZ '2027-01-10 18:00:00+00',
                                'PENDING'
                            )
                            """,
                            shipmentId,
                            organizationId,
                            "SPATIAL-" + shipmentId,
                            originId,
                            destinationId
                    )
            );
        }

        JsonNode persistent = workflowJson(
                "GET",
                persistentSpatialDemandPath(
                        organizationId,
                        7
                ),
                null,
                200
        );

        assertEquals(
                3L,
                persistent.get("totalShipments").asLong()
        );

        assertEquals(
                2,
                persistent.get("totalLocations").asInt()
        );

        assertEquals(
                1,
                persistent.get("activeDestinations").asInt()
        );

        assertEquals(
                1,
                persistent.get("cells").size()
        );

        assertEquals(
                3L,
                persistent.get("cells")
                        .get(0)
                        .get("shipmentCount")
                        .asLong()
        );

        boolean destinationFound = false;
        boolean originFound = false;

        long inboundTotal = 0;
        long outboundTotal = 0;

        for (JsonNode location : persistent.get("locations")) {

            String id = location.get("locationId").asText();

            JsonNode outboundNode =
                    location.get("outboundShipmentCount");

            assertNotNull(outboundNode);
            assertTrue(outboundNode.isIntegralNumber());

            long outboundCount = outboundNode.asLong();

            assertTrue(outboundCount >= 0);

            inboundTotal +=
                    location.get("shipmentCount").asLong();

            outboundTotal += outboundCount;

            if (destinationId.toString().equals(id)) {

                destinationFound = true;

                assertEquals(0L, outboundCount);

                assertEquals(
                        3L,
                        location.get("shipmentCount").asLong()
                );
            }

            if (originId.toString().equals(id)) {

                originFound = true;

                assertEquals(3L, outboundCount);

                assertEquals(
                        0L,
                        location.get("shipmentCount").asLong()
                );
            }
        }

        assertTrue(destinationFound);
        assertTrue(originFound);

        assertEquals(3L, inboundTotal);
        assertEquals(3L, outboundTotal);

        assertEquals(inboundTotal, outboundTotal);

        UUID sessionId = createWorkspace();

        JsonNode sandbox = workflowJson(
                "GET",
                spatialDemandPath(sessionId, 7),
                null,
                200
        );

        assertEquals(
                0L,
                sandbox.get("totalShipments").asLong()
        );

        assertEquals(
                0,
                sandbox.get("totalLocations").asInt()
        );

        assertTrue(sandbox.get("cells").isEmpty());
        assertTrue(sandbox.get("locations").isEmpty());
    }

    private String spatialDemandPath(
            UUID sessionId,
            int resolution
    ) {

        return workspacePath(sessionId)
                + "/operations/spatial-demand"
                + spatialDemandQuery(resolution);
    }

    private String persistentSpatialDemandPath(
            UUID organizationId,
            int resolution
    ) {

        return "/api/organizations/"
                + organizationId
                + "/operations/spatial-demand"
                + spatialDemandQuery(resolution);
    }

    private String spatialDemandQuery(int resolution) {

        return "?windowStart=2027-01-04T00:00:00Z"
                + "&windowEnd=2027-04-04T00:00:00Z"
                + "&resolution=" + resolution;
    }

    private long syntheticTableStorageBytes() {

        long total = 0;

        for (SyntheticDataset.Table table
                : SyntheticDataset.Table.values()) {

            Long size = sandboxAdmin.queryForObject(
                    """
                    SELECT pg_total_relation_size(
                        CAST(? AS regclass)
                    )
                    """,
                    Long.class,
                    "public." + table.tableName()
            );

            assertNotNull(size);

            total += size;
        }

        return total;
    }

    private String syntheticPopulationPath(UUID sessionId) {

        return workspacePath(sessionId)
                + "/operations/synthetic-data";
    }

    private int countSyntheticRows(
            JdbcTemplate jdbc,
            SyntheticDataset.Table table,
            UUID organizationId
    ) {

        return jdbc.queryForObject(
                "SELECT COUNT(*)::INTEGER FROM public."
                        + table.tableName()
                        + " WHERE organization_id = ?",
                Integer.class,
                organizationId
        );
    }

    private void assertSyntheticPopulationCounts(
            JdbcTemplate jdbc,
            UUID organizationId,
            boolean populated
    ) {

        for (SyntheticDataset.Table table
                : SyntheticDataset.Table.values()) {

            assertEquals(
                    populated ? table.expectedCount() : 0,
                    countSyntheticRows(
                            jdbc,
                            table,
                            organizationId
                    ),
                    table.tableName()
            );
        }
    }

    private void assertSyntheticCargoCharacteristics(
            UUID organizationId
    ) {

        var table = SyntheticDataset.Table.CARGO;

        var expectedRows = SyntheticDataset.load()
                .rows(table);

        var persistedRows = sandboxAdmin.queryForList("""
                SELECT reference,
                       packaging_type,
                       packaging_enclosed,
                       packaging_palletized,
                       stackable,
                       max_supported_weight_grams,
                       floor_placement_required,
                       orientation_policy
                FROM public.cargo
                WHERE organization_id = ?
                ORDER BY reference
                """,
                organizationId
        );

        assertEquals(
                expectedRows.size(),
                persistedRows.size()
        );

        var persistedByReference =
                new java.util.HashMap<
                        String,
                        java.util.Map<String, Object>
                >();

        for (var row : persistedRows) {

            String reference =
                    (String) row.get("reference");

            assertNull(
                    persistedByReference.put(reference, row),
                    "Duplicate persisted cargo: " + reference
            );
        }

        var handlingColumns = java.util.List.of(
                "packaging_type",
                "packaging_enclosed",
                "packaging_palletized",
                "stackable",
                "max_supported_weight_grams",
                "floor_placement_required",
                "orientation_policy"
        );

        for (var expected : expectedRows) {

            String reference = expected.get(
                    table.columns().indexOf("reference")
            );

            var persisted =
                    persistedByReference.get(reference);

            assertNotNull(
                    persisted,
                    "Missing persisted cargo: " + reference
            );

            for (String column : handlingColumns) {

                int index = table.columns().indexOf(column);

                assertTrue(index >= 0, column);

                String value = expected.get(index);

                Object expectedValue;

                if (value.isEmpty()) {

                    expectedValue = null;

                } else {

                    expectedValue = switch (column) {

                        case "packaging_enclosed",
                             "packaging_palletized",
                             "stackable",
                             "floor_placement_required" -> {

                            assertTrue(
                                    value.equals("true")
                                            || value.equals("false"),
                                    column + ": " + value
                            );

                            yield Boolean.valueOf(value);
                        }

                        case "max_supported_weight_grams" ->
                                Long.valueOf(value);

                        default -> value;
                    };
                }

                assertTrue(
                        persisted.containsKey(column),
                        "Missing persisted column: " + column
                );

                assertEquals(
                        expectedValue,
                        persisted.get(column),
                        reference + ": " + column
                );
            }
        }

        System.out.println(
                "Verified 50 synthetic cargo records "
                        + "and 350 persisted handling attributes"
        );
    }

    private int countGeographicReferences() {

        return sandboxAdmin.queryForObject("""
                SELECT COUNT(*)::INTEGER
                FROM public.geographic_reference_locations
                """,
                Integer.class
        );
    }

    private void installSyntheticGeographicFixtures() {

        SyntheticDataset dataset =
                SyntheticDataset.load();

        for (var row : dataset.rows(
                SyntheticDataset.Table.OPERATIONAL_LOCATIONS
        )) {

            UUID referenceId =
                    UUID.fromString(row.get(1));

            int inserted = sandboxAdmin.update("""
                    INSERT INTO public.geographic_reference_locations (
                        id,
                        name,
                        country_code,
                        state_province,
                        latitude,
                        longitude,
                        source_system,
                        source_reference
                    )
                    VALUES (?, ?, 'US', 'CO', ?, ?, ?, ?)
                    ON CONFLICT (id) DO NOTHING
                    """,
                    referenceId,
                    "Synthetic geographic test fixture",
                    Double.valueOf(row.get(8)),
                    Double.valueOf(row.get(9)),
                    "SYNTHETIC_TEST",
                    referenceId.toString()
            );

            if (inserted == 1) {

                syntheticGeographicFixtures.add(
                        referenceId
                );
            }
        }
    }

    private void removeSyntheticGeographicFixtures() {

        for (UUID referenceId : syntheticGeographicFixtures) {

            sandboxAdmin.update("""
                    DELETE FROM public.geographic_reference_locations
                    WHERE id = ?
                      AND source_system = 'SYNTHETIC_TEST'
                    """,
                    referenceId
            );
        }

        syntheticGeographicFixtures.clear();
    }

    // ========================================================
    // Operational location management
    // ========================================================

    @Test
    void operationalLocationManagementRemainsAuthorizedIsolatedAndRemovable()
            throws Exception {

        UUID sessionId = createWorkspace();

        UUID syntheticOrganizationId =
                findSyntheticOrganization(sessionId);

        String persistentPath =
                "/api/organizations/"
                        + organizationId
                        + "/locations";

        String sandboxPath =
                workspacePath(sessionId)
                        + "/operations/locations";

        String persistentRequest = """
                {
                    "name": "Persistent Distribution Center",
                    "locationType": "DISTRIBUTION_CENTER",
                    "streetAddress": "100 Example Street",
                    "streetAddressLine2": "Building A",
                    "city": "Denver",
                    "stateProvince": "CO",
                    "postalCode": "80201",
                    "countryCode": "US",
                    "latitude": 39.7392,
                    "longitude": -104.9903
                }
                """;

        String sandboxRequest = """
                {
                    "name": "Sandbox Staging Area",
                    "locationType": "STAGING_AREA",
                    "countryCode": "US",
                    "latitude": 38.8339,
                    "longitude": -104.8214
                }
                """;

        // Verify that both organizations begin without locations.

        assertTrue(
                workflowJson(
                        "GET", persistentPath, null, 200
                ).isEmpty()
        );

        assertTrue(
                workflowJson(
                        "GET", sandboxPath, null, 200
                ).isEmpty()
        );

        // Registration requires CSRF protection in both modes.

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "POST",
                        persistentPath,
                        null,
                        persistentRequest
                ),
                403
        );

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "POST",
                        sandboxPath,
                        null,
                        sandboxRequest
                ),
                403
        );

        // Missing coordinates must not become zero coordinates.

        String incompleteRequest = """
                {
                    "name": "Incomplete Location",
                    "locationType": "WAREHOUSE",
                    "countryCode": "US",
                    "latitude": 39.7392
                }
                """;

        assertEquals(
                "INVALID_LOCATION_REQUEST",
                workflowJson(
                        "POST",
                        persistentPath,
                        incompleteRequest,
                        400
                ).get("code").asText()
        );

        String invalidRequest = """
                {
                    "name": "Invalid Location",
                    "locationType": "WAREHOUSE",
                    "countryCode": "US",
                    "latitude": 91.0,
                    "longitude": -104.9903
                }
                """;

        assertEquals(
                "INVALID_LOCATION_REQUEST",
                workflowJson(
                        "POST",
                        sandboxPath,
                        invalidRequest,
                        400
                ).get("code").asText()
        );

        assertEquals(
                0,
                countManagedLocations(
                        persistentAdmin,
                        organizationId
                )
        );

        assertEquals(
                0,
                countManagedLocations(
                        sandboxAdmin,
                        syntheticOrganizationId
                )
        );

        // Register persistent and sandbox locations through
        // their actual authenticated HTTP endpoints.

        JsonNode persistentLocation = workflowJson(
                "POST",
                persistentPath,
                persistentRequest,
                201
        );

        JsonNode sandboxLocation = workflowJson(
                "POST",
                sandboxPath,
                sandboxRequest,
                201
        );

        UUID persistentLocationId = UUID.fromString(
                persistentLocation.get("id").asText()
        );

        UUID sandboxLocationId = UUID.fromString(
                sandboxLocation.get("id").asText()
        );

        assertNotEquals(
                persistentLocationId,
                sandboxLocationId
        );

        assertEquals(
                "Persistent Distribution Center",
                persistentLocation.get("name").asText()
        );

        assertEquals(
                "DISTRIBUTION_CENTER",
                persistentLocation.get("locationType").asText()
        );

        assertEquals(
                "100 Example Street",
                persistentLocation.get("streetAddress").asText()
        );

        assertEquals(
                "Building A",
                persistentLocation.get("streetAddressLine2").asText()
        );

        assertEquals(
                "80201",
                persistentLocation.get("postalCode").asText()
        );

        assertEquals(
                "STAGING_AREA",
                sandboxLocation.get("locationType").asText()
        );

        for (String field : new String[]{
                "streetAddress",
                "streetAddressLine2",
                "city",
                "stateProvince",
                "postalCode"
        }) {

            assertTrue(
                    sandboxLocation.get(field).isNull(),
                    field
            );
        }

        for (JsonNode location : java.util.List.of(
                persistentLocation,
                sandboxLocation
        )) {

            assertEquals(
                    "USER_PROVIDED",
                    location.get("coordinateSource").asText()
            );

            assertEquals(
                    "US",
                    location.get("countryCode").asText()
            );

            assertTrue(
                    location.get("geographicReferenceId").isNull()
            );

            assertTrue(location.hasNonNull("createdAt"));
            assertTrue(location.hasNonNull("updatedAt"));

            assertFalse(location.has("organizationId"));
        }

        assertEquals(
                39.7392,
                persistentLocation.get("latitude").asDouble()
        );

        assertEquals(
                -104.9903,
                persistentLocation.get("longitude").asDouble()
        );

        assertEquals(
                38.8339,
                sandboxLocation.get("latitude").asDouble()
        );

        assertEquals(
                -104.8214,
                sandboxLocation.get("longitude").asDouble()
        );

        // Independently verify physical database ownership.

        assertManagedLocationOwnership(
                persistentAdmin,
                persistentLocationId,
                organizationId
        );

        assertManagedLocationOwnership(
                sandboxAdmin,
                sandboxLocationId,
                syntheticOrganizationId
        );

        assertEquals(
                0,
                countManagedLocation(
                        persistentAdmin,
                        sandboxLocationId
                )
        );

        assertEquals(
                0,
                countManagedLocation(
                        sandboxAdmin,
                        persistentLocationId
                )
        );

        String persistentResource =
                persistentPath + "/" + persistentLocationId;

        String sandboxResource =
                sandboxPath + "/" + sandboxLocationId;

        // Verify individual retrieval and pagination.

        assertEquals(
                persistentLocation,
                workflowJson(
                        "GET", persistentResource, null, 200
                )
        );

        assertEquals(
                sandboxLocation,
                workflowJson(
                        "GET", sandboxResource, null, 200
                )
        );

        for (String path : java.util.List.of(
                persistentPath,
                sandboxPath
        )) {

            JsonNode page = workflowJson(
                    "GET",
                    path + "?limit=1&offset=0",
                    null,
                    200
            );

            assertTrue(page.isArray());
            assertEquals(1, page.size());

            assertTrue(
                    workflowJson(
                            "GET",
                            path + "?limit=1&offset=1",
                            null,
                            200
                    ).isEmpty()
            );

            assertEquals(
                    "INVALID_LOCATION_REQUEST",
                    workflowJson(
                            "GET",
                            path + "?limit=101",
                            null,
                            400
                    ).get("code").asText()
            );
        }

        // Neither execution mode may retrieve the other's records.

        assertEquals(
                "LOCATION_NOT_FOUND",
                workflowJson(
                        "GET",
                        persistentPath + "/" + sandboxLocationId,
                        null,
                        404
                ).get("code").asText()
        );

        assertEquals(
                "LOCATION_NOT_FOUND",
                workflowJson(
                        "GET",
                        sandboxPath + "/" + persistentLocationId,
                        null,
                        404
                ).get("code").asText()
        );

        // Authentication is required.

        try (HttpClient anonymous = createHttpClient()) {

            var anonymousFixture =
                    new AuthenticatedHttpTestFixture(
                            anonymous,
                            port
                    );

            for (String path : java.util.List.of(
                    persistentPath,
                    sandboxPath
            )) {

                expectStatus(
                        send(
                                anonymous,
                                anonymousFixture,
                                "GET",
                                path,
                                null,
                                null
                        ),
                        401
                );
            }
        }

        // An unrelated authenticated user cannot access either
        // organization or the protected sandbox workspace.

        for (String path : java.util.List.of(
                persistentPath,
                persistentResource,
                sandboxPath,
                sandboxResource
        )) {

            expectStatus(
                    send(
                            clientB,
                            fixtureB,
                            "GET",
                            path,
                            null,
                            null
                    ),
                    403
            );
        }

        expectStatus(
                send(
                        clientB,
                        fixtureB,
                        "POST",
                        persistentPath,
                        csrfB,
                        persistentRequest
                ),
                403
        );

        expectStatus(
                send(
                        clientB,
                        fixtureB,
                        "POST",
                        sandboxPath,
                        csrfB,
                        sandboxRequest
                ),
                403
        );

        // Grant read-only access to the persistent organization.

        assertEquals(
                1,
                persistentAdmin.update("""
                        INSERT INTO public.organization_memberships (
                            id,
                            organization_id,
                            user_id,
                            role,
                            status,
                            joined_at,
                            updated_at
                        )
                        VALUES (
                            ?, ?, ?, 'VIEWER', 'ACTIVE',
                            CURRENT_TIMESTAMP,
                            CURRENT_TIMESTAMP
                        )
                        """,
                        UUID.randomUUID(),
                        organizationId,
                        userB
                )
        );

        assertEquals(
                persistentLocation,
                expectJson(
                        send(
                                clientB,
                                fixtureB,
                                "GET",
                                persistentResource,
                                null,
                                null
                        ),
                        200
                )
        );

        JsonNode viewerPage = expectJson(
                send(
                        clientB,
                        fixtureB,
                        "GET",
                        persistentPath,
                        null,
                        null
                ),
                200
        );

        assertEquals(1, viewerPage.size());
        assertEquals(persistentLocation, viewerPage.get(0));

        // Read permission must not authorize registration.

        expectStatus(
                send(
                        clientB,
                        fixtureB,
                        "POST",
                        persistentPath,
                        csrfB,
                        persistentRequest
                ),
                403
        );

        // Persistent viewer membership confers no sandbox access.

        expectStatus(
                send(
                        clientB,
                        fixtureB,
                        "GET",
                        sandboxResource,
                        null,
                        null
                ),
                403
        );

        assertEquals(
                1,
                countManagedLocations(
                        persistentAdmin,
                        organizationId
                )
        );

        assertEquals(
                1,
                countManagedLocations(
                        sandboxAdmin,
                        syntheticOrganizationId
                )
        );

        // Exercise the actual protected sandbox lifecycle.

        expectStatus(
                workflowRequest(
                        "DELETE",
                        workspacePath(sessionId),
                        null
                ),
                204
        );

        assertSessionStatus(
                sessionId,
                "TERMINATED"
        );

        // Entitlement remains revoked after physical cleanup.

        expectStatus(
                workflowRequest(
                        "GET",
                        sandboxPath,
                        null
                ),
                403
        );

        assertEquals(
                0,
                countManagedLocation(
                        sandboxAdmin,
                        sandboxLocationId
                )
        );

        assertSessionStatus(
                sessionId,
                "TERMINATED"
        );

        assertEquals(
                0,
                countManagedLocations(
                        sandboxAdmin,
                        syntheticOrganizationId
                )
        );

        assertEquals(
                0,
                countManagedLocations(
                        persistentAdmin,
                        syntheticOrganizationId
                )
        );

        assertWorkspaceRemoved(
                sessionId,
                syntheticOrganizationId
        );

        // Persistent records must survive sandbox termination.

        assertManagedLocationOwnership(
                persistentAdmin,
                persistentLocationId,
                organizationId
        );

        assertEquals(
                persistentLocation,
                workflowJson(
                        "GET",
                        persistentResource,
                        null,
                        200
                )
        );

        assertEquals(
                1,
                countManagedLocations(
                        persistentAdmin,
                        organizationId
                )
        );
    }

    private int countManagedLocations(
            JdbcTemplate jdbc,
            UUID organizationId
    ) {

        return jdbc.queryForObject("""
                SELECT COUNT(*)::INTEGER
                FROM public.operational_locations
                WHERE organization_id = ?
                """,
                Integer.class,
                organizationId
        );
    }

    private int countManagedLocation(
            JdbcTemplate jdbc,
            UUID locationId
    ) {

        return jdbc.queryForObject("""
                SELECT COUNT(*)::INTEGER
                FROM public.operational_locations
                WHERE id = ?
                """,
                Integer.class,
                locationId
        );
    }

    private void assertManagedLocationOwnership(
            JdbcTemplate jdbc,
            UUID locationId,
            UUID expectedOrganization
    ) {

        assertEquals(
                expectedOrganization,
                jdbc.queryForObject("""
                        SELECT organization_id
                        FROM public.operational_locations
                        WHERE id = ?
                        """,
                        UUID.class,
                        locationId
                )
        );
    }

    private HttpResponse<String> workflowRequest(
            String method,
            String path,
            String body
    ) throws Exception {

        return send(
                clientA,
                fixtureA,
                method,
                path,
                "GET".equals(method) ? null : csrfA,
                body
        );
    }

    private JsonNode workflowJson(
            String method,
            String path,
            String body,
            int expectedStatus
    ) throws Exception {

        return expectJson(
                workflowRequest(method, path, body),
                expectedStatus
        );
    }

    // ========================================================
    // HTTP workflow helpers
    // ========================================================

    // ========================================================
    // Commercial transportation HTTP workflow
    // ========================================================

    @Test
    void commercialTransportationRespectsAuthorizationAndImmediateCleanup()
            throws Exception {

        UUID sessionId = createWorkspace();

        UUID syntheticOrganizationId =
                findSyntheticOrganization(sessionId);

        String persistentBase =
                "/api/organizations/"
                        + organizationId;

        String sandboxBase =
                workspacePath(sessionId)
                        + "/operations";

        String persistentCommercial =
                persistentBase + "/commercial";

        String sandboxCommercial =
                sandboxBase + "/commercial";

        // Establish independent transportation fixtures.

        UUID persistentOrigin =
                createShipmentLocation(
                        persistentAdmin,
                        organizationId
                );

        UUID persistentDestination =
                createShipmentLocation(
                        persistentAdmin,
                        organizationId
                );

        UUID sandboxOrigin =
                createShipmentLocation(
                        sandboxAdmin,
                        syntheticOrganizationId
                );

        UUID sandboxDestination =
                createShipmentLocation(
                        sandboxAdmin,
                        syntheticOrganizationId
                );

        UUID persistentCargo = registerCargo(
                clientA,
                fixtureA,
                csrfA,
                persistentBase + "/cargo",
                "Persistent Commercial Cargo"
        );

        UUID sandboxCargo = registerCargo(
                clientA,
                fixtureA,
                csrfA,
                sandboxBase + "/cargo",
                "Sandbox Commercial Cargo"
        );

        // Commercial operations require CSRF protection.

        expectStatus(
                send(
                        clientA,
                        fixtureA,
                        "POST",
                        sandboxCommercial + "/counterparties",
                        null,
                        commercialCounterpartyJson(
                                "Rejected Broker LLC"
                        )
                ),
                403
        );

        // A different authenticated individual cannot access
        // the sandbox owner's commercial records.

        expectStatus(
                send(
                        clientB,
                        fixtureB,
                        "GET",
                        sandboxCommercial + "/counterparties",
                        null,
                        null
                ),
                403
        );

        expectStatus(
                send(
                        clientB,
                        fixtureB,
                        "POST",
                        sandboxCommercial + "/counterparties",
                        csrfB,
                        commercialCounterpartyJson(
                                "Unauthorized Broker LLC"
                        )
                ),
                403
        );

        // Give user B ordinary persistent operator permissions.
        // These must not include commercial access.

        createMembership(userB, organizationId);

        assertEquals(
                1,
                persistentAdmin.update(
                        """
                        UPDATE public.organization_memberships
                        SET role = 'OPERATOR'
                        WHERE user_id = ?
                          AND organization_id = ?
                        """,
                        userB,
                        organizationId
                )
        );

        expectStatus(
                send(
                        clientB,
                        fixtureB,
                        "GET",
                        persistentCommercial + "/counterparties",
                        null,
                        null
                ),
                403
        );

        expectStatus(
                send(
                        clientB,
                        fixtureB,
                        "POST",
                        persistentCommercial + "/counterparties",
                        csrfB,
                        commercialCounterpartyJson(
                                "Unauthorized Persistent Broker"
                        )
                ),
                403
        );

        // Register one counterparty in each physical database.

        JsonNode persistentBroker = workflowJson(
                "POST",
                persistentCommercial + "/counterparties",
                commercialCounterpartyJson(
                        "Persistent Brokerage LLC"
                ),
                201
        );

        JsonNode sandboxBroker = workflowJson(
                "POST",
                sandboxCommercial + "/counterparties",
                commercialCounterpartyJson(
                        "Sandbox Brokerage LLC"
                ),
                201
        );

        UUID persistentBrokerId = UUID.fromString(
                persistentBroker.get("id").asText()
        );

        UUID sandboxBrokerId = UUID.fromString(
                sandboxBroker.get("id").asText()
        );

        assertNotEquals(
                persistentBrokerId,
                sandboxBrokerId
        );

        assertEquals(
                1,
                workflowJson(
                        "GET",
                        sandboxCommercial + "/counterparties",
                        null,
                        200
                ).size()
        );

        // Create independent commercial agreements
        // using the atomic shipment creation endpoint.

        String persistentDemand = shipmentDemandJson(
                "PERSISTENT-COMMERCIAL-001",
                persistentOrigin,
                persistentDestination,
                persistentCargo,
                10
        );

        String sandboxDemand = shipmentDemandJson(
                "SANDBOX-COMMERCIAL-001",
                sandboxOrigin,
                sandboxDestination,
                sandboxCargo,
                25
        );

        JsonNode persistentAgreement = workflowJson(
                "POST",
                persistentCommercial + "/shipments",
                commercialShipmentJson(
                        persistentDemand,
                        persistentBrokerId,
                        "Persistent Brokerage LLC",
                        "1850.00"
                ),
                201
        );

        HttpResponse<String> sandboxCreated =
                workflowRequest(
                        "POST",
                        sandboxCommercial + "/shipments",
                        commercialShipmentJson(
                                sandboxDemand,
                                sandboxBrokerId,
                                "Sandbox Brokerage LLC",
                                "1850.00"
                        )
                );

        JsonNode sandboxAgreement =
                expectJson(sandboxCreated, 201);

        assertTrue(
                sandboxCreated.headers()
                        .firstValue("Cache-Control")
                        .orElse("")
                        .contains("no-store")
        );

        UUID persistentAgreementId = UUID.fromString(
                persistentAgreement.get("id").asText()
        );

        UUID sandboxAgreementId = UUID.fromString(
                sandboxAgreement.get("id").asText()
        );

        UUID sandboxShipmentId = UUID.fromString(
                sandboxAgreement.get("shipmentId").asText()
        );

        assertEquals(
                1,
                sandboxAgreement
                        .get("agreementRevision")
                        .asLong()
        );

        assertEquals(
                "1850.0000",
                sandboxAgreement
                        .get("terms")
                        .get("agreedTotalAmount")
                        .asText()
        );

        assertTrue(
                sandboxAgreement
                        .get("terms")
                        .get("agreedTotalAmount")
                        .isTextual()
        );

        assertEquals(
                "RECEIVABLE",
                sandboxAgreement
                        .get("terms")
                        .get("compensationDirection")
                        .asText()
        );

        assertEquals(
                "Sandbox Brokerage LLC",
                sandboxAgreement
                        .get("parties")
                        .get(0)
                        .get("identity")
                        .get("companyName")
                        .asText()
        );

        assertEquals(
                25,
                sandboxAgreement
                        .get("shipmentSnapshot")
                        .get("shipment")
                        .get("cargo")
                        .get(0)
                        .get("quantity")
                        .asInt()
        );

        assertEquals(
                150000L,
                sandboxAgreement
                        .get("shipmentSnapshot")
                        .get("cargo")
                        .get(0)
                        .get("measurements")
                        .get("weight")
                        .get("grams")
                        .asLong()
        );

        // Verify environment isolation for specific identities.

        expectStatus(
                workflowRequest(
                        "GET",
                        persistentCommercial
                                + "/agreements/"
                                + sandboxAgreementId,
                        null
                ),
                404
        );

        expectStatus(
                workflowRequest(
                        "GET",
                        sandboxCommercial
                                + "/agreements/"
                                + persistentAgreementId,
                        null
                ),
                404
        );

        expectStatus(
                send(
                        clientB,
                        fixtureB,
                        "GET",
                        persistentCommercial
                                + "/agreements/"
                                + persistentAgreementId,
                        null,
                        null
                ),
                403
        );

        // Attempting to associate a persistent company with
        // a sandbox shipment must fail and roll back creation.

        String invalidDemand = shipmentDemandJson(
                "CROSS-ENVIRONMENT-COMMERCIAL",
                sandboxOrigin,
                sandboxDestination,
                sandboxCargo,
                1
        );

        expectStatus(
                workflowRequest(
                        "POST",
                        sandboxCommercial + "/shipments",
                        commercialShipmentJson(
                                invalidDemand,
                                persistentBrokerId,
                                "Persistent Brokerage LLC",
                                "1850.00"
                        )
                ),
                404
        );

        assertEquals(
                0,
                sandboxAdmin.queryForObject(
                        """
                        SELECT COUNT(*)::INTEGER
                        FROM public.shipments
                        WHERE organization_id = ?
                          AND reference = ?
                        """,
                        Integer.class,
                        syntheticOrganizationId,
                        "CROSS-ENVIRONMENT-COMMERCIAL"
                )
        );

        // Append a new commercial revision.

        String revisionsPath =
                sandboxCommercial
                        + "/shipments/"
                        + sandboxShipmentId
                        + "/agreements";

        long demandRevision =
                sandboxAgreement
                        .get("shipmentDemandRevision")
                        .asLong();

        var revisionRequest =
                objectMapper.createObjectNode();

        revisionRequest.put(
                "expectedDemandRevision",
                demandRevision
        );

        revisionRequest.put(
                "expectedAgreementRevision",
                1
        );

        revisionRequest.set(
                "agreement",
                commercialAgreementPayload(
                        sandboxBrokerId,
                        "Sandbox Brokerage LLC",
                        "1950.00"
                )
        );

        JsonNode revision = workflowJson(
                "POST",
                revisionsPath,
                revisionRequest.toString(),
                201
        );

        assertEquals(
                2,
                revision.get("agreementRevision").asLong()
        );

        assertEquals(
                "1950.0000",
                revision
                        .get("terms")
                        .get("agreedTotalAmount")
                        .asText()
        );

        // Retrying the original expected revision must
        // produce a conflict rather than duplicate history.

        JsonNode stale = expectJson(
                workflowRequest(
                        "POST",
                        revisionsPath,
                        revisionRequest.toString()
                ),
                409
        );

        assertEquals(
                "COMMERCIAL_REVISION_CONFLICT",
                stale.get("code").asText()
        );

        assertTrue(
                stale.get("refreshRequired").asBoolean()
        );

        JsonNode history = workflowJson(
                "GET",
                revisionsPath,
                null,
                200
        );

        assertEquals(2, history.size());

        assertEquals(
                2,
                history.get(0)
                        .get("agreementRevision")
                        .asLong()
        );

        assertEquals(
                "1850.0000",
                history.get(1)
                        .get("terms")
                        .get("agreedTotalAmount")
                        .asText()
        );

        JsonNode latest = workflowJson(
                "GET",
                revisionsPath + "/latest",
                null,
                200
        );

        assertEquals(
                revision.get("id").asText(),
                latest.get("id").asText()
        );

        // Verify physical records before termination.

        assertCommercialCounts(
                persistentAdmin,
                organizationId,
                1,
                1,
                1,
                2
        );

        assertCommercialCounts(
                sandboxAdmin,
                syntheticOrganizationId,
                1,
                2,
                2,
                4
        );

        assertCommercialCounts(
                persistentAdmin,
                syntheticOrganizationId,
                0,
                0,
                0,
                0
        );

        assertCommercialCounts(
                sandboxAdmin,
                organizationId,
                0,
                0,
                0,
                0
        );

        // Explicit termination must immediately remove
        // the complete commercial workspace.
        //
        // Scheduled recovery is disabled for this test.

        expectStatus(
                workflowRequest(
                        "DELETE",
                        workspacePath(sessionId),
                        null
                ),
                204
        );

        assertSessionStatus(
                sessionId,
                "TERMINATED"
        );

        assertWorkspaceRemoved(
                sessionId,
                syntheticOrganizationId
        );

        assertCommercialCounts(
                sandboxAdmin,
                syntheticOrganizationId,
                0,
                0,
                0,
                0
        );

        // Persistent commercial records must survive.

        assertCommercialCounts(
                persistentAdmin,
                organizationId,
                1,
                1,
                1,
                2
        );

        JsonNode survivingAgreement = workflowJson(
                "GET",
                persistentCommercial
                        + "/agreements/"
                        + persistentAgreementId,
                null,
                200
        );

        assertEquals(
                persistentAgreementId.toString(),
                survivingAgreement.get("id").asText()
        );

        // A terminated workspace cannot serve commerce data.

        expectStatus(
                workflowRequest(
                        "GET",
                        sandboxCommercial + "/counterparties",
                        null
                ),
                403
        );

        expectStatus(
                workflowRequest(
                        "GET",
                        revisionsPath,
                        null
                ),
                403
        );

        // Authorized termination is idempotent.

        expectStatus(
                workflowRequest(
                        "DELETE",
                        workspacePath(sessionId),
                        null
                ),
                204
        );
    }

    private String commercialCounterpartyJson(
            String name
    ) {

        var root = objectMapper.createObjectNode();

        root.put(
                "reference",
                "CP-" + UUID.randomUUID()
        );

        root.putObject("identity")
                .put("companyName", name)
                .put("countryCode", "US")
                .put("mcNumber", "00123456")
                .put("dotNumber", "9876543")
                .put("contactEmail", "dispatch@example.test");

        return root.toString();
    }

    private tools.jackson.databind.node.ObjectNode
    commercialAgreementPayload(

            UUID counterpartyId,

            String companyName,

            String total

    ) {

        var root = objectMapper.createObjectNode();

        root.putObject("terms")
                .put("sourceType", "RATE_CONFIRMATION")
                .put("status", "AGREED")
                .put("compensationDirection", "RECEIVABLE")
                .put("confirmationReference", "TEST-RC-001")
                .put("confirmationDate", "2026-12-20")
                .put("currencyCode", "USD")
                .put("agreedTotalAmount", total)
                .put("paymentTerms", "Net 30");

        var party = root.putArray("parties")
                .addObject();

        party.put("role", "BROKER")
                .put(
                        "counterpartyId",
                        counterpartyId.toString()
                );

        party.putObject("identity")
                .put("companyName", companyName)
                .put("countryCode", "US");

        var components =
                root.putArray("compensation");

        components.addObject()
                .put("componentType", "LINEHAUL")
                .put("currencyCode", "USD")
                .put("amount", "1500.00");

        components.addObject()
                .put("componentType", "FUEL_SURCHARGE")
                .put("currencyCode", "USD")
                .put("amount", "350.00");

        return root;
    }

    private String commercialShipmentJson(

            String shipmentDemand,

            UUID counterpartyId,

            String companyName,

            String total

    ) {

        var root = objectMapper.createObjectNode();

        root.set(
                "demand",
                objectMapper.readTree(shipmentDemand)
        );

        root.set(
                "agreement",
                commercialAgreementPayload(
                        counterpartyId,
                        companyName,
                        total
                )
        );

        return root.toString();
    }

    private void assertCommercialCounts(

            JdbcTemplate jdbc,

            UUID organizationId,

            int counterparties,

            int agreements,

            int parties,

            int compensation

    ) {

        assertEquals(
                counterparties,
                jdbc.queryForObject(
                        """
                        SELECT COUNT(*)::INTEGER
                        FROM public.commercial_counterparties
                        WHERE organization_id = ?
                        """,
                        Integer.class,
                        organizationId
                )
        );

        assertEquals(
                agreements,
                jdbc.queryForObject(
                        """
                        SELECT COUNT(*)::INTEGER
                        FROM public.shipment_commercial_agreements
                        WHERE organization_id = ?
                        """,
                        Integer.class,
                        organizationId
                )
        );

        assertEquals(
                parties,
                jdbc.queryForObject(
                        """
                        SELECT COUNT(*)::INTEGER
                        FROM public.shipment_commercial_parties
                        WHERE organization_id = ?
                        """,
                        Integer.class,
                        organizationId
                )
        );

        assertEquals(
                compensation,
                jdbc.queryForObject(
                        """
                        SELECT COUNT(*)::INTEGER
                        FROM public.shipment_commercial_compensation
                        WHERE organization_id = ?
                        """,
                        Integer.class,
                        organizationId
                )
        );
    }

    private UUID createWorkspace() throws Exception {

        HttpResponse<String> response = send(
                clientA,
                fixtureA,
                "POST",
                WORKSPACES,
                csrfA,
                null
        );

        JsonNode body = expectJson(response, 200);

        assertEquals(
                "ACTIVE",
                body.get("status").asText()
        );

        assertTrue(body.hasNonNull("expiresAt"));

        // Internal authorization identities are not public.

        assertFalse(body.has("syntheticUserId"));
        assertFalse(body.has("syntheticOrganizationId"));
        assertFalse(body.has("syntheticMembershipId"));
        assertFalse(body.has("authenticationSessionBinding"));
        assertFalse(body.has("userId"));

        assertEquals(
                "no-store",
                response.headers()
                        .firstValue("Cache-Control")
                        .orElse("")
        );

        UUID sessionId = UUID.fromString(
                body.get("sessionId").asText()
        );

        assertSessionStatus(sessionId, "ACTIVE");

        // Resolve the newly created workspace through GET.

        JsonNode resolved = expectJson(
                send(
                        clientA,
                        fixtureA,
                        "GET",
                        workspacePath(sessionId),
                        null,
                        null
                ),
                200
        );

        assertEquals(
                sessionId.toString(),
                resolved.get("sessionId").asText()
        );

        return sessionId;
    }

    private UUID registerCargo(
            HttpClient client,
            AuthenticatedHttpTestFixture fixture,
            String csrf,
            String path,
            String name
    ) throws Exception {

        JsonNode response = expectJson(
                send(
                        client,
                        fixture,
                        "POST",
                        path,
                        csrf,
                        cargoRequest(name)
                ),
                201
        );

        assertEquals(
                name,
                response.get("name").asText()
        );

        return UUID.fromString(
                response.get("id").asText()
        );
    }

    private JsonNode readCargoList(
            HttpClient client,
            AuthenticatedHttpTestFixture fixture,
            String path
    ) throws Exception {

        JsonNode body = expectJson(
                send(
                        client,
                        fixture,
                        "GET",
                        path,
                        null,
                        null
                ),
                200
        );

        assertTrue(body.isArray());

        return body;
    }

    private String cargoRequest(String name) {

        return objectMapper.createObjectNode()
                .put("name", name)
                .put("weightGrams", 150000L)
                .put("lengthMm", 1200L)
                .put("widthMm", 800L)
                .put("heightMm", 1000L)
                .toString();
    }

    private HttpResponse<String> send(
            HttpClient client,
            AuthenticatedHttpTestFixture fixture,
            String method,
            String path,
            String csrf,
            String body
    ) throws Exception {

        var request = HttpRequest.newBuilder(
                        fixture.localUri(path)
                )
                .timeout(Duration.ofSeconds(15))
                .header("Accept", "application/json");

        if (csrf != null) {

            request.header("X-CSRF-TOKEN", csrf);
        }

        if (body != null) {

            request.header(
                    "Content-Type",
                    "application/json"
            );
        }

        request.method(
                method,
                body == null
                        ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body)
        );

        return client.send(
                request.build(),
                HttpResponse.BodyHandlers.ofString()
        );
    }

    private JsonNode expectJson(
            HttpResponse<String> response,
            int expectedStatus
    ) throws Exception {

        expectStatus(response, expectedStatus);

        return objectMapper.readTree(response.body());
    }

    private void expectStatus(
            HttpResponse<String> response,
            int expectedStatus
    ) {

        assertEquals(
                expectedStatus,
                response.statusCode(),
                response.body()
        );
    }

    private String workspacePath(UUID sessionId) {

        return WORKSPACES + "/" + sessionId;
    }

    private String sandboxCargoPath(UUID sessionId) {

        return workspacePath(sessionId)
                + "/operations/cargo";
    }

    private HttpClient createHttpClient() {

        return HttpClient.newBuilder()
                .cookieHandler(
                        new CookieManager(
                                null,
                                CookiePolicy.ACCEPT_ALL
                        )
                )
                .connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    // ========================================================
    // Independent database verification
    // ========================================================

    private JdbcTemplate adminDatabase(String database) {

        if (!"charron_test".equals(database)
                && !"charron_test_sandbox".equals(database)) {

            throw new IllegalArgumentException(
                    "Unexpected test database"
            );
        }

        DriverManagerDataSource dataSource =
                new DriverManagerDataSource();

        dataSource.setUrl(
                "jdbc:postgresql://127.0.0.1:5435/"
                        + database
                        + "?connectTimeout=5&socketTimeout=30"
        );

        dataSource.setUsername("charron_test");
        dataSource.setPassword("charron_test_only");

        JdbcTemplate jdbc = new JdbcTemplate(dataSource);

        jdbc.setQueryTimeout(15);

        assertEquals(
                database,
                jdbc.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        assertEquals(
                "charron_test",
                jdbc.queryForObject(
                        "SELECT current_user",
                        String.class
                )
        );

        return jdbc;
    }

    private UUID findSyntheticOrganization(UUID sessionId) {

        UUID persistentIdentity =
                persistentAdmin.queryForObject("""
                        SELECT synthetic_organization_id
                        FROM public.sandbox_sessions
                        WHERE id = ?
                          AND user_id = ?
                        """,
                        UUID.class,
                        sessionId,
                        userA
                );

        UUID physicalIdentity =
                sandboxAdmin.queryForObject("""
                        SELECT synthetic_organization_id
                        FROM public.sandbox_workspaces
                        WHERE session_id = ?
                        """,
                        UUID.class,
                        sessionId
                );

        assertNotNull(persistentIdentity);

        assertEquals(
                persistentIdentity,
                physicalIdentity
        );

        return persistentIdentity;
    }

    private void assertSessionStatus(
            UUID sessionId,
            String expected
    ) {

        assertEquals(
                expected,
                persistentAdmin.queryForObject("""
                        SELECT status
                        FROM public.sandbox_sessions
                        WHERE id = ?
                        """,
                        String.class,
                        sessionId
                )
        );
    }

    private int countCargo(
            JdbcTemplate jdbc,
            UUID cargoId
    ) {

        return jdbc.queryForObject("""
                SELECT COUNT(*)::INTEGER
                FROM public.cargo
                WHERE id = ?
                """,
                Integer.class,
                cargoId
        );
    }

    private void assertCargoOwnership(
            JdbcTemplate jdbc,
            UUID cargoId,
            UUID expectedOrganization
    ) {

        assertEquals(
                expectedOrganization,
                jdbc.queryForObject("""
                        SELECT organization_id
                        FROM public.cargo
                        WHERE id = ?
                        """,
                        UUID.class,
                        cargoId
                )
        );
    }

    private void assertWorkspaceRemoved(
            UUID sessionId,
            UUID syntheticOrganizationId
    ) {

        assertCommercialCounts(
                sandboxAdmin,
                syntheticOrganizationId,
                0,
                0,
                0,
                0
        );

        assertEquals(
                0,
                sandboxAdmin.queryForObject("""
                        SELECT COUNT(*)::INTEGER
                        FROM public.sandbox_workspaces
                        WHERE session_id = ?
                        """,
                        Integer.class,
                        sessionId
                )
        );

        assertEquals(
                0,
                sandboxAdmin.queryForObject("""
                        SELECT COUNT(*)::INTEGER
                        FROM public.organizations
                        WHERE id = ?
                        """,
                        Integer.class,
                        syntheticOrganizationId
                )
        );

        assertEquals(
                0,
                sandboxAdmin.queryForObject("""
                        SELECT COUNT(*)::INTEGER
                        FROM public.organization_memberships
                        WHERE organization_id = ?
                        """,
                        Integer.class,
                        syntheticOrganizationId
                )
        );

        assertEquals(
                0,
                sandboxAdmin.queryForObject("""
                        SELECT COUNT(*)::INTEGER
                        FROM public.sandbox_transaction_authorizations
                        WHERE session_id = ?
                        """,
                        Integer.class,
                        sessionId
                )
        );

        assertEquals(
                1,
                sandboxAdmin.queryForObject("""
                        SELECT COUNT(*)::INTEGER
                        FROM public.sandbox_workspace_tombstones
                        WHERE session_id = ?
                          AND synthetic_organization_id = ?
                        """,
                        Integer.class,
                        sessionId,
                        syntheticOrganizationId
                )
        );
    }

    // ========================================================
    // Persistent authentication fixtures
    // ========================================================

    private void createUser(UUID userId) {

        persistentAdmin.update("""
                INSERT INTO public.users (
                    id,
                    email,
                    display_name,
                    status,
                    created_at,
                    updated_at
                )
                VALUES (
                    ?, ?, 'Sandbox HTTP Test',
                    'ACTIVE',
                    CURRENT_TIMESTAMP,
                    CURRENT_TIMESTAMP
                )
                """,
                userId,
                userId + "@example.test"
        );

        persistentAdmin.update("""
                INSERT INTO public.user_password_credentials (
                    user_id,
                    password_hash,
                    created_at,
                    updated_at
                )
                VALUES (
                    ?, ?,
                    CURRENT_TIMESTAMP,
                    CURRENT_TIMESTAMP
                )
                """,
                userId,
                passwordEncoder.encode(TEST_PASSWORD)
        );
    }

    private void createMembership(
            UUID userId,
            UUID organizationId
    ) {

        persistentAdmin.update("""
                INSERT INTO public.organization_memberships (
                    id,
                    organization_id,
                    user_id,
                    role,
                    status,
                    joined_at,
                    updated_at
                )
                VALUES (
                    ?, ?, ?, 'OWNER', 'ACTIVE',
                    CURRENT_TIMESTAMP,
                    CURRENT_TIMESTAMP
                )
                """,
                UUID.randomUUID(),
                organizationId,
                userId
        );
    }

    // ========================================================
    // Guarded fixture cleanup
    // ========================================================

    private void cleanupFixtures() {

        if (persistentAdmin == null) {
            return;
        }

        cleanupUser(userA);
        cleanupUser(userB);

        if (organizationId != null) {

            persistentAdmin.update(
                    """
                    DELETE FROM public.shipment_commercial_compensation
                    WHERE organization_id = ?
                    """,
                    organizationId
            );

            persistentAdmin.update(
                    """
                    DELETE FROM public.shipment_commercial_parties
                    WHERE organization_id = ?
                    """,
                    organizationId
            );

            persistentAdmin.update(
                    """
                    DELETE FROM public.shipment_commercial_agreements
                    WHERE organization_id = ?
                    """,
                    organizationId
            );

            persistentAdmin.update(
                    """
                    DELETE FROM public.commercial_counterparties
                    WHERE organization_id = ?
                    """,
                    organizationId
            );

            deletePersistentTravelPolicy();

            persistentAdmin.update("""
                    DELETE FROM public.geographic_compatibility_policies
                    WHERE organization_id = ?
                    """,
                    organizationId
            );

            OrganizationTestFixture
                    .deleteOperationalFixtures(
                            persistentAdmin,
                            organizationId
                    );
        }
    }

    private void cleanupUser(UUID userId) {

        if (userId == null) {
            return;
        }

        String email = persistentAdmin.query("""
                SELECT email
                FROM public.users
                WHERE id = ?
                """,
                result -> result.next()
                        ? result.getString(1)
                        : null,
                userId
        );

        if (email == null) {
            return;
        }

        assertEquals(
                userId + "@example.test",
                email,
                "Refusing to remove non-fixture user"
        );

        // Ensure failed tests do not leave active authentication
        // sessions or provisioned workspaces behind.

        persistentAdmin.queryForList("""
                SELECT public.invalidate_authentication_session(
                    id,
                    user_id,
                    'ADMINISTRATIVE'
                )
                FROM public.authentication_sessions
                WHERE user_id = ?
                  AND invalidated_at IS NULL
                """,
                Boolean.class,
                userId
        );

        var maintenance =
                maintenanceService.execute(100, 1000);

        assertTrue(
                maintenance.successful(),
                maintenance.toString()
        );

        assertEquals(
                0,
                persistentAdmin.queryForObject("""
                        SELECT COUNT(*)::INTEGER
                        FROM public.sandbox_sessions
                        WHERE user_id = ?
                          AND status <> 'TERMINATED'
                        """,
                        Integer.class,
                        userId
                )
        );

        // Only remove completed lifecycle records belonging
        // to the verified test fixture.

        persistentAdmin.update("""
                DELETE FROM public.sandbox_sessions
                WHERE user_id = ?
                  AND status = 'TERMINATED'
                """,
                userId
        );

        OrganizationTestFixture.deleteUserFixture(
                persistentAdmin,
                userId
        );
    }
}