package com.charron.api.fleet.web;

import com.charron.api.fleet.application.EquipmentRepository;
import com.charron.api.fleet.domain.Equipment;
import com.charron.api.fleet.domain.EquipmentCategory;
import com.charron.api.security.authentication.domain.CharronPrincipal;
import com.charron.api.support.OrganizationTestFixture;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "security-test"})
class EquipmentControllerTest {

    @Autowired
    private EquipmentRepository equipmentRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private UUID organizationId;
    private UUID otherOrganizationId;
    private UUID userId;

    private UsernamePasswordAuthenticationToken authenticationToken;

    @BeforeEach
    void createFixtures() {

        organizationId =
                OrganizationTestFixture.create(jdbcTemplate);

        otherOrganizationId =
                OrganizationTestFixture.create(jdbcTemplate);

        userId = UUID.randomUUID();

        jdbcTemplate.update("""
                INSERT INTO users (
                    id,
                    email,
                    display_name,
                    status,
                    created_at,
                    updated_at
                )
                VALUES (?, ?, ?, 'ACTIVE',
                        CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """,
                userId,
                userId + "@example.test",
                "Fleet Test User"
        );

        jdbcTemplate.update("""
                INSERT INTO organization_memberships (
                    id,
                    organization_id,
                    user_id,
                    role,
                    status,
                    joined_at,
                    updated_at
                )
                VALUES (?, ?, ?, 'OWNER', 'ACTIVE',
                        CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """,
                UUID.randomUUID(),
                organizationId,
                userId
        );

        CharronPrincipal principal =
                mock(CharronPrincipal.class);

        when(principal.getUserId()).thenReturn(userId);

        authenticationToken =
                UsernamePasswordAuthenticationToken.authenticated(
                        principal,
                        null,
                        List.of(
                                new SimpleGrantedAuthority(
                                        "ROLE_AUTHENTICATED_USER"
                                )
                        )
                );
    }

    private UUID createEquipment(
            UUID owningOrganizationId,
            String name,
            EquipmentCategory category
    ) {

        UUID equipmentId = UUID.randomUUID();

        equipmentRepository.insertIdentity(
                owningOrganizationId,
                new Equipment(
                        equipmentId,
                        name,
                        category,
                        null
                )
        );

        return equipmentId;
    }

    @AfterEach
    void tearDown() {

        new TransactionTemplate(transactionManager)
                .executeWithoutResult(status -> {

                    OrganizationTestFixture.deleteOperationalFixtures(
                            jdbcTemplate,
                            organizationId
                    );

                    OrganizationTestFixture.deleteOperationalFixtures(
                            jdbcTemplate,
                            otherOrganizationId
                    );

                    OrganizationTestFixture.deleteUserFixture(
                            jdbcTemplate,
                            userId
                    );
                });
    }

    @Test
    void returnsEquipmentList() throws Exception {

        UUID equipmentId = createEquipment(
                organizationId,
                "CHARRON Test Tractor",
                EquipmentCategory.TRACTOR
        );

        mockMvc.perform(
                        get(
                                "/api/organizations/{organizationId}/equipment",
                                organizationId
                        ).with(authentication(authenticationToken))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath(
                        "$[?(@.id == '" + equipmentId + "')].name"
                ).value("CHARRON Test Tractor"));
    }

    @Test
    void returnsOnlyEquipmentOwnedByRequestedOrganization()
            throws Exception {

        UUID equipmentId = createEquipment(
                organizationId,
                "Organization A Tractor",
                EquipmentCategory.TRACTOR
        );

        createEquipment(
                otherOrganizationId,
                "Organization B Trailer",
                EquipmentCategory.TRAILER
        );

        mockMvc.perform(
                        get(
                                "/api/organizations/{organizationId}/equipment",
                                organizationId
                        ).with(authentication(authenticationToken))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(
                        equipmentId.toString()
                ))
                .andExpect(jsonPath("$[0].name").value(
                        "Organization A Tractor"
                ));
    }

    @Test
    void rejectsAccessToOrganizationWithoutMembership()
            throws Exception {

        createEquipment(
                otherOrganizationId,
                "Protected Trailer",
                EquipmentCategory.TRAILER
        );

        mockMvc.perform(
                        get(
                                "/api/organizations/{organizationId}/equipment",
                                otherOrganizationId
                        ).with(authentication(authenticationToken))
                )
                .andExpect(status().isForbidden());
    }

    @Test
    void rejectsUnauthenticatedEquipmentAccess()
            throws Exception {

        mockMvc.perform(
                        get(
                                "/api/organizations/{organizationId}/equipment",
                                organizationId
                        )
                )
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist("Location"));
    }
}