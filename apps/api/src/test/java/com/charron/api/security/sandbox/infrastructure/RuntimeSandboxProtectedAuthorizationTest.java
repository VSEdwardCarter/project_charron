package com.charron.api.security.sandbox.infrastructure;

import com.charron.api.support.SandboxWorkspaceTestFixture;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class RuntimeSandboxProtectedAuthorizationTest {

    private static final String DATABASE =
            "charron_test_sandbox";

    private static final String DATABASE_URL =
            "jdbc:postgresql://127.0.0.1:5435/"
                    + DATABASE
                    + "?connectTimeout=5&socketTimeout=30";

    private static final String RUNTIME_USER =
            "charron_test_sandbox_runtime";

    private static final String ISSUER_USER =
            "charron_test_sandbox_issuer";

    private static final String LIFECYCLE_USER =
            "charron_test_sandbox_lifecycle";

    private DriverManagerDataSource runtimeDataSource;

    private JdbcTemplate issuerJdbc;
    private JdbcTemplate lifecycleJdbc;
    private JdbcTemplate adminJdbc;

    private SandboxWorkspaceTestFixture workspace;

    private record TransactionIdentity(
            String transactionId,
            int backendPid
    ) {
    }

    // ========================================================
    // Test infrastructure
    // ========================================================

    @BeforeEach
    void setUp() {

        runtimeDataSource = dataSource(
                RUNTIME_USER,
                "charron_test_sandbox_runtime_only"
        );

        issuerJdbc = new JdbcTemplate(
                dataSource(
                        ISSUER_USER,
                        "charron_test_sandbox_issuer_only"
                )
        );

        lifecycleJdbc = new JdbcTemplate(
                dataSource(
                        LIFECYCLE_USER,
                        "charron_test_sandbox_lifecycle_only"
                )
        );

        adminJdbc = new JdbcTemplate(
                dataSource(
                        "charron_test",
                        "charron_test_only"
                )
        );

        assertConnection(
                new JdbcTemplate(runtimeDataSource),
                RUNTIME_USER
        );

        assertConnection(issuerJdbc, ISSUER_USER);
        assertConnection(lifecycleJdbc, LIFECYCLE_USER);
        assertConnection(adminJdbc, "charron_test");

        assertEquals(
                "62",
                adminJdbc.queryForObject("""
                        SELECT version
                        FROM public.flyway_schema_history
                        WHERE success
                          AND version IS NOT NULL
                        ORDER BY installed_rank DESC
                        LIMIT 1
                        """,
                        String.class
                )
        );

        workspace = SandboxWorkspaceTestFixture.provision();
    }

    @AfterEach
    void tearDown() {

        try {

            if (workspace != null) {
                workspace.close();
            }

        } finally {

            if (workspace != null && lifecycleJdbc != null) {

                cleanupAuthorizations();

                assertEquals(
                        0,
                        authorizationCountForWorkspace()
                );
            }
        }
    }

    // ========================================================
    // Authorization issuance and admission
    // ========================================================

    @Test
    void admitsTrustedTransaction() throws SQLException {

        try (Connection connection = runtimeConnection(false)) {

            TransactionIdentity identity =
                    transactionIdentity(connection);

            assertTrue(issue(identity));

            assertEquals(
                    1,
                    authorizationCount(identity)
            );

            assertTrue(admit(connection));

            connection.commit();
        }
    }

    @Test
    void rejectsTransactionWithoutAuthorization()
            throws SQLException {

        try (Connection connection = runtimeConnection(false)) {

            transactionIdentity(connection);

            assertFalse(admit(connection));

            connection.rollback();
        }
    }

    @Test
    void supportsReadOnlyTransactionAuthorization()
            throws SQLException {

        try (Connection connection = runtimeConnection(true)) {

            TransactionIdentity identity =
                    transactionIdentity(connection);

            assertTrue(issue(identity));
            assertTrue(admit(connection));

            try (
                    PreparedStatement statement =
                            connection.prepareStatement("""
                                    SELECT current_setting(
                                        'transaction_read_only'
                                    )
                                    """);

                    ResultSet result = statement.executeQuery()
            ) {

                assertTrue(result.next());
                assertEquals("on", result.getString(1));
            }

            connection.rollback();
        }
    }

    // ========================================================
    // Authorization immutability
    // ========================================================

    @Test
    void rejectsDuplicateAuthorization() throws SQLException {

        try (Connection connection = runtimeConnection(false)) {

            TransactionIdentity identity =
                    transactionIdentity(connection);

            assertTrue(issue(identity));

            assertFalse(issue(identity));

            assertEquals(
                    1,
                    authorizationCount(identity)
            );

            assertTrue(admit(connection));

            connection.rollback();
        }
    }

    @Test
    void rejectsAuthorizationReplacement()
            throws SQLException {

        try (
                var secondWorkspace =
                        SandboxWorkspaceTestFixture.provision();

                Connection connection =
                        runtimeConnection(false)
        ) {

            TransactionIdentity identity =
                    transactionIdentity(connection);

            assertTrue(issue(identity));

            assertFalse(
                    issue(
                            identity,
                            secondWorkspace.sessionId(),
                            secondWorkspace.organizationId(),
                            secondWorkspace.userId(),
                            secondWorkspace.membershipId()
                    )
            );

            assertEquals(
                    workspace.organizationId(),
                    adminJdbc.queryForObject("""
                            SELECT organization_id
                            FROM public.sandbox_transaction_authorizations
                            WHERE transaction_id = CAST(? AS XID8)
                            """,
                            UUID.class,
                            identity.transactionId()
                    )
            );

            assertTrue(admit(connection));

            connection.rollback();
        }
    }

    // ========================================================
    // Invalid transaction and workspace identities
    // ========================================================

    @Test
    void rejectsIncorrectBackendIdentity()
            throws SQLException {

        try (Connection connection = runtimeConnection(false)) {

            TransactionIdentity actual =
                    transactionIdentity(connection);

            TransactionIdentity incorrect =
                    new TransactionIdentity(
                            actual.transactionId(),
                            Integer.MAX_VALUE
                    );

            assertFalse(issue(incorrect));

            assertEquals(
                    0,
                    authorizationCount(actual)
            );

            connection.rollback();
        }
    }

    @Test
    void rejectsIncorrectWorkspaceIdentity()
            throws SQLException {

        try (Connection connection = runtimeConnection(false)) {

            TransactionIdentity identity =
                    transactionIdentity(connection);

            assertFalse(
                    issue(
                            identity,
                            workspace.sessionId(),
                            UUID.randomUUID(),
                            workspace.userId(),
                            workspace.membershipId()
                    )
            );

            assertFalse(admit(connection));

            connection.rollback();
        }
    }

    @Test
    void rejectsCompletedTransactionAuthorization()
            throws SQLException {

        try (Connection connection = runtimeConnection(false)) {

            TransactionIdentity identity =
                    transactionIdentity(connection);

            connection.commit();

            assertFalse(issue(identity));
        }
    }

    @Test
    void rejectsTerminatedWorkspaceDuringAdmission()
            throws SQLException {

        try (Connection connection = runtimeConnection(false)) {

            TransactionIdentity identity =
                    transactionIdentity(connection);

            assertTrue(issue(identity));

            // Authorization exists, but operational admission
            // has not yet acquired the shared workspace lock.

            workspace.close();

            assertFalse(admit(connection));

            connection.rollback();
        }
    }

    // ========================================================
    // Transaction authorization reuse prevention
    // ========================================================

    @Test
    void authorizationCannotBeReusedAfterCommit()
            throws SQLException {

        verifyAuthorizationReuseRejected(false);
    }

    @Test
    void authorizationCannotBeReusedAfterRollback()
            throws SQLException {

        verifyAuthorizationReuseRejected(true);
    }

    private void verifyAuthorizationReuseRejected(
            boolean rollback
    ) throws SQLException {

        try (Connection connection = runtimeConnection(false)) {

            TransactionIdentity first =
                    transactionIdentity(connection);

            assertTrue(issue(first));
            assertTrue(admit(connection));

            if (rollback) {
                connection.rollback();
            } else {
                connection.commit();
            }

            TransactionIdentity second =
                    transactionIdentity(connection);

            assertEquals(
                    first.backendPid(),
                    second.backendPid()
            );

            assertNotEquals(
                    first.transactionId(),
                    second.transactionId()
            );

            // The original record still exists, but must
            // not authorize a different transaction.

            assertEquals(
                    1,
                    authorizationCount(first)
            );

            assertFalse(admit(connection));

            connection.rollback();
        }
    }

    // ========================================================
    // Authorization retention and cleanup
    // ========================================================

    @Test
    void cleanupPreservesActiveTransactionAuthorization()
            throws SQLException {

        try (Connection connection = runtimeConnection(false)) {

            TransactionIdentity identity =
                    transactionIdentity(connection);

            assertTrue(issue(identity));
            assertTrue(admit(connection));

            cleanupAuthorizations();

            assertEquals(
                    1,
                    authorizationCount(identity)
            );

            assertTrue(admit(connection));

            connection.commit();

            cleanupAuthorizations();

            assertEquals(
                    0,
                    authorizationCount(identity)
            );
        }
    }

    @Test
    void cleanupRemovesRolledBackTransactionAuthorization()
            throws SQLException {

        try (Connection connection = runtimeConnection(false)) {

            TransactionIdentity identity =
                    transactionIdentity(connection);

            assertTrue(issue(identity));

            connection.rollback();

            assertEquals(
                    1,
                    authorizationCount(identity)
            );

            cleanupAuthorizations();

            assertEquals(
                    0,
                    authorizationCount(identity)
            );
        }
    }

    // ========================================================
    // Restricted role enforcement
    // ========================================================

    @Test
    void runtimeCannotIssueAuthorization()
            throws SQLException {

        try (Connection connection = runtimeConnection(false)) {

            TransactionIdentity identity =
                    transactionIdentity(connection);

            SQLException failure = assertThrows(
                    SQLException.class,
                    () -> {

                        try (
                                PreparedStatement statement =
                                        connection.prepareStatement("""
                                                SELECT public.issue_sandbox_transaction_authorization(
                                                    CAST(? AS XID8),
                                                    ?,
                                                    ?,
                                                    ?,
                                                    ?,
                                                    ?
                                                )
                                                """)
                        ) {

                            statement.setString(
                                    1,
                                    identity.transactionId()
                            );

                            statement.setInt(
                                    2,
                                    identity.backendPid()
                            );

                            statement.setObject(
                                    3,
                                    workspace.sessionId()
                            );

                            statement.setObject(
                                    4,
                                    workspace.organizationId()
                            );

                            statement.setObject(
                                    5,
                                    workspace.userId()
                            );

                            statement.setObject(
                                    6,
                                    workspace.membershipId()
                            );

                            statement.executeQuery();
                        }
                    }
            );

            assertEquals("42501", failure.getSQLState());

            connection.rollback();
        }
    }

    @Test
    void runtimeCannotReadProtectedRegistry()
            throws SQLException {

        try (Connection connection = runtimeConnection(false)) {

            SQLException failure = assertThrows(
                    SQLException.class,
                    () -> {

                        try (var statement =
                                     connection.createStatement()) {

                            statement.executeQuery("""
                                    SELECT *
                                    FROM public.sandbox_transaction_authorizations
                                    """);
                        }
                    }
            );

            assertEquals("42501", failure.getSQLState());

            connection.rollback();
        }
    }

    // ========================================================
    // Protected row-level security enforcement
    // ========================================================

    @Test
    void forgedContextCannotAuthorizeTransaction()
            throws SQLException {

        UUID cargoId = createCommittedCargo(workspace);

        try (Connection connection = runtimeConnection(false)) {

            transactionIdentity(connection);

            forgeContext(connection, workspace);

            assertFalse(admit(connection));

            assertProtectedContext(connection, null);

            assertEquals(0, cargoCount(connection, cargoId));

            assertEquals(
                    0,
                    updateCargo(connection, cargoId)
            );

            assertEquals(
                    0,
                    deleteCargo(connection, cargoId)
            );

            assertPermissionDenied(() ->
                    insertCargo(
                            connection,
                            UUID.randomUUID(),
                            workspace.organizationId()
                    )
            );

            connection.rollback();
        }

        assertCargoExists(cargoId);
    }

    @Test
    void protectedIdentityOverridesForgedContext()
            throws SQLException {

        try (
                var secondWorkspace =
                        SandboxWorkspaceTestFixture.provision();

                Connection connection =
                        runtimeConnection(false)
        ) {

            TransactionIdentity identity =
                    transactionIdentity(connection);

            assertTrue(issue(identity));
            assertTrue(admit(connection));

            assertProtectedContext(connection, workspace);

            forgeContext(connection, secondWorkspace);

            assertProtectedContext(connection, workspace);

            connection.rollback();
        }
    }

    @Test
    void forgedContextCannotExposeForeignWorkspace()
            throws SQLException {

        UUID ownCargo = createCommittedCargo(workspace);

        try (
                var secondWorkspace =
                        SandboxWorkspaceTestFixture.provision();

                Connection connection =
                        runtimeConnection(false)
        ) {

            UUID foreignCargo =
                    createCommittedCargo(secondWorkspace);

            assertTrue(
                    issue(transactionIdentity(connection))
            );

            assertTrue(admit(connection));

            forgeContext(connection, secondWorkspace);

            assertEquals(
                    1,
                    cargoCount(connection, ownCargo)
            );

            assertEquals(
                    0,
                    cargoCount(connection, foreignCargo)
            );

            assertEquals(
                    0,
                    updateCargo(connection, foreignCargo)
            );

            assertEquals(
                    0,
                    deleteCargo(connection, foreignCargo)
            );

            assertPermissionDenied(() ->
                    insertCargo(
                            connection,
                            UUID.randomUUID(),
                            secondWorkspace.organizationId()
                    )
            );

            connection.rollback();

            assertCargoExists(ownCargo);
            assertCargoExists(foreignCargo);
        }
    }

    @Test
    void authorizedTransactionCanModifyOwnWorkspace()
            throws SQLException {

        UUID cargoId = createCommittedCargo(workspace);

        try (Connection connection = runtimeConnection(false)) {

            assertTrue(
                    issue(transactionIdentity(connection))
            );

            assertTrue(admit(connection));

            // Valid authorization must not depend on GUCs.

            assertEquals(
                    1,
                    updateCargo(connection, cargoId)
            );

            assertEquals(
                    1,
                    deleteCargo(connection, cargoId)
            );

            assertEquals(
                    0,
                    cargoCount(connection, cargoId)
            );

            connection.rollback();
        }

        assertCargoExists(cargoId);
    }

    @Test
    void forgedCleanupContextCannotGrantAccess()
            throws SQLException {

        UUID cargoId = createCommittedCargo(workspace);

        try (Connection connection = runtimeConnection(false)) {

            transactionIdentity(connection);

            forgeContext(connection, workspace);

            setContextVariable(
                    connection,
                    "charron.sandbox_cleanup",
                    workspace.organizationId().toString()
            );

            assertProtectedContext(connection, null);

            assertEquals(
                    0,
                    cargoCount(connection, cargoId)
            );

            assertEquals(
                    0,
                    deleteCargo(connection, cargoId)
            );

            connection.rollback();
        }

        assertCargoExists(cargoId);
    }

    @Test
    void runtimeCannotExecuteLegacyAdmission()
            throws SQLException {

        try (Connection connection = runtimeConnection(false)) {

            assertPermissionDenied(() -> {

                try (PreparedStatement statement =
                             connection.prepareStatement("""
                                     SELECT public.authorize_sandbox_transaction(
                                         ?, ?, ?
                                     )
                                     """)) {

                    statement.setObject(
                            1,
                            workspace.organizationId()
                    );

                    statement.setObject(
                            2,
                            workspace.userId()
                    );

                    statement.setObject(
                            3,
                            workspace.membershipId()
                    );

                    statement.executeQuery();
                }
            });

            connection.rollback();
        }
    }

    @Test
    void runtimeCannotExecuteCleanupAuthorization()
            throws SQLException {

        try (Connection connection = runtimeConnection(false)) {

            assertPermissionDenied(() -> {

                try (PreparedStatement statement =
                             connection.prepareStatement("""
                                     SELECT public.sandbox_cleanup_permitted(?)
                                     """)) {

                    statement.setObject(
                            1,
                            workspace.organizationId()
                    );

                    statement.executeQuery();
                }
            });

            connection.rollback();
        }
    }

    @Test
    void protectedContextSurvivesSavepointRollback()
            throws SQLException {

        try (
                var secondWorkspace =
                        SandboxWorkspaceTestFixture.provision();

                Connection connection =
                        runtimeConnection(false)
        ) {

            TransactionIdentity original =
                    transactionIdentity(connection);

            assertTrue(issue(original));
            assertTrue(admit(connection));

            assertProtectedContext(connection, workspace);

            var savepoint = connection.setSavepoint();

            forgeContext(connection, secondWorkspace);

            assertProtectedContext(connection, workspace);

            connection.rollback(savepoint);

            assertEquals(
                    original,
                    transactionIdentity(connection)
            );

            assertProtectedContext(connection, workspace);

            connection.releaseSavepoint(savepoint);

            connection.rollback();
        }
    }

    @Test
    void protectedRlsRejectsAuthorizationReuseAfterCommit()
            throws SQLException {

        verifyProtectedRlsReuseRejected(false);
    }

    @Test
    void protectedRlsRejectsAuthorizationReuseAfterRollback()
            throws SQLException {

        verifyProtectedRlsReuseRejected(true);
    }

    private void verifyProtectedRlsReuseRejected(
            boolean rollback
    ) throws SQLException {

        UUID cargoId = createCommittedCargo(workspace);

        try (Connection connection = runtimeConnection(false)) {

            TransactionIdentity original =
                    transactionIdentity(connection);

            assertTrue(issue(original));
            assertTrue(admit(connection));

            assertEquals(
                    1,
                    cargoCount(connection, cargoId)
            );

            if (rollback) {
                connection.rollback();
            } else {
                connection.commit();
            }

            TransactionIdentity next =
                    transactionIdentity(connection);

            assertEquals(
                    original.backendPid(),
                    next.backendPid()
            );

            assertNotEquals(
                    original.transactionId(),
                    next.transactionId()
            );

            forgeContext(connection, workspace);

            assertProtectedContext(connection, null);

            assertEquals(
                    0,
                    cargoCount(connection, cargoId)
            );

            assertFalse(admit(connection));

            connection.rollback();
        }
    }

    // ========================================================
    // Protected RLS test helpers
    // ========================================================

    // ========================================================
    // Operational location security and lifecycle
    // ========================================================

    @Test
    void authorizedWorkspaceCanCreateAndModifyLocation()
            throws SQLException {

        UUID locationId = createCommittedLocation(workspace);

        try (Connection connection = runtimeConnection(false)) {

            assertTrue(issue(transactionIdentity(connection)));
            assertTrue(admit(connection));

            assertEquals(
                    1,
                    locationCount(connection, locationId)
            );

            try (PreparedStatement statement =
                         connection.prepareStatement("""
                                 UPDATE public.operational_locations
                                 SET name = 'Updated Test Warehouse'
                                 WHERE id = ?
                                 """)) {

                statement.setObject(1, locationId);

                assertEquals(1, statement.executeUpdate());
            }

            connection.commit();
        }

        assertEquals(
                "Updated Test Warehouse",
                adminJdbc.queryForObject("""
                        SELECT name
                        FROM public.operational_locations
                        WHERE id = ?
                        """,
                        String.class,
                        locationId
                )
        );
    }

    @Test
    void operationalLocationsRemainIsolatedAcrossWorkspaces()
            throws SQLException {

        UUID ownLocation = createCommittedLocation(workspace);

        try (
                var secondWorkspace =
                        SandboxWorkspaceTestFixture.provision()
        ) {

            UUID foreignLocation =
                    createCommittedLocation(secondWorkspace);

            try (Connection connection = runtimeConnection(false)) {

                assertTrue(issue(transactionIdentity(connection)));
                assertTrue(admit(connection));

                forgeContext(connection, secondWorkspace);

                assertEquals(
                        1,
                        locationCount(connection, ownLocation)
                );

                assertEquals(
                        0,
                        locationCount(connection, foreignLocation)
                );

                try (PreparedStatement statement =
                             connection.prepareStatement("""
                                     UPDATE public.operational_locations
                                     SET name = 'Unauthorized Update'
                                     WHERE id = ?
                                     """)) {

                    statement.setObject(1, foreignLocation);

                    assertEquals(0, statement.executeUpdate());
                }

                try (PreparedStatement statement =
                             connection.prepareStatement("""
                                     DELETE FROM public.operational_locations
                                     WHERE id = ?
                                     """)) {

                    statement.setObject(1, foreignLocation);

                    assertEquals(0, statement.executeUpdate());
                }

                assertPermissionDenied(() ->
                        insertLocation(
                                connection,
                                UUID.randomUUID(),
                                secondWorkspace.organizationId(),
                                null
                        )
                );

                connection.rollback();
            }

            assertEquals(
                    1,
                    adminLocationCount(foreignLocation)
            );
        }
    }

    @Test
    void unadmittedRuntimeCannotAccessOperationalLocations()
            throws SQLException {

        UUID locationId = createCommittedLocation(workspace);

        try (Connection connection = runtimeConnection(false)) {

            transactionIdentity(connection);

            forgeContext(connection, workspace);

            assertEquals(
                    0,
                    locationCount(connection, locationId)
            );

            assertPermissionDenied(() ->
                    insertLocation(
                            connection,
                            UUID.randomUUID(),
                            workspace.organizationId(),
                            null
                    )
            );

            connection.rollback();
        }

        assertEquals(1, adminLocationCount(locationId));
    }

    @Test
    void sandboxRuntimeCannotModifyGeographicReferences()
            throws SQLException {

        try (Connection connection = runtimeConnection(false)) {

            assertTrue(issue(transactionIdentity(connection)));
            assertTrue(admit(connection));

            try (PreparedStatement statement =
                         connection.prepareStatement("""
                                 SELECT COUNT(*)
                                 FROM public.geographic_reference_locations
                                 """);

                 ResultSet result = statement.executeQuery()) {

                assertTrue(result.next());
            }

            assertPermissionDenied(() -> {

                try (PreparedStatement statement =
                             connection.prepareStatement("""
                                     INSERT INTO
                                         public.geographic_reference_locations (
                                             id,
                                             name,
                                             country_code,
                                             latitude,
                                             longitude,
                                             source_system,
                                             source_reference
                                         )
                                     VALUES (
                                         ?, 'Unauthorized Reference',
                                         'US', 39.75, -104.95,
                                         'TEST', ?
                                     )
                                     """)) {

                    statement.setObject(1, UUID.randomUUID());

                    statement.setString(
                            2,
                            UUID.randomUUID().toString()
                    );

                    statement.executeUpdate();
                }
            });

            connection.rollback();
        }
    }

    @Test
    void workspaceTerminationRemovesOnlyOwnedLocations()
            throws SQLException {

        UUID referenceId = UUID.randomUUID();

        adminJdbc.update("""
                INSERT INTO public.geographic_reference_locations (
                    id,
                    name,
                    country_code,
                    latitude,
                    longitude,
                    source_system,
                    source_reference
                )
                VALUES (
                    ?, 'Lifecycle Test Reference',
                    'US', 39.75, -104.95,
                    'TEST', ?
                )
                """,
                referenceId,
                referenceId.toString()
        );

        try (
                var secondWorkspace =
                        SandboxWorkspaceTestFixture.provision()
        ) {

            UUID ownLocation = UUID.randomUUID();

            UUID foreignLocation =
                    createCommittedLocation(secondWorkspace);

            try (Connection connection = runtimeConnection(false)) {

                assertTrue(issue(transactionIdentity(connection)));
                assertTrue(admit(connection));

                assertEquals(
                        1,
                        insertLocation(
                                connection,
                                ownLocation,
                                workspace.organizationId(),
                                referenceId
                        )
                );

                connection.commit();
            }

            assertEquals(1, adminLocationCount(ownLocation));
            assertEquals(1, adminLocationCount(foreignLocation));

            workspace.close();

            assertEquals(0, adminLocationCount(ownLocation));
            assertEquals(1, adminLocationCount(foreignLocation));

            assertEquals(
                    1,
                    adminJdbc.queryForObject("""
                            SELECT COUNT(*)::INTEGER
                            FROM public.geographic_reference_locations
                            WHERE id = ?
                            """,
                            Integer.class,
                            referenceId
                    )
            );

        } finally {

            // Ensure the owning workspace is terminated before
            // removing the shared reference fixture.

            workspace.close();

            adminJdbc.update("""
                    DELETE FROM public.geographic_reference_locations
                    WHERE id = ?
                    """,
                    referenceId
            );
        }
    }

    // ========================================================
    // Operational location test helpers
    // ========================================================

    // ========================================================
    // Shipment security and lifecycle
    // ========================================================

    private record ShipmentFixture(
            UUID shipmentId,
            UUID lineId,
            UUID originId,
            UUID destinationId,
            UUID cargoId
    ) {
    }

    @Test
    void shipmentsRemainIsolatedAcrossWorkspaces()
            throws SQLException {

        ShipmentFixture own = createCommittedShipment(workspace);

        try (
                var secondWorkspace =
                        SandboxWorkspaceTestFixture.provision()
        ) {

            ShipmentFixture foreign =
                    createCommittedShipment(secondWorkspace);

            try (Connection connection = runtimeConnection(false)) {

                assertTrue(issue(transactionIdentity(connection)));
                assertTrue(admit(connection));

                forgeContext(connection, secondWorkspace);

                assertProtectedContext(connection, workspace);

                assertEquals(
                        1,
                        shipmentRecordCount(
                                connection,
                                "shipments",
                                own.shipmentId()
                        )
                );

                assertEquals(
                        0,
                        shipmentRecordCount(
                                connection,
                                "shipments",
                                foreign.shipmentId()
                        )
                );

                assertEquals(
                        1,
                        shipmentRecordCount(
                                connection,
                                "shipment_cargo",
                                own.lineId()
                        )
                );

                assertEquals(
                        0,
                        shipmentRecordCount(
                                connection,
                                "shipment_cargo",
                                foreign.lineId()
                        )
                );

                try (PreparedStatement statement =
                             connection.prepareStatement("""
                                     UPDATE public.shipments
                                     SET status = 'CANCELLED'
                                     WHERE id = ?
                                     """)) {

                    statement.setObject(1, foreign.shipmentId());

                    assertEquals(0, statement.executeUpdate());
                }

                try (PreparedStatement statement =
                             connection.prepareStatement("""
                                     DELETE FROM public.shipment_cargo
                                     WHERE id = ?
                                     """)) {

                    statement.setObject(1, foreign.lineId());

                    assertEquals(0, statement.executeUpdate());
                }

                connection.rollback();
            }

            try (Connection connection = runtimeConnection(false)) {

                transactionIdentity(connection);

                forgeContext(connection, workspace);

                assertEquals(
                        0,
                        shipmentRecordCount(
                                connection,
                                "shipments",
                                own.shipmentId()
                        )
                );

                assertEquals(
                        0,
                        shipmentRecordCount(
                                connection,
                                "shipment_cargo",
                                own.lineId()
                        )
                );

                connection.rollback();
            }

            assertShipmentFixtureCount(own, 1);
            assertShipmentFixtureCount(foreign, 1);
        }
    }

    @Test
    void workspaceTerminationRemovesOnlyOwnedShipments()
            throws SQLException {

        ShipmentFixture own = createCommittedShipment(workspace);

        try (
                var secondWorkspace =
                        SandboxWorkspaceTestFixture.provision()
        ) {

            ShipmentFixture foreign =
                    createCommittedShipment(secondWorkspace);

            assertShipmentFixtureCount(own, 1);
            assertShipmentFixtureCount(foreign, 1);

            workspace.close();

            assertShipmentFixtureCount(own, 0);
            assertShipmentFixtureCount(foreign, 1);
        }
    }

    private ShipmentFixture createCommittedShipment(
            SandboxWorkspaceTestFixture target
    ) throws SQLException {

        UUID originId = createCommittedLocation(target);
        UUID destinationId = createCommittedLocation(target);
        UUID cargoId = createCommittedCargo(target);

        UUID shipmentId = UUID.randomUUID();
        UUID lineId = UUID.randomUUID();

        try (Connection connection = runtimeConnection(false)) {

            assertTrue(
                    issue(
                            transactionIdentity(connection),
                            target.sessionId(),
                            target.organizationId(),
                            target.userId(),
                            target.membershipId()
                    )
            );

            assertTrue(admit(connection));

            try (PreparedStatement statement =
                         connection.prepareStatement("""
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
                                     CURRENT_TIMESTAMP,
                                     CURRENT_TIMESTAMP + INTERVAL '1 day',
                                     CURRENT_TIMESTAMP + INTERVAL '2 days'
                                 )
                                 """)) {

                statement.setObject(1, shipmentId);
                statement.setObject(2, target.organizationId());
                statement.setString(3, "SANDBOX-" + shipmentId);
                statement.setObject(4, originId);
                statement.setObject(5, destinationId);

                assertEquals(1, statement.executeUpdate());
            }

            try (PreparedStatement statement =
                         connection.prepareStatement("""
                                 INSERT INTO public.shipment_cargo (
                                     id,
                                     organization_id,
                                     shipment_id,
                                     cargo_id,
                                     quantity
                                 )
                                 VALUES (?, ?, ?, ?, 4)
                                 """)) {

                statement.setObject(1, lineId);
                statement.setObject(2, target.organizationId());
                statement.setObject(3, shipmentId);
                statement.setObject(4, cargoId);

                assertEquals(1, statement.executeUpdate());
            }

            connection.commit();
        }

        ShipmentFixture fixture = new ShipmentFixture(
                shipmentId,
                lineId,
                originId,
                destinationId,
                cargoId
        );

        assertShipmentFixtureCount(fixture, 1);

        return fixture;
    }

    private int shipmentRecordCount(
            Connection connection,
            String table,
            UUID id
    ) throws SQLException {

        if (!java.util.Set.of(
                "shipments",
                "shipment_cargo"
        ).contains(table)) {
            throw new IllegalArgumentException(
                    "Unsupported shipment test table"
            );
        }

        try (PreparedStatement statement =
                     connection.prepareStatement(
                             "SELECT COUNT(*) FROM public."
                                     + table + " WHERE id = ?"
                     )) {

            statement.setObject(1, id);

            try (ResultSet result = statement.executeQuery()) {

                assertTrue(result.next());

                return result.getInt(1);
            }
        }
    }

    private void assertShipmentFixtureCount(
            ShipmentFixture fixture,
            int expected
    ) {

        assertEquals(
                expected,
                adminJdbc.queryForObject("""
                        SELECT COUNT(*)::INTEGER
                        FROM public.shipments
                        WHERE id = ?
                        """,
                        Integer.class,
                        fixture.shipmentId()
                )
        );

        assertEquals(
                expected,
                adminJdbc.queryForObject("""
                        SELECT COUNT(*)::INTEGER
                        FROM public.shipment_cargo
                        WHERE id = ?
                        """,
                        Integer.class,
                        fixture.lineId()
                )
        );

        assertEquals(
                expected,
                adminLocationCount(fixture.originId())
        );

        assertEquals(
                expected,
                adminLocationCount(fixture.destinationId())
        );

        assertEquals(
                expected,
                adminJdbc.queryForObject("""
                        SELECT COUNT(*)::INTEGER
                        FROM public.cargo
                        WHERE id = ?
                        """,
                        Integer.class,
                        fixture.cargoId()
                )
        );
    }

    private UUID createCommittedLocation(
            SandboxWorkspaceTestFixture target
    ) throws SQLException {

        UUID locationId = UUID.randomUUID();

        try (Connection connection = runtimeConnection(false)) {

            TransactionIdentity identity =
                    transactionIdentity(connection);

            assertTrue(
                    issue(
                            identity,
                            target.sessionId(),
                            target.organizationId(),
                            target.userId(),
                            target.membershipId()
                    )
            );

            assertTrue(admit(connection));

            assertEquals(
                    1,
                    insertLocation(
                            connection,
                            locationId,
                            target.organizationId(),
                            null
                    )
            );

            connection.commit();
        }

        assertEquals(1, adminLocationCount(locationId));

        return locationId;
    }

    private int insertLocation(
            Connection connection,
            UUID locationId,
            UUID organizationId,
            UUID referenceId
    ) throws SQLException {

        try (PreparedStatement statement =
                     connection.prepareStatement("""
                             INSERT INTO public.operational_locations (
                                 id,
                                 organization_id,
                                 geographic_reference_id,
                                 name,
                                 location_type,
                                 country_code,
                                 latitude,
                                 longitude,
                                 coordinate_source
                             )
                             VALUES (
                                 ?, ?, ?,
                                 'Sandbox Test Warehouse',
                                 'WAREHOUSE', 'US',
                                 39.75, -104.95, 'SYNTHETIC'
                             )
                             """)) {

            statement.setObject(1, locationId);
            statement.setObject(2, organizationId);

            if (referenceId == null) {
                statement.setNull(3, java.sql.Types.OTHER);
            } else {
                statement.setObject(3, referenceId);
            }

            return statement.executeUpdate();
        }
    }

    private int locationCount(
            Connection connection,
            UUID locationId
    ) throws SQLException {

        try (PreparedStatement statement =
                     connection.prepareStatement("""
                             SELECT COUNT(*)::INTEGER
                             FROM public.operational_locations
                             WHERE id = ?
                             """)) {

            statement.setObject(1, locationId);

            try (ResultSet result = statement.executeQuery()) {

                assertTrue(result.next());

                return result.getInt(1);
            }
        }
    }

    private int adminLocationCount(UUID locationId) {

        return adminJdbc.queryForObject("""
                SELECT COUNT(*)::INTEGER
                FROM public.operational_locations
                WHERE id = ?
                """,
                Integer.class,
                locationId
        );
    }

    private UUID createCommittedCargo(
            SandboxWorkspaceTestFixture target
    ) throws SQLException {

        UUID cargoId = UUID.randomUUID();

        try (Connection connection = runtimeConnection(false)) {

            TransactionIdentity identity =
                    transactionIdentity(connection);

            assertTrue(
                    issue(
                            identity,
                            target.sessionId(),
                            target.organizationId(),
                            target.userId(),
                            target.membershipId()
                    )
            );

            assertTrue(admit(connection));

            assertEquals(
                    1,
                    insertCargo(
                            connection,
                            cargoId,
                            target.organizationId()
                    )
            );

            connection.commit();
        }

        assertCargoExists(cargoId);

        return cargoId;
    }

    private void forgeContext(
            Connection connection,
            SandboxWorkspaceTestFixture target
    ) throws SQLException {

        setContextVariable(
                connection,
                "charron.organization_id",
                target.organizationId().toString()
        );

        setContextVariable(
                connection,
                "charron.user_id",
                target.userId().toString()
        );

        setContextVariable(
                connection,
                "charron.membership_id",
                target.membershipId().toString()
        );
    }

    private void setContextVariable(
            Connection connection,
            String name,
            String value
    ) throws SQLException {

        try (PreparedStatement statement =
                     connection.prepareStatement(
                             "SELECT set_config(?, ?, true)"
                     )) {

            statement.setString(1, name);
            statement.setString(2, value);

            statement.execute();
        }
    }

    private void assertProtectedContext(
            Connection connection,
            SandboxWorkspaceTestFixture expected
    ) throws SQLException {

        try (
                PreparedStatement statement =
                        connection.prepareStatement("""
                                SELECT
                                    public.current_organization_id(),
                                    public.current_user_id(),
                                    public.current_membership_id()
                                """);

                ResultSet result = statement.executeQuery()
        ) {

            assertTrue(result.next());

            assertEquals(
                    expected == null
                            ? null
                            : expected.organizationId(),
                    result.getObject(1, UUID.class)
            );

            assertEquals(
                    expected == null
                            ? null
                            : expected.userId(),
                    result.getObject(2, UUID.class)
            );

            assertEquals(
                    expected == null
                            ? null
                            : expected.membershipId(),
                    result.getObject(3, UUID.class)
            );

            assertFalse(result.next());
        }
    }

    private int insertCargo(
            Connection connection,
            UUID cargoId,
            UUID organizationId
    ) throws SQLException {

        try (PreparedStatement statement =
                     connection.prepareStatement("""
                             INSERT INTO public.cargo (
                                 id,
                                 name,
                                 organization_id
                             )
                             VALUES (?, ?, ?)
                             """)) {

            statement.setObject(1, cargoId);
            statement.setString(2, "Protected RLS Test Cargo");
            statement.setObject(3, organizationId);

            return statement.executeUpdate();
        }
    }

    private int cargoCount(
            Connection connection,
            UUID cargoId
    ) throws SQLException {

        try (PreparedStatement statement =
                     connection.prepareStatement("""
                             SELECT COUNT(*)::INTEGER
                             FROM public.cargo
                             WHERE id = ?
                             """)) {

            statement.setObject(1, cargoId);

            try (ResultSet result = statement.executeQuery()) {

                assertTrue(result.next());

                return result.getInt(1);
            }
        }
    }

    private int updateCargo(
            Connection connection,
            UUID cargoId
    ) throws SQLException {

        try (PreparedStatement statement =
                     connection.prepareStatement("""
                             UPDATE public.cargo
                             SET name = 'Modified RLS Test Cargo'
                             WHERE id = ?
                             """)) {

            statement.setObject(1, cargoId);

            return statement.executeUpdate();
        }
    }

    private int deleteCargo(
            Connection connection,
            UUID cargoId
    ) throws SQLException {

        try (PreparedStatement statement =
                     connection.prepareStatement("""
                             DELETE FROM public.cargo
                             WHERE id = ?
                             """)) {

            statement.setObject(1, cargoId);

            return statement.executeUpdate();
        }
    }

    private void assertCargoExists(UUID cargoId) {

        assertEquals(
                1,
                adminJdbc.queryForObject("""
                        SELECT COUNT(*)::INTEGER
                        FROM public.cargo
                        WHERE id = ?
                        """,
                        Integer.class,
                        cargoId
                )
        );
    }

    private void assertPermissionDenied(
            org.junit.jupiter.api.function.Executable operation
    ) {

        SQLException failure = assertThrows(
                SQLException.class,
                operation
        );

        assertEquals("42501", failure.getSQLState());
    }

    // ========================================================
    // Authorization helpers
    // ========================================================

    private boolean issue(TransactionIdentity identity) {

        return issue(
                identity,
                workspace.sessionId(),
                workspace.organizationId(),
                workspace.userId(),
                workspace.membershipId()
        );
    }

    private boolean issue(
            TransactionIdentity identity,
            UUID sessionId,
            UUID organizationId,
            UUID userId,
            UUID membershipId
    ) {

        return Boolean.TRUE.equals(
                issuerJdbc.queryForObject("""
                        SELECT public.issue_sandbox_transaction_authorization(
                            CAST(? AS XID8),
                            CAST(? AS INTEGER),
                            CAST(? AS UUID),
                            CAST(? AS UUID),
                            CAST(? AS UUID),
                            CAST(? AS UUID)
                        )
                        """,
                        Boolean.class,
                        identity.transactionId(),
                        identity.backendPid(),
                        sessionId,
                        organizationId,
                        userId,
                        membershipId
                )
        );
    }

    private boolean admit(Connection connection)
            throws SQLException {

        try (
                PreparedStatement statement =
                        connection.prepareStatement("""
                                SELECT public.admit_sandbox_transaction()
                                """);

                ResultSet result = statement.executeQuery()
        ) {

            assertTrue(result.next());

            boolean admitted = result.getBoolean(1);

            assertFalse(result.wasNull());

            return admitted;
        }
    }

    private TransactionIdentity transactionIdentity(
            Connection connection
    ) throws SQLException {

        try (
                PreparedStatement statement =
                        connection.prepareStatement("""
                                SELECT
                                    pg_current_xact_id()::TEXT,
                                    pg_backend_pid()
                                """);

                ResultSet result = statement.executeQuery()
        ) {

            assertTrue(result.next());

            return new TransactionIdentity(
                    result.getString(1),
                    result.getInt(2)
            );
        }
    }

    private int authorizationCount(
            TransactionIdentity identity
    ) {

        return adminJdbc.queryForObject("""
                SELECT COUNT(*)::INTEGER
                FROM public.sandbox_transaction_authorizations
                WHERE transaction_id = CAST(? AS XID8)
                  AND backend_pid = ?
                """,
                Integer.class,
                identity.transactionId(),
                identity.backendPid()
        );
    }

    private int authorizationCountForWorkspace() {

        return adminJdbc.queryForObject("""
                SELECT COUNT(*)::INTEGER
                FROM public.sandbox_transaction_authorizations
                WHERE session_id = ?
                """,
                Integer.class,
                workspace.sessionId()
        );
    }

    private int cleanupAuthorizations() {

        Integer deleted = lifecycleJdbc.queryForObject("""
                SELECT public.cleanup_sandbox_transaction_authorizations(
                    1000
                )
                """,
                Integer.class
        );

        assertNotNull(deleted);

        return deleted;
    }

    // ========================================================
    // Database connection helpers
    // ========================================================

    private Connection runtimeConnection(boolean readOnly)
            throws SQLException {

        Connection connection =
                runtimeDataSource.getConnection();

        try {

            connection.setReadOnly(readOnly);

            connection.setTransactionIsolation(
                    Connection.TRANSACTION_READ_COMMITTED
            );

            connection.setAutoCommit(false);

            return connection;

        } catch (SQLException failure) {

            connection.close();

            throw failure;
        }
    }

    private DriverManagerDataSource dataSource(
            String username,
            String password
    ) {

        DriverManagerDataSource dataSource =
                new DriverManagerDataSource();

        dataSource.setUrl(DATABASE_URL);
        dataSource.setUsername(username);
        dataSource.setPassword(password);

        return dataSource;
    }

    private void assertConnection(
            JdbcTemplate jdbc,
            String expectedUser
    ) {

        assertEquals(
                DATABASE,
                jdbc.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        assertEquals(
                expectedUser,
                jdbc.queryForObject(
                        "SELECT current_user",
                        String.class
                )
        );
    }
}