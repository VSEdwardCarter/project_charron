package com.charron.api.security.organization.infrastructure;

import com.charron.api.security.organization.domain.Organization;
import com.charron.api.security.organization.domain.OrganizationProfile;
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
class JdbcOrganizationProfileRepositoryTest {

    @Autowired
    private JdbcOrganizationProfileRepository repository;

    @Autowired
    private JdbcOrganizationRepository organizationRepository;

    private static final Instant CREATED_AT =
            Instant.parse("2026-12-04T12:00:00Z");

    private static final Instant UPDATED_AT =
            CREATED_AT.plusSeconds(60);

    @Test
    void insertsAndRetrievesCompleteProfile() {

        Organization organization = createOrganization();

        OrganizationProfile profile =
                createProfile(organization.id());

        repository.insert(profile);

        OrganizationProfile restored =
                repository.findByOrganizationId(
                        organization.id()
                ).orElseThrow();

        assertEquals(profile, restored);
    }

    @Test
    void preservesMissingOptionalAttributes() {

        Organization organization = createOrganization();

        OrganizationProfile profile =
                new OrganizationProfile(
                        organization.id(),
                        "Example Logistics LLC",
                        null,
                        null,
                        "US",
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        CREATED_AT,
                        UPDATED_AT
                );

        repository.insert(profile);

        assertEquals(
                profile,
                repository.findByOrganizationId(
                        organization.id()
                ).orElseThrow()
        );
    }

    @Test
    void returnsEmptyForUnknownOrganization() {

        assertTrue(
                repository.findByOrganizationId(
                        UUID.randomUUID()
                ).isEmpty()
        );
    }

    @Test
    void returnsEmptyForOrganizationWithoutProfile() {

        Organization organization = createOrganization();

        assertTrue(
                repository.findByOrganizationId(
                        organization.id()
                ).isEmpty()
        );
    }

    @Test
    void keepsOrganizationProfilesSeparate() {

        Organization first = createOrganization();
        Organization second = createOrganization();

        OrganizationProfile firstProfile =
                createProfile(first.id());

        OrganizationProfile secondProfile =
                createProfile(second.id());

        repository.insert(firstProfile);
        repository.insert(secondProfile);

        assertEquals(
                firstProfile,
                repository.findByOrganizationId(
                        first.id()
                ).orElseThrow()
        );

        assertEquals(
                secondProfile,
                repository.findByOrganizationId(
                        second.id()
                ).orElseThrow()
        );
    }

    @Test
    void rejectsDuplicateOrganizationProfile() {

        Organization organization = createOrganization();

        OrganizationProfile profile =
                createProfile(organization.id());

        repository.insert(profile);

        assertThrows(
                DataIntegrityViolationException.class,
                () -> repository.insert(profile)
        );
    }

    @Test
    void rejectsProfileForUnknownOrganization() {

        OrganizationProfile profile =
                createProfile(UUID.randomUUID());

        assertThrows(
                DataIntegrityViolationException.class,
                () -> repository.insert(profile)
        );
    }

    @Test
    void rejectsNullProfileInsertion() {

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

    private Organization createOrganization() {

        Organization organization = new Organization(
                UUID.randomUUID(),
                "Profile Repository Test Logistics",
                OrganizationStatus.ACTIVE,
                CREATED_AT,
                UPDATED_AT
        );

        organizationRepository.insert(organization);

        return organization;
    }

    private OrganizationProfile createProfile(
            UUID organizationId
    ) {

        return new OrganizationProfile(
                organizationId,
                "Example Logistics LLC",
                "Example Transportation",
                "LLC",
                "US",
                "100 Example Street",
                "Suite 200",
                "Denver",
                "CO",
                "80202",
                "3035550100",
                "logistics@example.com",
                "https://example.com",
                CREATED_AT,
                UPDATED_AT
        );
    }
}