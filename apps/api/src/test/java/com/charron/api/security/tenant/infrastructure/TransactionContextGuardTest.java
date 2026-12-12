package com.charron.api.security.tenant.infrastructure;

import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.ExecutionMode;
import com.charron.api.security.tenant.domain.TenantContext;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.IllegalTransactionStateException;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class TransactionContextGuardTest {

    private final Object firstManager = new Object();

    private final Object secondManager = new Object();

    @AfterEach
    void tearDown() {

        TenantContextHolder.clear();
    }

    @Test
    void permitsInitialTransaction() {

        TenantContextHolder.establish(context());

        assertDoesNotThrow(() ->
                TransactionContextGuard.enter(firstManager)
        );

        TransactionContextGuard.exit(firstManager);
    }

    @Test
    void rejectsDifferentTransactionManager() {

        TenantContextHolder.establish(context());

        TransactionContextGuard.enter(firstManager);

        try {

            assertThrows(
                    IllegalTransactionStateException.class,
                    () -> TransactionContextGuard.enter(secondManager)
            );

        } finally {

            TransactionContextGuard.exit(firstManager);
        }
    }

    @Test
    void permitsSameManagerWithMatchingContext() {

        TenantContextHolder.establish(context());

        TransactionContextGuard.enter(firstManager);

        try {

            assertDoesNotThrow(() ->
                    TransactionContextGuard.enter(firstManager)
            );

            TransactionContextGuard.exit(firstManager);

        } finally {

            TransactionContextGuard.exit(firstManager);
        }
    }

    @Test
    void preservesOwnershipUntilFinalExit() {

        TenantContextHolder.establish(context());

        TransactionContextGuard.enter(firstManager);
        TransactionContextGuard.enter(firstManager);

        TransactionContextGuard.exit(firstManager);

        try {

            assertThrows(
                    IllegalTransactionStateException.class,
                    () -> TransactionContextGuard.enter(secondManager)
            );

        } finally {

            TransactionContextGuard.exit(firstManager);
        }

        TransactionContextGuard.enter(secondManager);
        TransactionContextGuard.exit(secondManager);
    }

    @Test
    void rejectsChangedTenantContext() {

        TenantContext original = context();

        TenantContextHolder.establish(original);

        TransactionContextGuard.enter(firstManager);

        try {

            TenantContextHolder.clear();
            TenantContextHolder.establish(context());

            assertThrows(
                    IllegalTransactionStateException.class,
                    () -> TransactionContextGuard.validate(firstManager)
            );

        } finally {

            TransactionContextGuard.exit(firstManager);
        }
    }

    @Test
    void rejectsChangedExecutionMode() {

        TenantContext original = context();

        TenantContextHolder.establish(original);

        TransactionContextGuard.enter(firstManager);

        try {

            TenantContextHolder.clear();

            TenantContextHolder.establish(
                    new TenantContext(
                            original.userId(),
                            original.organizationId(),
                            original.membershipId(),
                            original.role(),
                            original.permissions(),
                            ExecutionMode.SANDBOX
                    )
            );

            assertThrows(
                    IllegalTransactionStateException.class,
                    () -> TransactionContextGuard.validate(firstManager)
            );

        } finally {

            TransactionContextGuard.exit(firstManager);
        }
    }

    @Test
    void rejectsMissingTenantContext() {

        TenantContextHolder.establish(context());

        TransactionContextGuard.enter(firstManager);

        try {

            TenantContextHolder.clear();

            assertThrows(
                    IllegalTransactionStateException.class,
                    () -> TransactionContextGuard.validate(firstManager)
            );

        } finally {

            TransactionContextGuard.exit(firstManager);
        }
    }

    @Test
    void permitsContextFreeTransaction() {

        TransactionContextGuard.enter(firstManager);

        try {

            assertDoesNotThrow(() ->
                    TransactionContextGuard.validate(firstManager)
            );

        } finally {

            TransactionContextGuard.exit(firstManager);
        }
    }

    @Test
    void rejectsTenantIntroductionDuringContextFreeTransaction() {

        TransactionContextGuard.enter(firstManager);

        try {

            TenantContextHolder.establish(context());

            assertThrows(
                    IllegalTransactionStateException.class,
                    () -> TransactionContextGuard.validate(firstManager)
            );

        } finally {

            TransactionContextGuard.exit(firstManager);
        }
    }

    @Test
    void rejectsExitByDifferentManager() {

        TransactionContextGuard.enter(firstManager);

        try {

            assertThrows(
                    IllegalTransactionStateException.class,
                    () -> TransactionContextGuard.exit(secondManager)
            );

            assertDoesNotThrow(() ->
                    TransactionContextGuard.validate(firstManager)
            );

        } finally {

            TransactionContextGuard.exit(firstManager);
        }
    }

    @Test
    void permitsIndependentManagerAfterCleanup() {

        TransactionContextGuard.enter(firstManager);
        TransactionContextGuard.exit(firstManager);

        TransactionContextGuard.enter(secondManager);
        TransactionContextGuard.exit(secondManager);
    }

    @Test
    void isolatesTransactionOwnershipBetweenThreads()
            throws Exception {

        TenantContextHolder.establish(context());

        TransactionContextGuard.enter(firstManager);

        try (var executor =
                     Executors.newSingleThreadExecutor()) {

            var result = executor.submit(() -> {

                TenantContextHolder.establish(context());

                try {

                    TransactionContextGuard.enter(secondManager);

                    try {

                        TransactionContextGuard.validate(secondManager);

                        return true;

                    } finally {

                        TransactionContextGuard.exit(secondManager);
                    }

                } finally {

                    TenantContextHolder.clear();
                }
            });

            assertTrue(result.get(5, TimeUnit.SECONDS));

            assertDoesNotThrow(() ->
                    TransactionContextGuard.validate(firstManager)
            );

        } finally {

            TransactionContextGuard.exit(firstManager);
        }
    }

    @Test
    void rejectsExitWithoutEstablishedOwnership() {

        assertThrows(
                IllegalTransactionStateException.class,
                () -> TransactionContextGuard.exit(firstManager)
        );
    }

    private TenantContext context() {

        return new TenantContext(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                OrganizationRole.OWNER,
                Set.of()
        );
    }
}