<script lang="ts">

    import type {

        TransportationEquipmentAssessmentResult,
        EquipmentModeledCapacityStatus,
        EquipmentPayloadStatus,
        EquipmentSpatialStatus,
        EquipmentSpatialReason,
        EquipmentLoadingTransitionStatus,
        EquipmentReconfigurationAssumption

    } from '../../lib/api/transportationEquipmentAssessment'

    import type {

        TransportationStopReference,
        TransportationTemporalStatus

    } from '../../lib/api/transportationOpportunityAssessment'

    import TransportationSequenceDetails
        from './TransportationSequenceDetails.svelte'

    interface Props {

        result: TransportationEquipmentAssessmentResult
    }

    let { result }: Props = $props()

    const capacityLabels: Record<
        EquipmentModeledCapacityStatus,
        string
    > = {

        SATISFIES_MODELED_CONSTRAINTS:
            'Satisfies modeled constraints',

        EXCEEDS_MODELED_CONSTRAINTS:
            'Exceeds modeled constraints',

        INDETERMINATE:
            'Indeterminate'
    }

    const payloadLabels: Record<EquipmentPayloadStatus, string> = {

        FEASIBLE: 'Within capacity',

        EXCEEDS_CAPACITY: 'Exceeds capacity',

        INDETERMINATE: 'Indeterminate'
    }

    const spatialLabels: Record<EquipmentSpatialStatus, string> = {

        FITS: 'Fits',

        DOES_NOT_FIT: 'Does not fit',

        INDETERMINATE: 'Indeterminate'
    }

    const temporalLabels: Record<TransportationTemporalStatus, string> = {

        ROBUSTLY_FEASIBLE: 'Robustly feasible',

        CONDITIONALLY_FEASIBLE: 'Conditionally feasible',

        INFEASIBLE: 'Infeasible',

        UNEVALUABLE: 'Unable to evaluate'
    }

    const spatialReasonLabels: Record<EquipmentSpatialReason, string> = {

        EMPTY_PLANNED_LOAD:
            'No planned cargo aboard',

        VALIDATED_ARRANGEMENT:
            'Validated modeled arrangement',

        CARGO_SPACE_UNKNOWN:
            'Cargo space specifications unavailable',

        CARGO_COMPOSITION_UNKNOWN:
            'Shipment cargo composition incomplete',

        CARGO_DIMENSIONS_UNKNOWN:
            'Cargo dimensions incomplete',

        INDIVIDUAL_CARGO_EXCEEDS_SPACE:
            'Individual cargo exceeds the available space',

        KNOWN_CARGO_VOLUME_EXCEEDS_SPACE:
            'Known cargo volume exceeds available volume',

        MODELED_UNIT_LIMIT:
            'Modeled cargo unit limit exceeded',

        COMPUTATION_LIMIT:
            'Spatial computation limit reached',

        ARRANGEMENT_NOT_FOUND:
            'No arrangement found within the modeled search',

        ARRANGEMENT_NOT_VALIDATED:
            'Candidate arrangement could not be validated',

        NUMERIC_LIMIT:
            'Spatial computation exceeded its numeric range'
    }

    const transitionLabels: Record<
        EquipmentLoadingTransitionStatus,
        string
    > = {

        NO_RETAINED_CARGO:
            'No retained cargo',

        RETAINED_POSITIONS_UNCHANGED:
            'Retained positions unchanged',

        RETAINED_POSITIONS_CHANGED:
            'Retained positions changed',

        INDETERMINATE:
            'Transition indeterminate'
    }

    const reconfigurationLabels: Record<
        EquipmentReconfigurationAssumption,
        string
    > = {

        REQUIRED: 'Included in handling estimate',

        NOT_REQUIRED: 'Not included in handling estimate',

        UNDETERMINED: 'Requirement undetermined'
    }

    function statusClass(status: string): string {

        if ([

            'SATISFIES_MODELED_CONSTRAINTS',
            'FEASIBLE',
            'FITS',
            'ROBUSTLY_FEASIBLE',
            'SATISFIES_POLICY'

        ].includes(status)) {

            return 'bg-emerald-500/10 text-emerald-300'
        }

        if ([

            'EXCEEDS_MODELED_CONSTRAINTS',
            'EXCEEDS_CAPACITY',
            'DOES_NOT_FIT',
            'INFEASIBLE',
            'VIOLATES_POLICY'

        ].includes(status)) {

            return 'bg-red-500/10 text-red-300'
        }

        return 'bg-amber-500/10 text-amber-300'
    }

    // ========================================================
    // Exact decimal measurement presentation
    // ========================================================

    function formatScaledInteger(

        value: string,

        decimalPlaces: number

    ): string {

        if (!/^\d+$/.test(value)) {

            return 'Unavailable'
        }

        const padded =
            value.padStart(decimalPlaces + 1, '0')

        const integerPart = decimalPlaces === 0

            ? padded

            : padded.slice(0, -decimalPlaces)

        const fractionPart = decimalPlaces === 0

            ? ''

            : padded.slice(-decimalPlaces)
                .replace(/0+$/, '')

        const grouped = integerPart

            .replace(/^0+(?=\d)/, '')

            .replace(/\B(?=(\d{3})+(?!\d))/g, ',')

        return fractionPart

            ? `${grouped}.${fractionPart}`

            : grouped
    }

    function formatWeight(value: string | null): string {

        return value === null

            ? 'Unknown'

            : `${formatScaledInteger(value, 3)} kg`
    }

    function formatVolume(value: string | null): string {

        return value === null

            ? 'Unknown'

            : `${formatScaledInteger(value, 9)} m³`
    }

    function formatDimension(value: string | null): string {

        return value === null

            ? 'Not defined'

            : `${formatScaledInteger(value, 3)} m`
    }

    // ========================================================
    // Exact payload utilization arithmetic
    // ========================================================

    function payloadUtilization(

        weightGrams: string,

        capacityGrams: string | null

    ): {

        percentage: string

        barWidth: number

    } | null {

        if (

            capacityGrams === null ||

            !/^\d+$/.test(weightGrams) ||

            !/^\d+$/.test(capacityGrams)

        ) {

            return null
        }

        const weight = BigInt(weightGrams)

        const capacity = BigInt(capacityGrams)

        if (capacity === BigInt(0)) {

            return null
        }

        const scale = BigInt(10000)

        const basisPoints =
            weight * scale / capacity

        const bounded =
            basisPoints > scale
                ? scale
                : basisPoints

        return {

            percentage:

                formatScaledInteger(
                    basisPoints.toString(),
                    2
                ),

            barWidth:

                Number(bounded) / 100
        }
    }

    function stopLabel(
        reference: TransportationStopReference
    ): string {

        switch (reference) {

            case 'FIRST_PICKUP':

                return `${result.referenceShipment.reference} pickup`

            case 'FIRST_DELIVERY':

                return `${result.referenceShipment.reference} delivery`

            case 'SECOND_PICKUP':

                return `${result.candidateShipment.reference} pickup`

            case 'SECOND_DELIVERY':

                return `${result.candidateShipment.reference} delivery`
        }
    }

    function shipmentLabel(shipmentId: string): string {

        if (shipmentId === result.referenceShipment.shipmentId) {

            return result.referenceShipment.reference
        }

        if (shipmentId === result.candidateShipment.shipmentId) {

            return result.candidateShipment.reference
        }

        return shipmentId
    }

    let peakUtilization = $derived(

        payloadUtilization(

            result.payload.peakKnownWeightGrams,

            result.equipment.availablePayloadGrams
        )
    )

