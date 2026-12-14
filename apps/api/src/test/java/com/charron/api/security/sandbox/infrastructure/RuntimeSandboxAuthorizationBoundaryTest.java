package com.charron.api.security.sandbox.infrastructure;

import com.charron.api.security.authentication.domain.AuthenticationSessionIdentity;
import com.charron.api.security.sandbox.domain.SandboxAuthorizationContext;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.ExecutionMode;
import com.charron.api.security.tenant.domain.TenantContext;
import com.charron.api.security.tenant.infrastructure.TenantAwareTransactionManager;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.charron.api.security.organization.domain.OrganizationRole;

import java.sql.SQLException;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles({
        "test",
        "restricted-runtime",
        "security-test",
        "sandbox-test"
})
class RuntimeSandboxAuthorizationBoundaryTest {

    @Autowired
    @Qualifier("sandboxTransactionManager")
    private TenantAwareTransactionManager sandboxManager;

    @Autowired
    @Qualifier("organizationTransactionManager")
    private TenantAwareTransactionManager organizationManager;

    @AfterEach
    void clearContext() {

        TenantContextHolder.clear();
    }

    @Test
    void missingPersistentEntitlementRejectsSandboxTransaction() {

        TenantContextHolder.establish(randomSandboxContext());

        assertAdmissionDenied();

        assertTransactionCleanup();
    }

    @Test
    void fabricatedPersistentEntitlementRejectsSandboxTransaction() {

        TenantContext context = randomSandboxContext();

        SandboxAuthorizationContext authorization =
                new SandboxAuthorizationContext(
                        new AuthenticationSessionIdentity(
                                UUID.randomUUID(),
                                UUID.randomUUID()
                        ),
                        UUID.randomUUID(),
                        context.userId(),
                        context.organizationId(),
                        context.membershipId()
                );

        TenantContextHolder.establish(context, authorization);

        assertAdmissionDenied();

        assertTransactionCleanup();
    }

    private TenantContext randomSandboxContext() {

        return new TenantContext(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                OrganizationRole.OPERATOR,
                Set.of(),
                ExecutionMode.SANDBOX
        );
    }

    private void assertAdmissionDenied() {

        TransactionTemplate transaction =
                new TransactionTemplate(sandboxManager);

        CannotCreateTransactionException failure =
                assertThrows(
                        CannotCreateTransactionException.class,
                        () -> transaction.executeWithoutResult(
                                status -> fail(
                                        "Unauthorized transaction admitted"
                                )
                        )
                );

        Throwable cause = failure;

        while (cause != null
                && !(cause instanceof SQLException)) {

            cause = cause.getCause();
        }

        assertInstanceOf(SQLException.class, cause);

        assertEquals(
                "42501",
                ((SQLException) cause).getSQLState()
        );
    }

    private void assertTransactionCleanup() {

        assertFalse(
                TransactionSynchronizationManager
                        .isActualTransactionActive()
        );

        assertFalse(
                TransactionSynchronizationManager
                        .isSynchronizationActive()
        );

        assertTrue(
                TransactionSynchronizationManager
                        .getResourceMap()
                        .isEmpty()
        );

        TenantContextHolder.clear();

        TransactionTemplate organizationTransaction =
                new TransactionTemplate(organizationManager);

        assertEquals(
                Boolean.TRUE,
                organizationTransaction.execute(
                        status -> Boolean.TRUE
                )
        );
    }
}