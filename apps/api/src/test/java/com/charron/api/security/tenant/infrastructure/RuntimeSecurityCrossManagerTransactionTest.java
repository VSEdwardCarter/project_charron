package com.charron.api.security.tenant.infrastructure;

import com.charron.api.security.organization.domain.OrganizationRole;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.security.tenant.domain.TenantContext;

import com.zaxxer.hikari.HikariDataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@ActiveProfiles({
        "test",
        "restricted-runtime",
        "security-test"
})
class RuntimeSecurityCrossManagerTransactionTest {

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    @Qualifier("dataSource")
    private HikariDataSource dataSource;

    private HikariDataSource secondaryDataSource;

    private TransactionTemplate primary;

    private TransactionTemplate secondary;

    private JdbcTemplate secondaryJdbc;

    @BeforeEach
    void setUp() {

        secondaryDataSource = new HikariDataSource();

        secondaryDataSource.setJdbcUrl(
                dataSource.getJdbcUrl()
        );

        secondaryDataSource.setUsername(
                dataSource.getUsername()
        );

        secondaryDataSource.setPassword(
                dataSource.getPassword()
        );

        secondaryDataSource.setPoolName(
                "CHARRON-CrossManager-Test"
        );

        secondaryDataSource.setMaximumPoolSize(2);
        secondaryDataSource.setMinimumIdle(0);

        primary = new TransactionTemplate(
                transactionManager
        );

        secondary = new TransactionTemplate(
                new TenantAwareTransactionManager(
                        secondaryDataSource
                )
        );

        secondaryJdbc = new JdbcTemplate(
                secondaryDataSource
        );

        TenantContextHolder.establish(
                new TenantContext(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        OrganizationRole.OWNER,
                        Set.of()
                )
        );
    }

    @AfterEach
    void tearDown() {

        try {

            TenantContextHolder.clear();

        } finally {

            if (secondaryDataSource != null) {

                secondaryDataSource.close();
            }
        }
    }

    @Test
    void rejectsSecondManagerDuringActiveTransaction() {

        primary.executeWithoutResult(outer -> {

            assertThrows(
                    IllegalTransactionStateException.class,
                    () -> secondary.executeWithoutResult(
                            inner -> fail(
                                    "Cross-manager execution must not occur"
                            )
                    )
            );
        });
    }

    @Test
    void rejectsSecondManagerUsingRequiresNew() {

        secondary.setPropagationBehavior(
                TransactionDefinition.PROPAGATION_REQUIRES_NEW
        );

        primary.executeWithoutResult(outer -> {

            assertThrows(
                    IllegalTransactionStateException.class,
                    () -> secondary.executeWithoutResult(
                            inner -> fail(
                                    "Cross-manager REQUIRES_NEW must not occur"
                            )
                    )
            );
        });
    }

    @Test
    void rejectsSecondManagerDuringSuspendedTransaction() {

        TransactionTemplate suspended =
                new TransactionTemplate(transactionManager);

        suspended.setPropagationBehavior(
                TransactionDefinition.PROPAGATION_NOT_SUPPORTED
        );

        primary.executeWithoutResult(outer -> {

            suspended.executeWithoutResult(inner -> {

                assertThrows(
                        IllegalTransactionStateException.class,
                        () -> secondary.executeWithoutResult(
                                status -> fail(
                                        "Suspension must not permit manager switching"
                                )
                        )
                );
            });
        });
    }

    @Test
    void permitsSecondManagerAfterCommit() {

        primary.executeWithoutResult(status -> {

            assertTrue(status.isNewTransaction());
        });

        assertSecondaryTransaction();
    }

    @Test
    void permitsSecondManagerAfterRollback() {

        primary.executeWithoutResult(status -> {

            status.setRollbackOnly();
        });

        assertSecondaryTransaction();
    }

    @Test
    void permitsSecondManagerAfterException() {

        assertThrows(
                IllegalArgumentException.class,
                () -> primary.executeWithoutResult(status -> {

                    throw new IllegalArgumentException(
                            "Intentional transaction failure"
                    );
                })
        );

        assertSecondaryTransaction();
    }

    @Test
    void permitsPrimaryManagerAfterSecondaryCompletion() {

        assertSecondaryTransaction();

        primary.executeWithoutResult(status -> {

            assertTrue(status.isNewTransaction());
        });
    }

    @Test
    void rejectedCrossManagerAttemptDoesNotReleaseOwnership() {

        primary.executeWithoutResult(outer -> {

            for (int attempt = 0; attempt < 2; attempt++) {

                assertThrows(
                        IllegalTransactionStateException.class,
                        () -> secondary.executeWithoutResult(
                                inner -> fail(
                                        "Transaction ownership must remain protected"
                                )
                        )
                );
            }
        });

        assertSecondaryTransaction();
    }

    private void assertSecondaryTransaction() {

        secondary.executeWithoutResult(status -> {

            assertTrue(status.isNewTransaction());

            assertEquals(
                    TenantContextHolder.requireContext()
                            .organizationId()
                            .toString(),

                    secondaryJdbc.queryForObject(
                            """
                            SELECT current_setting(
                                'charron.organization_id',
                                true
                            )
                            """,
                            String.class
                    )
            );
        });
    }
}