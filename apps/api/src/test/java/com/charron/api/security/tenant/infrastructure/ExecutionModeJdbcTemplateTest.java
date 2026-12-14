package com.charron.api.security.tenant.infrastructure;

import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.sandbox.infrastructure.SandboxTransactionAuthorizer;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.ExecutionMode;
import com.charron.api.security.tenant.domain.TenantContext;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ExecutionModeJdbcTemplateTest {

    private DataSource organizationDataSource;

    private DataSource sandboxDataSource;

    private TenantAwareTransactionManager organizationManager;

    private TenantAwareTransactionManager sandboxManager;

    private ExecutionModeJdbcTemplate operationalJdbc;

    private PersistentJdbcTemplate persistentJdbc;

    @BeforeEach
    void setUp() {

        organizationDataSource = mock(DataSource.class);

        sandboxDataSource = mock(DataSource.class);

        organizationManager = new TenantAwareTransactionManager(
                organizationDataSource,
                ExecutionMode.ORGANIZATION
        );

        sandboxManager = new TenantAwareTransactionManager(
                sandboxDataSource,
                ExecutionMode.SANDBOX,
                mock(SandboxTransactionAuthorizer.class)
        );

        operationalJdbc = new ExecutionModeJdbcTemplate(
                organizationDataSource,
                sandboxDataSource,
                organizationManager,
                sandboxManager
        );

        persistentJdbc = new PersistentJdbcTemplate(
                organizationDataSource
        );
    }

    @AfterEach
    void tearDown() {

        TenantContextHolder.clear();
    }

    @Test
    void routesOrganizationOperationsToPersistentDatabase() {

        establish(ExecutionMode.ORGANIZATION);

        assertSame(
                organizationDataSource,
                operationalJdbc.getDataSource()
        );
    }

    @Test
    void preservesContextFreeOperationalBehavior() {

        assertSame(
                organizationDataSource,
                operationalJdbc.getDataSource()
        );
    }

    @Test
    void permitsContextFreePersistentAccess() {

        assertSame(
                organizationDataSource,
                persistentJdbc.getDataSource()
        );
    }

    @Test
    void permitsOrganizationPersistentAccess() {

        establish(ExecutionMode.ORGANIZATION);

        assertSame(
                organizationDataSource,
                persistentJdbc.getDataSource()
        );
    }

    @Test
    void rejectsPersistentAccessFromSandboxContext() {

        establish(ExecutionMode.SANDBOX);

        assertThrows(
                IllegalTransactionStateException.class,
                persistentJdbc::getDataSource
        );
    }

    @Test
    void rejectsSandboxOperationsWithoutTransaction() {

        establish(ExecutionMode.SANDBOX);

        assertThrows(
                IllegalTransactionStateException.class,
                operationalJdbc::getDataSource
        );
    }

    @Test
    void rejectsSandboxOperationsWithoutBoundConnection() {

        establish(ExecutionMode.SANDBOX);

        TransactionContextGuard.enter(sandboxManager);

        TransactionSynchronizationManager
                .setActualTransactionActive(true);

        try {

            assertThrows(
                    IllegalTransactionStateException.class,
                    operationalJdbc::getDataSource
            );

        } finally {

            TransactionSynchronizationManager
                    .setActualTransactionActive(false);

            TransactionContextGuard.exit(sandboxManager);
        }
    }

    @Test
    void rejectsSandboxRoutingDuringOrganizationTransaction() {

        establish(ExecutionMode.ORGANIZATION);

        TransactionContextGuard.enter(organizationManager);

        try {

            TenantContextHolder.clear();

            establish(ExecutionMode.SANDBOX);

            assertThrows(
                    IllegalTransactionStateException.class,
                    operationalJdbc::getDataSource
            );

        } finally {

            TransactionContextGuard.exit(organizationManager);
        }
    }

    @Test
    void rejectsOrganizationRoutingDuringSandboxTransaction() {

        establish(ExecutionMode.SANDBOX);

        TransactionContextGuard.enter(sandboxManager);

        try {

            TenantContextHolder.clear();

            establish(ExecutionMode.ORGANIZATION);

            assertThrows(
                    IllegalTransactionStateException.class,
                    operationalJdbc::getDataSource
            );

        } finally {

            TransactionContextGuard.exit(sandboxManager);
        }
    }

    @Test
    void rejectsPersistentAccessAfterSandboxContextCleared() {

        establish(ExecutionMode.SANDBOX);

        TransactionContextGuard.enter(sandboxManager);

        try {

            TenantContextHolder.clear();

            assertThrows(
                    IllegalTransactionStateException.class,
                    persistentJdbc::getDataSource
            );

        } finally {

            TransactionContextGuard.exit(sandboxManager);
        }
    }

    @Test
    void rejectsOperationalAccessAfterSandboxContextCleared() {

        establish(ExecutionMode.SANDBOX);

        TransactionContextGuard.enter(sandboxManager);

        try {

            TenantContextHolder.clear();

            assertThrows(
                    IllegalTransactionStateException.class,
                    operationalJdbc::getDataSource
            );

        } finally {

            TransactionContextGuard.exit(sandboxManager);
        }
    }

    @Test
    void rejectsPersistentAccessAfterSandboxContextReplacement() {

        establish(ExecutionMode.SANDBOX);

        TransactionContextGuard.enter(sandboxManager);

        try {

            TenantContextHolder.clear();

            establish(ExecutionMode.ORGANIZATION);

            assertThrows(
                    IllegalTransactionStateException.class,
                    persistentJdbc::getDataSource
            );

        } finally {

            TransactionContextGuard.exit(sandboxManager);
        }
    }

    @Test
    void permitsPersistentAccessAfterSandboxGuardCleanup() {

        establish(ExecutionMode.SANDBOX);

        TransactionContextGuard.enter(sandboxManager);

        TransactionContextGuard.exit(sandboxManager);

        TenantContextHolder.clear();

        assertSame(
                organizationDataSource,
                persistentJdbc.getDataSource()
        );
    }

    @Test
    void rejectsIdenticalDatasources() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ExecutionModeJdbcTemplate(
                        organizationDataSource,
                        organizationDataSource,
                        organizationManager,
                        sandboxManager
                )
        );
    }

    @Test
    void rejectsTransactionManagerDatasourceMismatch() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ExecutionModeJdbcTemplate(
                        organizationDataSource,
                        sandboxDataSource,
                        sandboxManager,
                        organizationManager
                )
        );
    }

    private void establish(ExecutionMode mode) {

        TenantContextHolder.establish(
                new TenantContext(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        OrganizationRole.OWNER,
                        Set.of(),
                        mode
                )
        );
    }
}