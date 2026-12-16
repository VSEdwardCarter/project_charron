package com.charron.api.loading.application;

import com.charron.api.common.measurement.Weight;
import com.charron.api.fleet.application.EquipmentRepository;
import com.charron.api.fleet.domain.Equipment;
import com.charron.api.fleet.domain.EquipmentCategory;
import com.charron.api.fleet.domain.EquipmentSpecifications;
import com.charron.api.fleet.domain.WeightSpecifications;
import com.charron.api.loading.domain.LoadWeightFeasibility;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LoadingAggregatePayloadServiceTest {

    private final UUID organizationId = UUID.randomUUID();
    private final UUID movementId = UUID.randomUUID();
    private final UUID equipmentId = UUID.randomUUID();

    private EquipmentRepository equipmentRepository;

    private LoadingEquipmentCargoWeightLookup cargoWeightLookup;

    private LoadingEquipmentPayloadService service;

    @BeforeEach
    void setUp() {

        equipmentRepository = mock(
                EquipmentRepository.class
        );

        cargoWeightLookup = mock(
                LoadingEquipmentCargoWeightLookup.class
        );

        service = new LoadingEquipmentPayloadService(
                equipmentRepository,
                cargoWeightLookup
        );
    }

    private void registerEquipment(
            EquipmentSpecifications specifications
    ) {

        Equipment equipment = new Equipment(
                equipmentId,
                "Aggregate Payload Trailer",
                EquipmentCategory.TRAILER,
                null
        );

        when(
                equipmentRepository.findIdentityById(
                        organizationId,
                        equipmentId
                )
        ).thenReturn(Optional.of(equipment));

        when(
                equipmentRepository.findSpecificationsByEquipmentId(
                        organizationId,
                        equipmentId
                )
        ).thenReturn(
                Optional.ofNullable(specifications)
        );
    }

    private void registerStandardEquipment() {

        registerEquipment(
                new EquipmentSpecifications(
                        null,
                        new WeightSpecifications(
                                new Weight(2_000_000L),
                                new Weight(12_000_000L),
                                new Weight(10_000_000L)
                        )
                )
        );
    }

    private void registerWeightSummary(
            long assignedLines,
            long unknownLines,
            BigInteger knownWeight
    ) {

        when(
                cargoWeightLookup.summarize(
                        organizationId,
                        movementId,
                        equipmentId
                )
        ).thenReturn(
                new LoadingEquipmentCargoWeightLookup
                        .CargoWeightSummary(
                        assignedLines,
                        unknownLines,
                        knownWeight
                )
        );
    }

    private LoadWeightFeasibility.AggregateResult evaluate() {

        return service.evaluateMovementEquipment(
                organizationId,
                movementId,
                equipmentId
        );
    }

    @Test
    void evaluatesCompleteEquipmentLoad() {

        registerStandardEquipment();

        registerWeightSummary(
                3,
                0,
                BigInteger.valueOf(8_000_000L)
        );

        var result = evaluate();

        assertEquals(
                LoadWeightFeasibility.Status.FEASIBLE,
                result.status()
        );

        assertEquals(
                2_000_000L,
                result.remainingPayload().grams()
        );

        verify(cargoWeightLookup).summarize(
                organizationId,
                movementId,
                equipmentId
        );

        verifyNoMoreInteractions(cargoWeightLookup);
    }

    @Test
    void detectsEquipmentWideOverload() {

        registerStandardEquipment();

        registerWeightSummary(
                4,
                0,
                BigInteger.valueOf(11_000_000L)
        );

        var result = evaluate();

        assertEquals(
                LoadWeightFeasibility.Status.EXCEEDS_CAPACITY,
                result.status()
        );

        assertNull(result.remainingPayload());
    }

    @Test
    void detectsKnownOverloadWithIncompleteCargoWeights() {

        registerStandardEquipment();

        registerWeightSummary(
                5,
                2,
                BigInteger.valueOf(11_000_000L)
        );

        var result = evaluate();

        assertEquals(
                LoadWeightFeasibility.Status.EXCEEDS_CAPACITY,
                result.status()
        );

        assertNull(result.totalWeightGrams());

        assertEquals(
                2L,
                result.unknownWeightLines()
        );
    }

    @Test
    void reportsIncompleteCargoWeightAsIndeterminate() {

        registerStandardEquipment();

        registerWeightSummary(
                5,
                2,
                BigInteger.valueOf(8_000_000L)
        );

        var result = evaluate();

        assertEquals(
                LoadWeightFeasibility.Status.INDETERMINATE,
                result.status()
        );

        assertNull(result.remainingPayload());

        assertEquals(
                10_000_000L,
                result.availablePayload().grams()
        );
    }

    @Test
    void reportsUnknownEquipmentCapacityAsIndeterminate() {

        registerEquipment(null);

        registerWeightSummary(
                3,
                0,
                BigInteger.valueOf(8_000_000L)
        );

        var result = evaluate();

        assertEquals(
                LoadWeightFeasibility.Status.INDETERMINATE,
                result.status()
        );

        assertEquals(
                BigInteger.valueOf(8_000_000L),
                result.totalWeightGrams()
        );

        assertNull(result.availablePayload());
    }

    @Test
    void preservesFullCapacityForEmptyEquipment() {

        registerStandardEquipment();

        registerWeightSummary(
                0,
                0,
                BigInteger.ZERO
        );

        var result = evaluate();

        assertEquals(
                LoadWeightFeasibility.Status.FEASIBLE,
                result.status()
        );

        assertEquals(
                10_000_000L,
                result.remainingPayload().grams()
        );
    }

    @Test
    void handlesAggregateWeightBeyondLongCapacity() {

        registerStandardEquipment();

        BigInteger weight =
                BigInteger.valueOf(Long.MAX_VALUE)
                        .multiply(BigInteger.TWO);

        registerWeightSummary(
                2,
                0,
                weight
        );

        var result = evaluate();

        assertEquals(
                LoadWeightFeasibility.Status.EXCEEDS_CAPACITY,
                result.status()
        );

        assertEquals(
                weight,
                result.totalWeightGrams()
        );
    }

    @Test
    void rejectsEquipmentOutsideOrganization() {

        when(
                equipmentRepository.findIdentityById(
                        organizationId,
                        equipmentId
                )
        ).thenReturn(Optional.empty());

        assertThrows(
                LoadingPlanNotFoundException.class,
                this::evaluate
        );

        verifyNoInteractions(cargoWeightLookup);
    }

    @Test
    void rejectsMissingMovementIdentity() {

        assertThrows(
                NullPointerException.class,
                () -> service.evaluateMovementEquipment(
                        organizationId,
                        null,
                        equipmentId
                )
        );

        verifyNoInteractions(
                equipmentRepository,
                cargoWeightLookup
        );
    }

    @Test
    void preservesOrganizationScopeForAllLookups() {

        registerStandardEquipment();

        registerWeightSummary(
                1,
                0,
                BigInteger.valueOf(1_000_000L)
        );

        evaluate();

        verify(equipmentRepository)
                .findIdentityById(
                        organizationId,
                        equipmentId
                );

        verify(equipmentRepository)
                .findSpecificationsByEquipmentId(
                        organizationId,
                        equipmentId
                );

        verify(cargoWeightLookup)
                .summarize(
                        organizationId,
                        movementId,
                        equipmentId
                );

        verifyNoMoreInteractions(
                equipmentRepository,
                cargoWeightLookup
        );
    }
}