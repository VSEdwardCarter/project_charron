package com.charron.api.loading.application;

import com.charron.api.cargo.domain.Cargo;
import com.charron.api.cargo.domain.CargoLine;
import com.charron.api.cargo.domain.CargoMeasurements;
import com.charron.api.common.measurement.Weight;
import com.charron.api.fleet.application.EquipmentRepository;
import com.charron.api.fleet.domain.Equipment;
import com.charron.api.fleet.domain.EquipmentCategory;
import com.charron.api.fleet.domain.EquipmentSpecifications;
import com.charron.api.fleet.domain.WeightSpecifications;
import com.charron.api.loading.domain.Load;
import com.charron.api.loading.domain.LoadWeightFeasibility;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class LoadingEquipmentPayloadServiceTest {

    private final UUID organizationId = UUID.randomUUID();
    private final UUID equipmentId = UUID.randomUUID();

    private EquipmentRepository equipmentRepository;

    private LoadingEquipmentPayloadService service;

    @BeforeEach
    void setUp() {

        equipmentRepository = mock(
                EquipmentRepository.class
        );

        service = new LoadingEquipmentPayloadService(
                equipmentRepository,
                mock(LoadingEquipmentCargoWeightLookup.class)
        );
    }

    private Load createLoad(
            Long unitWeightGrams,
            long quantity
    ) {

        Cargo cargo = new Cargo(
                UUID.randomUUID(),
                "Test Cargo",
                null,
                null
        );

        if (unitWeightGrams != null) {

            cargo.setMeasurements(
                    new CargoMeasurements(
                            new Weight(unitWeightGrams),
                            null
                    )
            );
        }

        Load load = new Load(UUID.randomUUID());

        load.addCargoLine(
                new CargoLine(cargo, quantity)
        );

        return load;
    }

    private void registerEquipment(
            EquipmentSpecifications specifications
    ) {

        Equipment equipment = new Equipment(
                equipmentId,
                "Test Trailer",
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
                equipmentRepository
                        .findSpecificationsByEquipmentId(
                                organizationId,
                                equipmentId
                        )
        ).thenReturn(
                Optional.ofNullable(specifications)
        );
    }

    private EquipmentSpecifications standardSpecifications() {

        return new EquipmentSpecifications(
                null,
                new WeightSpecifications(
                        new Weight(2_000_000L),
                        new Weight(12_000_000L),
                        new Weight(8_000_000L)
                )
        );
    }

    @Test
    void resolvesBaselinePayloadCapacity() {

        registerEquipment(standardSpecifications());

        Load load = createLoad(
                1_000_000L,
                5
        );

        var result = service.evaluate(
                organizationId,
                equipmentId,
                load
        );

        assertEquals(
                LoadWeightFeasibility.Status.FEASIBLE,
                result.status()
        );

        assertEquals(
                5_000_000L,
                result.loadWeight().grams()
        );

        assertEquals(
                8_000_000L,
                result.availablePayload().grams()
        );

        assertEquals(
                3_000_000L,
                result.remainingPayload().grams()
        );
    }

    @Test
    void rejectsLoadExceedingBaselinePayload() {

        registerEquipment(standardSpecifications());

        var result = service.evaluate(
                organizationId,
                equipmentId,
                createLoad(1_000_000L, 9)
        );

        assertEquals(
                LoadWeightFeasibility.Status.EXCEEDS_CAPACITY,
                result.status()
        );

        assertEquals(
                9_000_000L,
                result.loadWeight().grams()
        );

        assertNull(result.remainingPayload());
    }

    @Test
    void acceptsLoadExactlyAtPayloadCapacity() {

        registerEquipment(standardSpecifications());

        var result = service.evaluate(
                organizationId,
                equipmentId,
                createLoad(1_000_000L, 8)
        );

        assertEquals(
                LoadWeightFeasibility.Status.FEASIBLE,
                result.status()
        );

        assertEquals(
                0L,
                result.remainingPayload().grams()
        );
    }

    @Test
    void usesGrossRatingWhenRatedPayloadUnknown() {

        registerEquipment(
                new EquipmentSpecifications(
                        null,
                        new WeightSpecifications(
                                new Weight(2_000_000L),
                                new Weight(9_000_000L),
                                null
                        )
                )
        );

        var result = service.evaluate(
                organizationId,
                equipmentId,
                createLoad(1_000_000L, 8)
        );

        assertEquals(
                LoadWeightFeasibility.Status.EXCEEDS_CAPACITY,
                result.status()
        );

        assertEquals(
                7_000_000L,
                result.availablePayload().grams()
        );
    }

    @Test
    void reportsIndeterminateWhenSpecificationsMissing() {

        registerEquipment(null);

        var result = service.evaluate(
                organizationId,
                equipmentId,
                createLoad(1_000_000L, 2)
        );

        assertEquals(
                LoadWeightFeasibility.Status.INDETERMINATE,
                result.status()
        );

        assertEquals(
                2_000_000L,
                result.loadWeight().grams()
        );

        assertNull(result.availablePayload());
    }

    @Test
    void reportsIndeterminateWhenCargoWeightUnknown() {

        registerEquipment(standardSpecifications());

        var result = service.evaluate(
                organizationId,
                equipmentId,
                createLoad(null, 2)
        );

        assertEquals(
                LoadWeightFeasibility.Status.INDETERMINATE,
                result.status()
        );

        assertNull(result.loadWeight());

        assertEquals(
                8_000_000L,
                result.availablePayload().grams()
        );
    }

    @Test
    void rejectsEquipmentNotFoundWithinOrganization() {

        when(
                equipmentRepository.findIdentityById(
                        organizationId,
                        equipmentId
                )
        ).thenReturn(Optional.empty());

        assertThrows(
                LoadingPlanNotFoundException.class,
                () -> service.evaluate(
                        organizationId,
                        equipmentId,
                        createLoad(100_000L, 1)
                )
        );

        verify(
                equipmentRepository,
                never()
        ).findSpecificationsByEquipmentId(
                any(),
                any()
        );
    }

    @Test
    void preservesOrganizationBoundaryForRepositoryLookups() {

        registerEquipment(standardSpecifications());

        service.evaluate(
                organizationId,
                equipmentId,
                createLoad(100_000L, 1)
        );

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

        verifyNoMoreInteractions(equipmentRepository);
    }
}