<script lang="ts">

    import { onDestroy } from 'svelte'

    import {

        ApiError,

        getOperationalErrorMessage

    } from '../../lib/api/apiError'

    import {

        assessTransportationRoadRouting,

        type TransportationRoadRoutingAssessmentResult

    } from '../../lib/api/transportationRoadRoutingAssessment'

    import type {

        TransportationEquipmentAssessmentResult

    } from '../../lib/api/transportationEquipmentAssessment'

    import {

        buildRoadRoutingProfile,

        hasCompleteRoadRoutingProfile,

        type RoadRoutingMeasurementSystem,

        type RoadRoutingProfileFields

    } from '../../lib/models/roadRoutingMeasurements'

    import RoadRoutingAssessmentDetails
        from './RoadRoutingAssessmentDetails.svelte'

    interface Props {

        assessment: TransportationEquipmentAssessmentResult

        onAssessmentUpdated:
            (assessment: TransportationEquipmentAssessmentResult) => void

        onRefreshRequired: () => void
    }

    let {

        assessment,

        onAssessmentUpdated,

        onRefreshRequired

    }: Props = $props()

    let measurementSystem =
        $state<RoadRoutingMeasurementSystem>('US_CUSTOMARY')

    let fields = $state<RoadRoutingProfileFields>({

        weight: '',

        length: '',

        width: '',

        height: '',

        axleCount: ''
    })

    let calculating = $state(false)

    let error = $state<string | null>(null)

    let result =
        $state.raw<TransportationRoadRoutingAssessmentResult | null>(null)

    let controller: AbortController | null = null

    let active = true

    const measurementFields: {

        key: keyof RoadRoutingProfileFields

        label: string

    }[] = [

        {
            key: 'weight',
            label: 'Baseline operating weight'
        },

        {
            key: 'length',
            label: 'Overall vehicle length'
        },

        {
            key: 'width',
            label: 'Overall vehicle width'
        },

        {
            key: 'height',
            label: 'Overall vehicle height'
        },

        {
            key: 'axleCount',
            label: 'Axle count'
        }
    ]

    let profileValidation = $derived.by(() => {

        try {

            return {

                profile: buildRoadRoutingProfile(

                    fields,

                    measurementSystem
                ),

                error: null
            }

        } catch (failure) {

            return {

                profile: null,

                error: failure instanceof Error

                    ? failure.message

                    : 'Invalid vehicle profile.'
            }
        }
    })

    let canCalculate = $derived(

        !calculating &&

        profileValidation.profile !== null &&

        hasCompleteRoadRoutingProfile(
            profileValidation.profile
        )
    )

    function measurementUnit(
        key: keyof RoadRoutingProfileFields
    ): string {

        if (key === 'axleCount') {

            return ''
        }

        if (key === 'weight') {

            return measurementSystem === 'METRIC'
                ? 'kg'
                : 'lb'
        }

        return measurementSystem === 'METRIC'
            ? 'm'
            : 'ft'
    }

    // ========================================================
    // Request invalidation
    // ========================================================

    function invalidateRouting(): void {

        controller?.abort()

        controller = null

        calculating = false

        error = null

        result = null
    }

    function updateField(

        key: keyof RoadRoutingProfileFields,

        value: string

    ): void {

        invalidateRouting()

        fields[key] = value
    }

    function changeMeasurementSystem(

        system: RoadRoutingMeasurementSystem

    ): void {

        if (measurementSystem === system) {

            return
        }

        invalidateRouting()

        measurementSystem = system

        // Clear measurement values rather than interpreting
        // an existing value in a different measurement unit.

        fields.weight = ''

        fields.length = ''

        fields.width = ''

        fields.height = ''
    }

    // ========================================================
    // Assessment identity validation
    // ========================================================

    function sameScenario(

        expected: TransportationEquipmentAssessmentResult,

        received: TransportationEquipmentAssessmentResult

    ): boolean {

        return (

            expected.referenceShipment.shipmentId ===
            received.referenceShipment.shipmentId &&

            expected.referenceShipment.demandRevision ===
            received.referenceShipment.demandRevision &&

            expected.candidateShipment.shipmentId ===
            received.candidateShipment.shipmentId &&

            expected.candidateShipment.demandRevision ===
            received.candidateShipment.demandRevision &&

            expected.sequence === received.sequence &&

            expected.equipment.equipmentId ===
            received.equipment.equipmentId &&

            expected.equipment.cargoSpace.cargoSpaceId ===
            received.equipment.cargoSpace.cargoSpaceId &&

            Date.parse(expected.initialArrivalAt) ===
            Date.parse(received.initialArrivalAt)
        )
    }

    // ========================================================
    // Explicit road routing calculation
    // ========================================================

    async function calculateRoadRoute(): Promise<void> {

        if (!canCalculate || !profileValidation.profile) {

            return
        }

        const profile = profileValidation.profile

        const selectedAssessment = assessment

        invalidateRouting()

        const current = new AbortController()

        controller = current

        calculating = true

        try {

            const response =
                await assessTransportationRoadRouting(

                    selectedAssessment.referenceShipment.shipmentId,

                    {

                        expectedReferenceDemandRevision:
                        selectedAssessment.referenceShipment
                            .demandRevision,

                        candidateShipmentId:
                        selectedAssessment.candidateShipment
                            .shipmentId,

                        expectedCandidateDemandRevision:
                        selectedAssessment.candidateShipment
                            .demandRevision,

                        sequence:
                        selectedAssessment.sequence,

                        initialArrivalAt:
                        selectedAssessment.initialArrivalAt,

                        equipmentId:
                        selectedAssessment.equipment.equipmentId,

                        cargoSpaceId:
                        selectedAssessment.equipment.cargoSpace
                            .cargoSpaceId,

                        baselineProfile:
                        profile
                    },

                    current.signal
                )

            if (

                !active ||

                current.signal.aborted ||

                controller !== current ||

                assessment !== selectedAssessment

            ) {

                return
            }

            if (!sameScenario(

                selectedAssessment,

                response.equipmentAssessment

            )) {

                throw new Error(

                    'The returned road routing assessment does not ' +

                    'match the selected transportation scenario.'
                )
            }

            // The road routing endpoint reconstructs the
            // equipment assessment using current domain data.

            onAssessmentUpdated(
                response.equipmentAssessment
            )

            result = response

        } catch (failure) {

            if (

                !active ||

                current.signal.aborted ||

                controller !== current

            ) {

                return
            }

            if (

                failure instanceof ApiError &&

                failure.code ===
                'TRANSPORTATION_SHIPMENT_DEMAND_REVISION_CHANGED'

            ) {

                onRefreshRequired()

            } else if (

                failure instanceof ApiError &&

                failure.code ===
                'TRANSPORTATION_ROAD_ROUTING_UNAVAILABLE'

            ) {

                error =

                    'Road routing is currently unavailable. ' +

                    'The existing equipment assessment remains available.'

            } else {

                error = getOperationalErrorMessage(

                    failure,

                    'Unable to calculate road routes.'
                )
            }

        } finally {

            if (active && controller === current) {

                controller = null

                calculating = false
            }
        }
    }

    // ========================================================
    // Lifecycle
    // ========================================================

    onDestroy(() => {

        active = false

        controller?.abort()

        controller = null
    })

