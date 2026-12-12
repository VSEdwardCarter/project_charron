package com.charron.api.security.tenant.application;

import com.charron.api.security.organization.domain.OrganizationPermission;
import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.tenant.domain.ExecutionMode;
import com.charron.api.security.tenant.domain.TenantContext;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class TenantContextHolderTest {

    @AfterEach
    void tearDown() {

        TenantContextHolder.clear();
    }

    @Test
    void contextIsInitiallyEmpty() {

        assertTrue(
                TenantContextHolder.current().isEmpty()
        );
    }

    @Test
    void establishesAndRetrievesContext() {

        TenantContext context = createContext();

        TenantContextHolder.establish(context);

        assertEquals(
                context,
                TenantContextHolder.requireContext()
        );
    }

    @Test
    void rejectsMissingRequiredContext() {

        assertThrows(
                AccessDeniedException.class,
                TenantContextHolder::requireContext
        );
    }

    @Test
    void rejectsNullContext() {

        assertThrows(
                NullPointerException.class,
                () -> TenantContextHolder.establish(null)
        );

        assertTrue(
                TenantContextHolder.current().isEmpty()
        );
    }

    @Test
    void rejectsReplacingEstablishedContext() {

        TenantContext original = createContext();

        TenantContextHolder.establish(original);

        assertThrows(
                IllegalStateException.class,
                () -> TenantContextHolder.establish(
                        createContext()
                )
        );

        assertEquals(
                original,
                TenantContextHolder.requireContext()
        );
    }

    @Test
    void clearsEstablishedContext() {

        TenantContextHolder.establish(createContext());

        TenantContextHolder.clear();

        assertTrue(
                TenantContextHolder.current().isEmpty()
        );
    }

    @Test
    void permitsNewContextAfterCleanup() {

        TenantContextHolder.establish(createContext());

        TenantContextHolder.clear();

        TenantContext replacement = createContext();

        TenantContextHolder.establish(replacement);

        assertEquals(
                replacement,
                TenantContextHolder.requireContext()
        );
    }

    @Test
    void isolatesContextsBetweenThreads() throws Exception {

        TenantContext original = createContext();
        TenantContext concurrent = createContext();

        TenantContextHolder.establish(original);

        try (var executor =
                     Executors.newSingleThreadExecutor()) {

            var result = executor.submit(() -> {

                assertTrue(
                        TenantContextHolder.current().isEmpty()
                );

                try {

                    TenantContextHolder.establish(concurrent);

                    return TenantContextHolder.requireContext();

                } finally {

                    TenantContextHolder.clear();
                }
            });

            assertEquals(
                    concurrent,
                    result.get(5, TimeUnit.SECONDS)
            );

            assertEquals(
                    original,
                    TenantContextHolder.requireContext()
            );
        }
    }

    @Test
    void reusedThreadDoesNotRetainClearedContext()
            throws Exception {

        try (var executor =
                     Executors.newSingleThreadExecutor()) {

            executor.submit(() -> {

                try {

                    TenantContextHolder.establish(
                            createContext()
                    );

                } finally {

                    TenantContextHolder.clear();
                }

            }).get(5, TimeUnit.SECONDS);

            var result = executor.submit(() ->
                    TenantContextHolder.current().isEmpty()
            );

            assertTrue(
                    result.get(5, TimeUnit.SECONDS)
            );
        }
    }

    @Test
    void defaultsToOrganizationExecutionMode() {

        TenantContext context = createContext();

        assertEquals(
                ExecutionMode.ORGANIZATION,
                context.executionMode()
        );

        assertFalse(context.isSandbox());
    }

    @Test
    void establishesExplicitSandboxContext() {

        TenantContext original = createContext();

        TenantContext sandbox = new TenantContext(
                original.userId(),
                original.organizationId(),
                original.membershipId(),
                original.role(),
                original.permissions(),
                ExecutionMode.SANDBOX
        );

        TenantContextHolder.establish(sandbox);

        assertEquals(
                ExecutionMode.SANDBOX,
                TenantContextHolder.requireContext().executionMode()
        );

        assertTrue(
                TenantContextHolder.requireContext().isSandbox()
        );
    }

    @Test
    void rejectsNullExecutionMode() {

        TenantContext original = createContext();

        assertThrows(
                NullPointerException.class,
                () -> new TenantContext(
                        original.userId(),
                        original.organizationId(),
                        original.membershipId(),
                        original.role(),
                        original.permissions(),
                        null
                )
        );
    }

    private TenantContext createContext() {

        return new TenantContext(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                OrganizationRole.VIEWER,
                Set.of(
                        OrganizationPermission.READ_OPERATIONAL_DATA
                )
        );
    }
}