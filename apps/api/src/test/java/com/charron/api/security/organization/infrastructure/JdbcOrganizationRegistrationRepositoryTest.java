package com.charron.api.security.organization.infrastructure;

import com.charron.api.security.organization.domain.Organization;
import com.charron.api.security.organization.domain.OrganizationRegistration;
import com.charron.api.security.organization.domain.OrganizationStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class JdbcOrganizationRegistrationRepositoryTest {

    @Autowired
    private JdbcOrganizationRegistrationRepository repository;

    @Autowired
    private JdbcOrganizationRepository organizationRepository;

    private static final Instant CREATED_AT =
            Instant.parse("2026-12-04T12:00:00Z");

    private static final Instant UPDATED_AT =
            CREATED_AT.plusSeconds(60);

    @Test
    void insertsAndRetrievesRegistration() {

        Organization organization = createOrganization();

        OrganizationRegistration registration =
                createRegistration(
                        organization.id(),
                        "USDOT",
                        "1234567",
                        "FMCSA"
                );

        repository.insert(registration);

        assertEquals(
                registration,
                repository.findById(
                        organization.id(),
                        registration.id()
                ).orElseThrow()
        );
    }

    @Test
    void supportsMultipleRegistrations() {

        Organization organization = createOrganization();

        OrganizationRegistration usdot =
                createRegistration(
                        organization.id(),
                        "USDOT",
                        "1234567",
                        "FMCSA"
                );

        OrganizationRegistration mc =
                createRegistration(
                        organization.id(),
                        "MC",
                        "7654321",
                        "MANUAL"
                );

        repository.insert(usdot);
        repository.insert(mc);

        assertEquals(
                List.of(mc, usdot),
                repository.findByOrganizationId(
                        organization.id()
                )
        );
    }

    @Test
    void returnsEmptyForUnknownRegistration() {

        Organization organization = createOrganization();

        assertTrue(
                repository.findById(
                        organization.id(),
                        UUID.randomUUID()
                ).isEmpty()
        );
    }

    @Test
    void returnsEmptyListForUnknownOrganization() {

        assertTrue(
                repository.findByOrganizationId(
                        UUID.randomUUID()
                ).isEmpty()
        );
    }

    @Test
    void returnsEmptyListForOrganizationWithoutRegistrations() {

        Organization organization = createOrganization();

        assertTrue(
                repository.findByOrganizationId(
                        organization.id()
                ).isEmpty()
        );
    }

    @Test
    void registrationLookupExcludesOtherOrganizations() {

        Organization first = createOrganization();
        Organization second = createOrganization();

        OrganizationRegistration registration =
                createRegistration(
                        first.id(),
                        "USDOT",
                        "1234567",
                        "FMCSA"
                );

        repository.insert(registration);

        assertTrue(
                repository.findById(
                        second.id(),
                        registration.id()
                ).isEmpty()
        );

        assertEquals(
                registration,
                repository.findById(
                        first.id(),
                        registration.id()
                ).orElseThrow()
        );
    }

    @Test
    void organizationLookupExcludesOtherOrganizations() {

        Organization first = createOrganization();
        Organization second = createOrganization();

        OrganizationRegistration firstRegistration =
                createRegistration(
                        first.id(),
                        "USDOT",
                        "1234567",
                        "FMCSA"
                );

        OrganizationRegistration secondRegistration =
                createRegistration(
                        second.id(),
                        "USDOT",
                        "7654321",
                        "FMCSA"
                );

        repository.insert(firstRegistration);
        repository.insert(secondRegistration);

        assertEquals(
                List.of(firstRegistration),
                repository.findByOrganizationId(first.id())
        );

        assertEquals(
                List.of(secondRegistration),
                repository.findByOrganizationId(second.id())
        );
    }

    @Test
    void permitsSameExternalIdentifierAcrossOrganizations() {

        Organization first = createOrganization();
        Organization second = createOrganization();

        OrganizationRegistration firstRegistration =
                createRegistration(
                        first.id(),
                        "USDOT",
                        "1234567",
                        "FMCSA"
                );

        OrganizationRegistration secondRegistration =
                createRegistration(
                        second.id(),
                        "USDOT",
                        "1234567",
                        "FMCSA"
                );

        repository.insert(firstRegistration);
        repository.insert(secondRegistration);

        assertEquals(
                List.of(firstRegistration),
                repository.findByOrganizationId(first.id())
        );

        assertEquals(
                List.of(secondRegistration),
                repository.findByOrganizationId(second.id())
        );
    }

    @Test
    void rejectsDuplicateRegistrationId() {

        Organization organization = createOrganization();

        OrganizationRegistration first =
                createRegistration(
                        organization.id(),
                        "USDOT",
                        "1234567",
                        "FMCSA"
                );

        repository.insert(first);

        OrganizationRegistration duplicate =
                new OrganizationRegistration(
                        first.id(),
                        organization.id(),
                        "MC",
                        "7654321",
                        "MANUAL",
                        CREATED_AT,
                        UPDATED_AT
                );

        assertThrows(
                DataIntegrityViolationException.class,
                () -> repository.insert(duplicate)
        );
    }

    @Test
    void rejectsDuplicateExternalRegistrationWithinOrganization() {

        Organization organization = createOrganization();

        OrganizationRegistration first =
                createRegistration(
                        organization.id(),
                        "USDOT",
                        "1234567",
                        "FMCSA"
                );

        OrganizationRegistration duplicate =
                createRegistration(
                        organization.id(),
                        "USDOT",
                        "1234567",
                        "MANUAL"
                );

        repository.insert(first);

        assertThrows(
                DataIntegrityViolationException.class,
                () -> repository.insert(duplicate)
        );
    }

    @Test
    void rejectsRegistrationForUnknownOrganization() {

        OrganizationRegistration registration =
                createRegistration(
                        UUID.randomUUID(),
                        "USDOT",
                        "1234567",
                        "FMCSA"
                );

        assertThrows(
                DataIntegrityViolationException.class,
                () -> repository.insert(registration)
        );
    }

    @Test
    void rejectsNullRegistrationInsertion() {

        assertThrows(
                NullPointerException.class,
                () -> repository.insert(null)
        );
    }

    @Test
    void rejectsNullOrganizationIdLookup() {

        assertThrows(
                NullPointerException.class,
                () -> repository.findByOrganizationId(null)
        );
    }

    @Test
    void rejectsNullOrganizationIdInRegistrationLookup() {

        assertThrows(
                NullPointerException.class,
                () -> repository.findById(
                        null,
                        UUID.randomUUID()
                )
        );
    }

    @Test
    void rejectsNullRegistrationIdLookup() {

        assertThrows(
                NullPointerException.class,
                () -> repository.findById(
                        UUID.randomUUID(),
                        null
                )
        );
    }

    private Organization createOrganization() {

        Organization organization = new Organization(
                UUID.randomUUID(),
                "Registration Repository Test Logistics",
                OrganizationStatus.ACTIVE,
                CREATED_AT,
                UPDATED_AT
        );

        organizationRepository.insert(organization);

        return organization;
    }

    private OrganizationRegistration createRegistration(
            UUID organizationId,
            String registrationType,
            String registrationValue,
            String source
    ) {

        return new OrganizationRegistration(
                UUID.randomUUID(),
                organizationId,
                registrationType,
                registrationValue,
                source,
                CREATED_AT,
                UPDATED_AT
        );
    }
}