</script>

<section class="space-y-4 rounded-lg border
                border-border-default bg-surface-base p-4">

    <header class="space-y-1">

        <h5 class="font-medium text-white">

            Road routing assessment

        </h5>

        <p class="text-sm text-content-secondary">

            Enter the operating characteristics of the complete
            vehicle configuration before adding the planned shipments.

        </p>

    </header>

    <label class="block max-w-xs space-y-2">

        <span class="block text-sm text-white">

            Measurement system

        </span>

        <select
                value={measurementSystem}
                onchange={(event) => changeMeasurementSystem(
                event.currentTarget.value as RoadRoutingMeasurementSystem
            )}
                class="w-full rounded-lg border border-border-strong
                   bg-surface-panel px-3 py-2 text-sm text-white"
        >

            <option value="US_CUSTOMARY">

                US customary (lb, ft)

            </option>

            <option value="METRIC">

                Metric (kg, m)

            </option>

        </select>

    </label>

    <p class="text-xs text-content-secondary">

        Changing the measurement system clears entered weight
        and dimensions so they cannot be interpreted in
        incorrect units.

    </p>

    <div class="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">

        {#each measurementFields as field (field.key)}

            <label class="space-y-2">

                <span class="block text-sm text-white">

                    {field.label}

                    {#if measurementUnit(field.key)}

                        ({measurementUnit(field.key)})

                    {/if}

                </span>

                <input
                        type="text"
                        inputmode={field.key === 'axleCount'
                        ? 'numeric'
                        : 'decimal'}
                        maxlength="32"
                        value={fields[field.key]}
                        oninput={(event) => updateField(
                        field.key,
                        event.currentTarget.value
                    )}
                        placeholder="Enter value"
                        class="w-full rounded-lg border border-border-strong
                           bg-surface-panel px-3 py-2
                           text-sm text-white"
                />

            </label>

        {/each}

    </div>

    <p class="text-xs text-content-secondary">

        Baseline weight includes the operating tractor and trailer
        or complete vehicle, fuel, onboard equipment, and any
        existing cargo not included in the planned shipments.

        Overall dimensions are exterior operating dimensions,
        not cargo space dimensions or rated capacity.

    </p>

    {#if profileValidation.error}

        <p role="alert" class="text-sm text-amber-300">

            {profileValidation.error}

        </p>

    {/if}

    <div class="flex flex-wrap items-center gap-3">

        <button
                type="button"
                onclick={calculateRoadRoute}
                disabled={!canCalculate}
                class="rounded-lg bg-action-primary
                   px-4 py-2 text-sm font-medium
                   text-action-text hover:bg-action-accent
                   disabled:cursor-not-allowed disabled:opacity-50"
        >

            {calculating

                ? 'Calculating road routes…'

                : 'Calculate road route'}

        </button>

        {#if calculating || result}

            <button
                    type="button"
                    onclick={invalidateRouting}
                    class="rounded-lg border border-border-strong
                       px-3 py-2 text-xs hover:bg-surface-hover"
            >

                {calculating
                    ? 'Cancel'
                    : 'Clear route'}

            </button>

        {/if}

    </div>

    {#if calculating}

        <p role="status" class="text-sm text-content-secondary">

            Refreshing the equipment assessment and calculating
            road routes using the cargo weight aboard each transfer…

        </p>

    {/if}

    {#if error}

        <p role="alert"
           class="rounded-lg border border-amber-500/30
                  bg-amber-500/5 p-3 text-sm text-amber-300">

            {error}

        </p>

    {/if}

    {#if result}

        {#key result}

            <RoadRoutingAssessmentDetails {result} />

        {/key}

    {/if}

</section>