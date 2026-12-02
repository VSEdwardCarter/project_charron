package com.charron.api.security.organization.infrastructure;

import com.charron.api.security.organization.domain.Organization;
import com.charron.api.security.organization.domain.OrganizationStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class JdbcOrganizationRepositoryTest {

    @Autowired
    private JdbcOrganizationRepository repository;

    private static final Instant CREATED_AT =
            Instant.parse("2026-11-30T12:00:00Z");

    private static final Instant UPDATED_AT =
            CREATED_AT.plusSeconds(60);

    @Test
    void insertsAndRetrievesOrganization() {

        Organization organization =
                createOrganization(OrganizationStatus.ACTIVE);

        repository.insert(organization);

        Organization restored =
                repository.findById(organization.id())
                        .orElseThrow();

        assertEquals(organization, restored);
        assertTrue(restored.isActive());
    }

    @Test
    void returnsEmptyForUnknownOrganizationId() {

        assertTrue(
                repository.findById(
                        UUID.randomUUID()
                ).isEmpty()
        );
    }

    @Test
    void preservesSuspendedOrganizationStatus() {

        Organization organization =
                createOrganization(
                        OrganizationStatus.SUSPENDED
                );

        repository.insert(organization);

        Organization restored =
                repository.findById(organization.id())
                        .orElseThrow();

        assertEquals(
                OrganizationStatus.SUSPENDED,
                restored.status()
        );

        assertFalse(restored.isActive());
    }

    @Test
    void preservesDeactivatedOrganizationStatus() {

        Organization organization =
                createOrganization(
                        OrganizationStatus.DEACTIVATED
                );

        repository.insert(organization);

        Organization restored =
                repository.findById(organization.id())
                        .orElseThrow();

        assertEquals(
                OrganizationStatus.DEACTIVATED,
                restored.status()
        );

        assertFalse(restored.isActive());
    }

    @Test
    void permitsDifferentOrganizationsWithSameName() {

        Organization first = new Organization(
                UUID.randomUUID(),
                "Example Logistics",
                OrganizationStatus.ACTIVE,
                CREATED_AT,
                UPDATED_AT
        );

        Organization second = new Organization(
                UUID.randomUUID(),
                "Example Logistics",
                OrganizationStatus.ACTIVE,
                CREATED_AT,
                UPDATED_AT
        );

        repository.insert(first);
        repository.insert(second);

        assertEquals(
                first,
                repository.findById(first.id())
                        .orElseThrow()
        );

        assertEquals(
                second,
                repository.findById(second.id())
                        .orElseThrow()
        );

        assertNotEquals(first.id(), second.id());
    }

    @Test
    void rejectsDuplicateOrganizationId() {

        Organization organization =
                createOrganization(OrganizationStatus.ACTIVE);

        repository.insert(organization);

        Organization duplicate = new Organization(
                organization.id(),
                "Different Organization Name",
                OrganizationStatus.ACTIVE,
                CREATED_AT,
                UPDATED_AT
        );

        assertThrows(
                DataIntegrityViolationException.class,
                () -> repository.insert(duplicate)
        );
    }

    @Test
    void rejectsNullOrganizationInsertion() {

        assertThrows(
                NullPointerException.class,
                () -> repository.insert(null)
        );
    }

    @Test
    void rejectsNullOrganizationIdLookup() {

        assertThrows(
                NullPointerException.class,
                () -> repository.findById(null)
        );
    }

    private Organization createOrganization(
            OrganizationStatus status
    ) {

        return new Organization(
                UUID.randomUUID(),
                "Repository Test Logistics",
                status,
                CREATED_AT,
                UPDATED_AT
        );
    }
}