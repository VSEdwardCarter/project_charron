package com.charron.api.security.sandbox.infrastructure;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class SyntheticDatasetRepositoryTest {

    private static final UUID ORGANIZATION_A =
            UUID.fromString(
                    "11111111-1111-4111-8111-111111111111"
            );

    private static final UUID ORGANIZATION_B =
            UUID.fromString(
                    "22222222-2222-4222-8222-222222222222"
            );

    private static final UUID TEMPLATE =
            UUID.fromString(
                    "33333333-3333-4333-8333-333333333333"
            );

    @Test
    void identifierRemappingIsDeterministic() {

        UUID first =
                SyntheticDatasetRepository.remapIdentifier(
                        ORGANIZATION_A,
                        TEMPLATE
                );

        UUID second =
                SyntheticDatasetRepository.remapIdentifier(
                        ORGANIZATION_A,
                        TEMPLATE
                );

        assertEquals(first, second);
    }

    @Test
    void differentOrganizationsReceiveDifferentIdentifiers() {

        UUID first =
                SyntheticDatasetRepository.remapIdentifier(
                        ORGANIZATION_A,
                        TEMPLATE
                );

        UUID second =
                SyntheticDatasetRepository.remapIdentifier(
                        ORGANIZATION_B,
                        TEMPLATE
                );

        assertNotEquals(first, second);
    }

    @Test
    void mappedIdentifierDiffersFromTemplateIdentifier() {

        assertNotEquals(
                TEMPLATE,
                SyntheticDatasetRepository.remapIdentifier(
                        ORGANIZATION_A,
                        TEMPLATE
                )
        );
    }

    @Test
    void differentTemplatesReceiveDifferentIdentifiers() {

        UUID secondTemplate = UUID.randomUUID();

        assertNotEquals(
                SyntheticDatasetRepository.remapIdentifier(
                        ORGANIZATION_A,
                        TEMPLATE
                ),
                SyntheticDatasetRepository.remapIdentifier(
                        ORGANIZATION_A,
                        secondTemplate
                )
        );
    }

    @Test
    void completeDatasetHasNoRemappedIdentifierCollisions() {

        SyntheticDataset dataset =
                SyntheticDataset.load();

        Set<UUID> organizationA = new HashSet<>();
        Set<UUID> organizationB = new HashSet<>();

        for (SyntheticDataset.Table table
                : SyntheticDataset.Table.values()) {

            /*
             * Equipment specifications intentionally reuse
             * equipment identifiers as their primary keys.
             */
            if (table == SyntheticDataset.Table
                    .EQUIPMENT_SPECIFICATIONS) {

                continue;
            }

            for (var row : dataset.rows(table)) {

                UUID templateId =
                        UUID.fromString(row.getFirst());

                assertTrue(
                        organizationA.add(
                                SyntheticDatasetRepository
                                        .remapIdentifier(
                                                ORGANIZATION_A,
                                                templateId
                                        )
                        )
                );

                assertTrue(
                        organizationB.add(
                                SyntheticDatasetRepository
                                        .remapIdentifier(
                                                ORGANIZATION_B,
                                                templateId
                                        )
                        )
                );
            }
        }

        assertEquals(13923, organizationA.size());
        assertEquals(13923, organizationB.size());

        assertTrue(
                java.util.Collections.disjoint(
                        organizationA,
                        organizationB
                )
        );
    }

    @Test
    void remappingRejectsMissingIdentifiers() {

        assertThrows(
                NullPointerException.class,
                () -> SyntheticDatasetRepository
                        .remapIdentifier(
                                null,
                                TEMPLATE
                        )
        );

        assertThrows(
                NullPointerException.class,
                () -> SyntheticDatasetRepository
                        .remapIdentifier(
                                ORGANIZATION_A,
                                null
                        )
        );
    }
}