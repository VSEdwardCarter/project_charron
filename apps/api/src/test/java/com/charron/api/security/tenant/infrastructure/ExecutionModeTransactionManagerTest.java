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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.DefaultTransactionDefinition;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ExecutionModeTransactionManagerTest {

    private PlatformTransactionManager organizationManager;

    private PlatformTransactionManager sandboxManager;

    private TransactionStatus organizationStatus;

    private TransactionStatus sandboxStatus;

    private ExecutionModeTransactionManager routingManager;

    private DefaultTransactionDefinition definition;

    @BeforeEach
    void setUp() {

        organizationManager =
                mock(PlatformTransactionManager.class);

        sandboxManager =
                mock(PlatformTransactionManager.class);

        organizationStatus =
                mock(TransactionStatus.class);

        sandboxStatus =
                mock(TransactionStatus.class);

        definition = new DefaultTransactionDefinition();

        when(organizationManager.getTransaction(definition))
                .thenReturn(organizationStatus);

        when(sandboxManager.getTransaction(definition))
                .thenReturn(sandboxStatus);

        routingManager = new ExecutionModeTransactionManager(
                organizationManager,
                sandboxManager
        );
    }

    @AfterEach
    void tearDown() {

        TenantContextHolder.clear();
    }

    @Test
    void routesOrganizationContextToOrganizationManager() {

        establish(ExecutionMode.ORGANIZATION);

        TransactionStatus status =
                routingManager.getTransaction(definition);

        routingManager.commit(status);

        verify(organizationManager).getTransaction(definition);
        verify(organizationManager).commit(organizationStatus);

        verifyNoInteractions(sandboxManager);
    }

    @Test
    void routesSandboxContextToSandboxManager() {

        establish(ExecutionMode.SANDBOX);

        TransactionStatus status =
                routingManager.getTransaction(definition);

        routingManager.commit(status);

        verify(sandboxManager).getTransaction(definition);
        verify(sandboxManager).commit(sandboxStatus);

        verifyNoInteractions(organizationManager);
    }

    @Test
    void routesContextFreeExecutionToOrganizationManager() {

        TransactionStatus status =
                routingManager.getTransaction(definition);

        routingManager.commit(status);

        verify(organizationManager).getTransaction(definition);
        verify(organizationManager).commit(organizationStatus);

        verifyNoInteractions(sandboxManager);
    }

    @Test
    void commitUsesOriginalTransactionManager() {

        establish(ExecutionMode.ORGANIZATION);

        TransactionStatus status =
                routingManager.getTransaction(definition);

        TenantContextHolder.clear();

        establish(ExecutionMode.SANDBOX);

        routingManager.commit(status);

        verify(organizationManager).commit(organizationStatus);

        verifyNoInteractions(sandboxManager);
    }

    @Test
    void rollbackUsesOriginalTransactionManager() {

        establish(ExecutionMode.SANDBOX);

        TransactionStatus status =
                routingManager.getTransaction(definition);

        TenantContextHolder.clear();

        establish(ExecutionMode.ORGANIZATION);

        routingManager.rollback(status);

        verify(sandboxManager).rollback(sandboxStatus);

        verifyNoInteractions(organizationManager);
    }

    @Test
    void sandboxTransactionFailureDoesNotFallBack() {

        establish(ExecutionMode.SANDBOX);

        when(sandboxManager.getTransaction(definition))
                .thenThrow(
                        new IllegalTransactionStateException(
                                "Sandbox unavailable"
                        )
                );

        assertThrows(
                IllegalTransactionStateException.class,
                () -> routingManager.getTransaction(definition)
        );

        verifyNoInteractions(organizationManager);
    }

    @Test
    void rejectsForeignTransactionStatus() {

        assertThrows(
                IllegalTransactionStateException.class,
                () -> routingManager.commit(organizationStatus)
        );

        assertThrows(
                IllegalTransactionStateException.class,
                () -> routingManager.rollback(sandboxStatus)
        );

        verifyNoInteractions(
                organizationManager,
                sandboxManager
        );
    }

    @Test
    void rejectsStatusFromAnotherRoutingManager() {

        ExecutionModeTransactionManager other =
                new ExecutionModeTransactionManager(
                        organizationManager,
                        sandboxManager
                );

        TransactionStatus status =
                other.getTransaction(definition);

        assertThrows(
                IllegalTransactionStateException.class,
                () -> routingManager.commit(status)
        );

        assertThrows(
                IllegalTransactionStateException.class,
                () -> routingManager.rollback(status)
        );

        other.rollback(status);

        verify(organizationManager).rollback(organizationStatus);
    }

    @Test
    void delegatesRollbackOnlyState() {

        establish(ExecutionMode.SANDBOX);

        TransactionStatus status =
                routingManager.getTransaction(definition);

        status.setRollbackOnly();

        verify(sandboxStatus).setRollbackOnly();

        when(sandboxStatus.isRollbackOnly())
                .thenReturn(true);

        assertTrue(status.isRollbackOnly());
    }

    @Test
    void delegatesSavepointOperations() {

        TransactionStatus status =
                routingManager.getTransaction(definition);

        Object savepoint = new Object();

        when(organizationStatus.createSavepoint())
                .thenReturn(savepoint);

        assertSame(savepoint, status.createSavepoint());

        status.rollbackToSavepoint(savepoint);
        status.releaseSavepoint(savepoint);

        verify(organizationStatus)
                .rollbackToSavepoint(savepoint);

        verify(organizationStatus)
                .releaseSavepoint(savepoint);
    }

    @Test
    void rejectsIdenticalTransactionManagers() {

        assertThrows(
                IllegalArgumentException.class,
                () -> new ExecutionModeTransactionManager(
                        organizationManager,
                        organizationManager
                )
        );
    }

    @Test
    void rejectsMissingTransactionManagers() {

        assertThrows(
                NullPointerException.class,
                () -> new ExecutionModeTransactionManager(
                        null,
                        sandboxManager
                )
        );

        assertThrows(
                NullPointerException.class,
                () -> new ExecutionModeTransactionManager(
                        organizationManager,
                        null
                )
        );
    }

    @Test
    void sandboxConnectionFailureDoesNotAccessPersistentDatabase()
            throws Exception {

        javax.sql.DataSource persistentDataSource =
                mock(javax.sql.DataSource.class);

        javax.sql.DataSource sandboxDataSource =
                mock(javax.sql.DataSource.class);

        when(sandboxDataSource.getConnection())
                .thenThrow(
                        new java.sql.SQLException(
                                "Intentional sandbox connection failure"
                        )
                );

        TenantAwareTransactionManager persistentManager =
                new TenantAwareTransactionManager(
                        persistentDataSource,
                        ExecutionMode.ORGANIZATION
                );

        SandboxTransactionAuthorizer sandboxAuthorizer =
                mock(SandboxTransactionAuthorizer.class);

        TenantAwareTransactionManager unavailableSandboxManager =
                new TenantAwareTransactionManager(
                        sandboxDataSource,
                        ExecutionMode.SANDBOX,
                        sandboxAuthorizer
                );

        ExecutionModeTransactionManager routing =
                new ExecutionModeTransactionManager(
                        persistentManager,
                        unavailableSandboxManager
                );

        establish(ExecutionMode.SANDBOX);

        assertThrows(
                org.springframework.transaction
                        .CannotCreateTransactionException.class,
                () -> routing.getTransaction(definition)
        );

        verify(sandboxDataSource).getConnection();

        verifyNoInteractions(persistentDataSource);
        verifyNoInteractions(sandboxAuthorizer);

        TenantContextHolder.clear();

        establish(ExecutionMode.ORGANIZATION);

        assertDoesNotThrow(() ->
                TransactionContextGuard.validate(
                        persistentManager
                )
        );
    }

    @Test
    void rejectsSandboxManagerWithoutProtectedAuthorizer() {

        javax.sql.DataSource dataSource =
                mock(javax.sql.DataSource.class);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> new TenantAwareTransactionManager(
                        dataSource,
                        ExecutionMode.SANDBOX
                )
        );

        assertEquals(
                "Sandbox transaction authorization is required",
                exception.getMessage()
        );

        verifyNoInteractions(dataSource);
    }

    @Test
    void rejectsSandboxAuthorizerForOrganizationManager() {

        javax.sql.DataSource dataSource =
                mock(javax.sql.DataSource.class);

        SandboxTransactionAuthorizer sandboxAuthorizer =
                mock(SandboxTransactionAuthorizer.class);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> new TenantAwareTransactionManager(
                        dataSource,
                        ExecutionMode.ORGANIZATION,
                        sandboxAuthorizer
                )
        );

        assertEquals(
                "Organization transactions cannot use sandbox authorization",
                exception.getMessage()
        );

        verifyNoInteractions(dataSource, sandboxAuthorizer);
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