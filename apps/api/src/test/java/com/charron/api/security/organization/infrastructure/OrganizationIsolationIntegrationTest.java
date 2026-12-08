package com.charron.api.security.organization.infrastructure;

import com.charron.api.fleet.application.EquipmentRepository;
import com.charron.api.fleet.domain.Equipment;
import com.charron.api.fleet.domain.EquipmentCategory;
import com.charron.api.loading.application.LoadingPlanService;
import com.charron.api.movement.application.MovementEquipmentAssignmentService;
import com.charron.api.movement.application.MovementRepository;
import com.charron.api.movement.domain.Movement;
import com.charron.api.movement.domain.MovementEquipmentRole;
import com.charron.api.security.authentication.infrastructure.CharronNativePrincipal;
import com.charron.api.security.tenant.application.TenantContextHolder;
import com.charron.api.support.OrganizationTestFixture;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"test", "security-test"})
class OrganizationIsolationIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private EquipmentRepository equipmentRepository;

    @Autowired
    private MovementRepository movementRepository;

    @Autowired
    private MovementEquipmentAssignmentService assignmentService;

    @Autowired
    private LoadingPlanService loadingPlanService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private final List<UUID> fixtureUserIds =
            new ArrayList<>();

    private UUID organizationA;
    private UUID organizationB;

    private UUID equipmentA;
    private UUID equipmentB;

    private UUID cargoA;
    private UUID cargoB;

    private UUID movementA;
    private UUID movementB;

    private UUID loadingPlanA;
    private UUID loadingPlanB;

    private UsernamePasswordAuthenticationToken ownerA;
    private UsernamePasswordAuthenticationToken ownerB;
    private UsernamePasswordAuthenticationToken viewerA;

    @BeforeEach
    void setUp() {

        assertEquals(
                "charron_test",
                jdbcTemplate.queryForObject(
                        "SELECT current_database()",
                        String.class
                )
        );

        organizationA = OrganizationTestFixture.create(jdbcTemplate);
        organizationB = OrganizationTestFixture.create(jdbcTemplate);

        ownerA = createMember(organizationA, "OWNER");
        ownerB = createMember(organizationB, "OWNER");
        viewerA = createMember(organizationA, "VIEWER");

        equipmentA = createEquipment(organizationA);
        equipmentB = createEquipment(organizationB);

        cargoA = createCargo(organizationA);
        cargoB = createCargo(organizationB);

        movementA = createMovement(organizationA);
        movementB = createMovement(organizationB);

        loadingPlanA = createLoadingPlan(
                organizationA,
                movementA,
                equipmentA
        );

        loadingPlanB = createLoadingPlan(
                organizationB,
                movementB,
                equipmentB
        );
    }

    private UsernamePasswordAuthenticationToken createMember(
            UUID organizationId,
            String role
    ) {

        UUID userId = UUID.randomUUID();
        fixtureUserIds.add(userId);

        jdbcTemplate.update("""
                INSERT INTO users (
                    id, email, display_name, status,
                    created_at, updated_at
                )
                VALUES (?, ?, ?, 'ACTIVE',
                        CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """,
                userId,
                userId + "@example.test",
                "Isolation Test User"
        );

        jdbcTemplate.update("""
                INSERT INTO organization_memberships (
                    id, organization_id, user_id, role,
                    status, joined_at, updated_at
                )
                VALUES (?, ?, ?, ?, 'ACTIVE',
                        CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                """,
                UUID.randomUUID(),
                organizationId,
                userId,
                role
        );

        return UsernamePasswordAuthenticationToken.authenticated(
                new CharronNativePrincipal(userId),
                null,
                List.of(
                        new SimpleGrantedAuthority(
                                "ROLE_AUTHENTICATED_USER"
                        )
                )
        );
    }

    private UUID createEquipment(UUID organizationId) {

        UUID equipmentId = UUID.randomUUID();

        equipmentRepository.insertIdentity(
                organizationId,
                new Equipment(
                        equipmentId,
                        "Isolation Test Trailer",
                        EquipmentCategory.TRAILER,
                        null
                )
        );

        return equipmentId;
    }

    private UUID createCargo(UUID organizationId) {

        UUID cargoId = UUID.randomUUID();

        jdbcTemplate.update("""
                INSERT INTO cargo (
                    id, organization_id, name,
                    weight_grams, length_mm,
                    width_mm, height_mm
                )
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                cargoId,
                organizationId,
                "Isolation Test Cargo",
                100000L,
                1000L,
                800L,
                600L
        );

        return cargoId;
    }

    private UUID createMovement(UUID organizationId) {

        Movement movement = Movement.plan(
                "ISOLATION-" + UUID.randomUUID(),
                "Denver, CO",
                "Dallas, TX",
                Instant.parse("2026-12-10T08:00:00Z"),
                Instant.parse("2026-12-11T08:00:00Z")
        );

        movementRepository.save(organizationId, movement);

        return movement.id();
    }

    private UUID createLoadingPlan(
            UUID organizationId,
            UUID movementId,
            UUID equipmentId
    ) {

        UUID cargoSpaceId = UUID.randomUUID();

        jdbcTemplate.update("""
                INSERT INTO equipment_cargo_spaces (
                    id, equipment_id, name, space_type,
                    usable_length_mm, usable_width_mm,
                    usable_height_mm
                )
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """,
                cargoSpaceId,
                equipmentId,
                "Main Cargo Space",
                "ENCLOSED",
                16000L,
                2500L,
                2700L
        );

        assignmentService.assign(
                organizationId,
                movementId,
                equipmentId,
                MovementEquipmentRole.CARGO_CARRIER
        );

        return loadingPlanService.create(
                organizationId,
                movementId,
                equipmentId,
                cargoSpaceId
        ).id();
    }

    private String endpoint(UUID organizationId, String resource) {
        return "/api/organizations/" + organizationId + "/" + resource;
    }

    private long assignmentCount(UUID movementId) {

        return jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM movement_equipment_assignments
                WHERE movement_id = ?
                """,
                Long.class,
                movementId
        );
    }

    private long cargoLineCount(UUID loadingPlanId) {

        return jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM loading_plan_cargo
                WHERE loading_plan_id = ?
                """,
                Long.class,
                loadingPlanId
        );
    }

    @AfterEach
    void tearDown() {

        new TransactionTemplate(transactionManager)
                .executeWithoutResult(status -> {

                    OrganizationTestFixture.deleteOperationalFixtures(
                            jdbcTemplate,
                            organizationA
                    );

                    OrganizationTestFixture.deleteOperationalFixtures(
                            jdbcTemplate,
                            organizationB
                    );

                    for (UUID userId : fixtureUserIds) {

                        OrganizationTestFixture.deleteUserFixture(
                                jdbcTemplate,
                                userId
                        );
                    }
                });
    }

    // ========================================================
    // Organization membership
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "equipment",
            "cargo",
            "movements"
    })
    void rejectsAccessWithoutOrganizationMembership(
            String resource
    ) throws Exception {

        mockMvc.perform(
                get(endpoint(organizationB, resource))
                        .with(authentication(ownerA))
        ).andExpect(status().isForbidden());

        mockMvc.perform(
                get(endpoint(organizationA, resource))
                        .with(authentication(ownerB))
        ).andExpect(status().isForbidden());
    }

    // ========================================================
    // Collection isolation
    // ========================================================

    @Test
    void isolatesEquipmentCollections() throws Exception {

        assertIsolatedCollection(
                "equipment",
                equipmentA,
                equipmentB
        );
    }

    @Test
    void isolatesCargoCollections() throws Exception {

        assertIsolatedCollection(
                "cargo",
                cargoA,
                cargoB
        );
    }

    @Test
    void isolatesMovementCollections() throws Exception {

        assertIsolatedCollection(
                "movements",
                movementA,
                movementB
        );
    }

    private void assertIsolatedCollection(
            String resource,
            UUID resourceA,
            UUID resourceB
    ) throws Exception {

        mockMvc.perform(
                        get(endpoint(organizationA, resource))
                                .with(authentication(ownerA))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id")
                        .value(resourceA.toString()));

        mockMvc.perform(
                        get(endpoint(organizationB, resource))
                                .with(authentication(ownerB))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id")
                        .value(resourceB.toString()));
    }

    // ========================================================
    // Direct resource identifier isolation
    // ========================================================

    @Test
    void rejectsForeignEquipmentIdentifier() throws Exception {

        mockMvc.perform(
                get(endpoint(
                        organizationA,
                        "equipment/" + equipmentA + "/capabilities"
                )).with(authentication(ownerA))
        ).andExpect(status().isOk());

        mockMvc.perform(
                get(endpoint(
                        organizationA,
                        "equipment/" + equipmentB + "/capabilities"
                )).with(authentication(ownerA))
        ).andExpect(status().isNotFound());

        mockMvc.perform(
                get(endpoint(
                        organizationB,
                        "equipment/" + equipmentA + "/capabilities"
                )).with(authentication(ownerB))
        ).andExpect(status().isNotFound());

        mockMvc.perform(
                get(endpoint(
                        organizationB,
                        "equipment/" + equipmentB + "/capabilities"
                )).with(authentication(ownerB))
        ).andExpect(status().isOk());
    }

    @Test
    void rejectsForeignCargoIdentifier() throws Exception {

        assertIsolatedResource(
                "cargo",
                cargoA,
                cargoB
        );
    }

    @Test
    void rejectsForeignMovementIdentifier() throws Exception {

        assertIsolatedResource(
                "movements",
                movementA,
                movementB
        );
    }

    @Test
    void rejectsForeignLoadingPlanIdentifier() throws Exception {

        assertIsolatedResource(
                "loading-plans",
                loadingPlanA,
                loadingPlanB
        );
    }

    private void assertIsolatedResource(
            String resource,
            UUID resourceA,
            UUID resourceB
    ) throws Exception {

        mockMvc.perform(
                get(endpoint(
                        organizationA,
                        resource + "/" + resourceA
                )).with(authentication(ownerA))
        ).andExpect(status().isOk());

        mockMvc.perform(
                get(endpoint(
                        organizationA,
                        resource + "/" + resourceB
                )).with(authentication(ownerA))
        ).andExpect(status().isNotFound());

        mockMvc.perform(
                get(endpoint(
                        organizationB,
                        resource + "/" + resourceA
                )).with(authentication(ownerB))
        ).andExpect(status().isNotFound());

        mockMvc.perform(
                get(endpoint(
                        organizationB,
                        resource + "/" + resourceB
                )).with(authentication(ownerB))
        ).andExpect(status().isOk());
    }

    // ========================================================
    // Cross-organization mutations
    // ========================================================

    @Test
    void rejectsForeignEquipmentAssignment() throws Exception {

        long before = assignmentCount(movementA);

        mockMvc.perform(
                post(endpoint(
                        organizationA,
                        "movements/" + movementA + "/equipment"
                ))
                        .with(authentication(ownerA))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "equipmentId": "%s",
                                    "role": "CARGO_CARRIER"
                                }
                                """.formatted(equipmentB))
        ).andExpect(status().isNotFound());

        assertEquals(before, assignmentCount(movementA));
    }

    @Test
    void rejectsForeignCargoAllocation() throws Exception {

        long before = cargoLineCount(loadingPlanA);

        mockMvc.perform(
                post(endpoint(
                        organizationA,
                        "loading-plans/" + loadingPlanA + "/cargo"
                ))
                        .with(authentication(ownerA))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "cargoId": "%s",
                                    "quantity": 1
                                }
                                """.formatted(cargoB))
        ).andExpect(status().isNotFound());

        assertEquals(before, cargoLineCount(loadingPlanA));
    }

    @Test
    void rejectsMutationOfForeignMovement() throws Exception {

        var before = movementRepository
                .findById(organizationB, movementB)
                .orElseThrow();

        mockMvc.perform(
                post(endpoint(
                        organizationA,
                        "movements/" + movementB + "/cancel"
                ))
                        .with(authentication(ownerA))
                        .with(csrf())
        ).andExpect(status().isNotFound());

        var after = movementRepository
                .findById(organizationB, movementB)
                .orElseThrow();

        assertEquals(before.status(), after.status());
    }

    // ========================================================
    // Read-only membership
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "equipment",
            "cargo",
            "movements"
    })
    void allowsViewerToRead(String resource) throws Exception {

        mockMvc.perform(
                get(endpoint(organizationA, resource))
                        .with(authentication(viewerA))
        ).andExpect(status().isOk());
    }

    @Test
    void preventsViewerFromRegisteringCargo() throws Exception {

        long before = cargoCount(organizationA);

        mockMvc.perform(
                post(endpoint(organizationA, "cargo"))
                        .with(authentication(viewerA))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "name": "Unauthorized Cargo",
                                    "weightGrams": 100000,
                                    "lengthMm": 1000,
                                    "widthMm": 800,
                                    "heightMm": 600
                                }
                                """)
        ).andExpect(status().isForbidden());

        assertEquals(before, cargoCount(organizationA));
    }

    @Test
    void allowsOwnerToRegisterCargo() throws Exception {

        long before = cargoCount(organizationA);

        mockMvc.perform(
                post(endpoint(organizationA, "cargo"))
                        .with(authentication(ownerA))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                    "name": "Authorized Cargo",
                                    "weightGrams": 100000,
                                    "lengthMm": 1000,
                                    "widthMm": 800,
                                    "heightMm": 600
                                }
                                """)
        ).andExpect(status().is2xxSuccessful());

        assertEquals(before + 1, cargoCount(organizationA));
    }

    private long cargoCount(UUID organizationId) {

        return jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                FROM cargo
                WHERE organization_id = ?
                """,
                Long.class,
                organizationId
        );
    }

    // ========================================================
    // Legacy API access
    // ========================================================

    @ParameterizedTest
    @ValueSource(strings = {
            "/api/equipment",
            "/api/cargo",
            "/api/movements"
    })
    void deniesLegacyOperationalEndpoints(
            String path
    ) throws Exception {

        mockMvc.perform(
                get(path).with(authentication(ownerA))
        ).andExpect(status().isForbidden());
    }

    @Test
    void clearsTenantContextAfterSuccessfulRequest()
            throws Exception {

        mockMvc.perform(
                get(endpoint(organizationA, "equipment"))
                        .with(authentication(ownerA))
        ).andExpect(status().isOk());

        assertTrue(
                TenantContextHolder.current().isEmpty()
        );
    }

    @Test
    void clearsTenantContextAfterRejectedOrganizationRequest()
            throws Exception {

        mockMvc.perform(
                get(endpoint(organizationB, "equipment"))
                        .with(authentication(ownerA))
        ).andExpect(status().isForbidden());

        assertTrue(
                TenantContextHolder.current().isEmpty()
        );
    }

    @Test
    void clearsTenantContextAfterPermissionDenial()
            throws Exception {

        mockMvc.perform(
                post(endpoint(organizationA, "cargo"))
                        .with(authentication(viewerA))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {
                                "name": "Unauthorized Cargo",
                                "weightGrams": 100000,
                                "lengthMm": 1000,
                                "widthMm": 800,
                                "heightMm": 600
                            }
                            """)
        ).andExpect(status().isForbidden());

        assertTrue(
                TenantContextHolder.current().isEmpty()
        );
    }

    @Test
    void allowsSameUserToSwitchAuthorizedOrganizations()
            throws Exception {

        CharronNativePrincipal principal =
                (CharronNativePrincipal) ownerA.getPrincipal();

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
            VALUES (?, ?, ?, 'VIEWER', 'ACTIVE',
                    CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
            """,
                UUID.randomUUID(),
                organizationB,
                principal.getUserId()
        );

        mockMvc.perform(
                        get(endpoint(organizationA, "equipment"))
                                .with(authentication(ownerA))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id")
                        .value(equipmentA.toString()));

        assertTrue(
                TenantContextHolder.current().isEmpty()
        );

        mockMvc.perform(
                        get(endpoint(organizationB, "equipment"))
                                .with(authentication(ownerA))
                )
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id")
                        .value(equipmentB.toString()));

        assertTrue(
                TenantContextHolder.current().isEmpty()
        );

        mockMvc.perform(
                post(endpoint(organizationB, "cargo"))
                        .with(authentication(ownerA))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                            {
                                "name": "Unauthorized Cargo",
                                "weightGrams": 100000,
                                "lengthMm": 1000,
                                "widthMm": 800,
                                "heightMm": 600
                            }
                            """)
        ).andExpect(status().isForbidden());

        assertTrue(
                TenantContextHolder.current().isEmpty()
        );
    }

    @Test
    void rejectsMalformedOrganizationIdentifier()
            throws Exception {

        mockMvc.perform(
                get("/api/organizations/invalid/equipment")
                        .with(authentication(ownerA))
        ).andExpect(status().isBadRequest());

        assertTrue(
                TenantContextHolder.current().isEmpty()
        );
    }
}