</script>

<section class="space-y-5 rounded-lg
                border border-border-default
                bg-surface-base p-4">

    <!-- Equipment and modeled capacity outcome -->

    <header class="space-y-3">

        <div class="flex flex-wrap items-center
                    justify-between gap-3">

            <div>

                <h5 class="font-semibold text-white">

                    {result.equipment.equipmentName}

                </h5>

                <p class="text-sm text-content-secondary">

                    {result.equipment.cargoSpace.cargoSpaceName}

                </p>

            </div>

            <span class={`rounded-full px-3 py-1 text-xs
                    ${statusClass(result.modeledCapacityStatus)}`}>

                {capacityLabels[result.modeledCapacityStatus]}

            </span>

        </div>

        <p class="text-xs text-content-secondary">

            Cargo space:

            {formatDimension(
                result.equipment.cargoSpace.usableLengthMm
            )}

            ×

            {formatDimension(
                result.equipment.cargoSpace.usableWidthMm
            )}

            ×

            {formatDimension(
                result.equipment.cargoSpace.usableHeightMm
            )}

        </p>

    </header>

    <!-- Independent assessment outcomes -->

    <div class="grid gap-3 sm:grid-cols-2 xl:grid-cols-4">

        <div class="rounded-lg border border-border-default p-3">

            <p class="text-xs text-content-secondary">
                Geographic
            </p>

            <p class={`mt-2 rounded px-2 py-1 text-sm
                ${statusClass(
                    result.equipmentAssessment.geographicAssessment.status
                )}`}>

                {result.equipmentAssessment.geographicAssessment.status
                    .toLowerCase()
                    .replaceAll('_', ' ')}

            </p>

        </div>

        <div class="rounded-lg border border-border-default p-3">

            <p class="text-xs text-content-secondary">
                Payload
            </p>

            <p class={`mt-2 rounded px-2 py-1 text-sm
                ${statusClass(result.payload.status)}`}>

                {payloadLabels[result.payload.status]}

            </p>

        </div>

        <div class="rounded-lg border border-border-default p-3">

            <p class="text-xs text-content-secondary">
                Spatial
            </p>

            <p class={`mt-2 rounded px-2 py-1 text-sm
                ${statusClass(result.spatialStatus)}`}>

                {spatialLabels[result.spatialStatus]}

            </p>

        </div>

        <div class="rounded-lg border border-border-default p-3">

            <p class="text-xs text-content-secondary">
                Temporal
            </p>

            <p class={`mt-2 rounded px-2 py-1 text-sm
                ${statusClass(
                    result.equipmentAssessment.temporalStatus
                )}`}>

                {temporalLabels[
                    result.equipmentAssessment.temporalStatus
                    ]}

            </p>

        </div>

    </div>

    <!-- Payload summary -->

    <div class="grid gap-3 sm:grid-cols-3">

        <div class="rounded-lg bg-surface-panel p-3">

            <p class="text-xs text-content-secondary">
                Baseline payload capacity
            </p>

            <p class="mt-2 break-all font-semibold text-white">

                {formatWeight(
                    result.equipment.availablePayloadGrams
                )}

            </p>

        </div>

        <div class="rounded-lg bg-surface-panel p-3">

            <p class="text-xs text-content-secondary">

                {result.payload.peakTotalWeightGrams === null

                    ? 'Peak known payload'

                    : 'Peak payload'}

            </p>

            <p class="mt-2 break-all font-semibold text-white">

                {formatWeight(
                    result.payload.peakKnownWeightGrams
                )}

            </p>

            {#if result.payload.peakTotalWeightGrams === null}

                <p class="mt-1 text-xs text-amber-300">

                    Total weight is unknown.

                </p>

            {/if}

        </div>

        <div class="rounded-lg bg-surface-panel p-3">

            <p class="text-xs text-content-secondary">
                Minimum remaining payload
            </p>

            <p class="mt-2 break-all font-semibold text-white">

                {result.payload.minimumRemainingPayloadGrams === null

                    ? 'Not established'

                    : formatWeight(
                        result.payload.minimumRemainingPayloadGrams
                    )}

            </p>

        </div>

    </div>

    {#if peakUtilization}

        <div class="space-y-2">

            <div class="flex flex-wrap items-center
                        justify-between gap-2 text-sm">

                <span class="text-content-secondary">

                    {result.payload.peakTotalWeightGrams === null

                        ? 'Known peak utilization (lower bound)'

                        : 'Peak payload utilization'}

                </span>

                <span class="font-medium text-white">

                    {peakUtilization.percentage}%

                </span>

            </div>

            <div class="h-3 overflow-hidden rounded-full
                        bg-surface-elevated" aria-hidden="true">

                <div
                        class={`h-full rounded-full
                        ${result.payload.status === 'EXCEEDS_CAPACITY'

                            ? 'bg-red-500'

                            : result.payload.status === 'INDETERMINATE'

                                ? 'bg-amber-500'

                                : 'bg-emerald-500'}`}

                        style:width={`${peakUtilization.barWidth}%`}
                ></div>

            </div>

        </div>

    {/if}

    <!-- Cargo after each pickup and delivery -->

    <section class="space-y-3">

        <h5 class="font-medium text-white">

            Payload and loading by stop

        </h5>

        {#each result.stops as stop (stop.stopReference)}

            {@const cargo = stop.cargoAfter}

            {@const utilization = payloadUtilization(
                cargo.payload.knownWeightGrams,
                result.equipment.availablePayloadGrams
            )}

            <details class="rounded-lg border border-border-default">

                <summary class="cursor-pointer space-y-3 p-3">

                    <div class="flex flex-wrap items-center
                                justify-between gap-2">

                        <span class="text-sm font-medium text-white">

                            {stopLabel(stop.stopReference)}

                        </span>

                        <span class={`rounded-full px-2 py-1 text-xs
                            ${statusClass(cargo.payload.status)}`}>

                            {payloadLabels[cargo.payload.status]}

                        </span>

                    </div>

                    <div class="flex flex-wrap justify-between
                                gap-2 text-xs text-content-secondary">

                        <span>

                            {cargo.payload.totalWeightGrams === null

                                ? 'Known weight: '

                                : 'Cargo weight: '}

                            {formatWeight(
                                cargo.payload.knownWeightGrams
                            )}

                        </span>

                        <span>

                            {cargo.knownCargoQuantity}

                            known cargo units

                        </span>

                    </div>

                    {#if utilization}

                        <div class="h-2 overflow-hidden rounded-full
                                    bg-surface-elevated"
                             aria-hidden="true">

                            <div
                                    class={`h-full rounded-full
                                    ${cargo.payload.status === 'EXCEEDS_CAPACITY'

                                        ? 'bg-red-500'

                                        : cargo.payload.status === 'INDETERMINATE'

                                            ? 'bg-amber-500'

                                            : 'bg-emerald-500'}`}

                                    style:width={`${utilization.barWidth}%`}
                            ></div>

                        </div>

                        <p class="text-xs text-content-secondary">

                            {cargo.payload.completeWeightInformation

                                ? ''

                                : 'Known lower bound: '}

                            {utilization.percentage}% of payload capacity

                        </p>

                    {/if}

                </summary>

                <div class="space-y-4 border-t
                            border-border-default p-3">

                    <!-- Spatial evidence -->

                    <div class="space-y-2">

                        <div class="flex justify-between gap-2">

                            <h6 class="text-sm font-medium text-white">

                                Spatial assessment

                            </h6>

                            <span class={`rounded px-2 py-1 text-xs
                                ${statusClass(cargo.spatial.status)}`}>

                                {spatialLabels[cargo.spatial.status]}

                            </span>

                        </div>

                        <p class="text-xs text-content-secondary">

                            {spatialReasonLabels[cargo.spatial.reason]}

                        </p>

                        <dl class="grid gap-3 sm:grid-cols-2">

                            <div>

                                <dt class="text-xs text-content-secondary">

                                    Known cargo volume

                                </dt>

                                <dd class="text-sm text-white">

                                    {formatVolume(
                                        cargo.spatial.knownCargoVolumeCubicMm
                                    )}

                                </dd>

                            </div>

                            <div>

                                <dt class="text-xs text-content-secondary">

                                    Available volume

                                </dt>

                                <dd class="text-sm text-white">

                                    {formatVolume(
                                        cargo.spatial.availableVolumeCubicMm
                                    )}

                                </dd>

                            </div>

                            <div>

                                <dt class="text-xs text-content-secondary">

                                    Validated placements

                                </dt>

                                <dd class="text-sm text-white">

                                    {cargo.spatial.status === 'FITS'

                                        ? cargo.spatial.placements.length

                                        : 'Not established'}

                                </dd>

                            </div>

                            <div>

                                <dt class="text-xs text-content-secondary">

                                    Shipments aboard

                                </dt>

                                <dd class="text-sm text-white">

                                    {cargo.shipmentsAboard.length === 0

                                        ? 'None'

                                        : cargo.shipmentsAboard
                                            .map(shipmentLabel)
                                            .join(', ')}

                                </dd>

                            </div>

                        </dl>

                    </div>

                    <!-- Uncertainty -->

                    {#if !cargo.completeCargoComposition ||
                    !cargo.payload.completeWeightInformation ||
                    !cargo.spatial.completeCargoDimensions}

                        <div class="space-y-1 rounded-lg
                                    border border-amber-500/30
                                    bg-amber-500/5 p-3
                                    text-xs text-amber-300">

                            <p class="font-medium">

                                Incomplete cargo information

                            </p>

                            {#if cargo.shipmentsWithoutCargoComposition.length}

                                <p>

                                    Missing composition:

                                    {cargo.shipmentsWithoutCargoComposition
                                        .map(shipmentLabel)
                                        .join(', ')}

                                </p>

                            {/if}

                            {#if cargo.payload.cargoLinesWithoutWeight.length}

                                <p>

                                    {cargo.payload.cargoLinesWithoutWeight.length}

                                    cargo line(s) have unknown weight.

                                </p>

                            {/if}

                            {#if cargo.spatial.cargoLinesWithoutDimensions.length}

                                <p>

                                    {cargo.spatial.cargoLinesWithoutDimensions.length}

                                    cargo line(s) have unknown dimensions.

                                </p>

                            {/if}

                        </div>

                    {/if}

                    <!-- Retained cargo transitions -->

                    <div class="space-y-2">

                        <h6 class="text-sm font-medium text-white">

                            Loading transition

                        </h6>

                        <p class="text-sm text-content-secondary">

                            {transitionLabels[stop.transition.status]}

                        </p>

                        {#if stop.transition.changedRetainedPositions !== null}

                            <p class="text-xs text-content-secondary">

                                Changed retained positions:

                                {stop.transition.changedRetainedPositions}

                                ·

                                Unchanged:

                                {stop.transition.unchangedRetainedPositions}

                            </p>

                        {/if}

                        <p class="text-xs text-content-secondary">

                            Reconfiguration:

                            {reconfigurationLabels[
                                stop.transition.reconfigurationAssumption
                                ]}

                        </p>

                    </div>

                </div>

            </details>

        {/each}

    </section>

    <!-- Preliminary versus equipment-specific temporal results -->

    <section class="space-y-3">

        <h5 class="font-medium text-white">

            Schedule comparison

        </h5>

        <div class="grid gap-3 sm:grid-cols-2">

            <div class="rounded-lg border border-border-default p-3">

                <p class="text-xs text-content-secondary">

                    Preliminary assessment

                </p>

                <p class={`mt-2 rounded px-2 py-1 text-sm
                    ${statusClass(
                        result.preliminaryAssessment.temporalStatus
                    )}`}>

                    {temporalLabels[
                        result.preliminaryAssessment.temporalStatus
                        ]}

                </p>

            </div>

            <div class="rounded-lg border border-border-default p-3">

                <p class="text-xs text-content-secondary">

                    Equipment-specific assessment

                </p>

                <p class={`mt-2 rounded px-2 py-1 text-sm
                    ${statusClass(
                        result.equipmentAssessment.temporalStatus
                    )}`}>

                    {temporalLabels[
                        result.equipmentAssessment.temporalStatus
                        ]}

                </p>

            </div>

        </div>

        <details class="rounded-lg border border-border-default">

            <summary class="cursor-pointer p-3 text-sm text-white">

                Equipment-specific schedule and estimation evidence

            </summary>

            <div class="p-3">

                <TransportationSequenceDetails

                        assessment={result.equipmentAssessment}

                        referenceShipment={result.referenceShipment.reference}

                        candidateShipment={result.candidateShipment.reference}

                />

            </div>

        </details>

    </section>

    <p class="text-xs text-content-secondary">

        This assessment uses baseline equipment specifications and
        the planned shipments only. Validated arrangements do not
        establish physical unloading accessibility, equipment
        availability, axle-weight compliance, road suitability,
        or dispatch readiness. No equipment has been reserved.

    </p>

</section>