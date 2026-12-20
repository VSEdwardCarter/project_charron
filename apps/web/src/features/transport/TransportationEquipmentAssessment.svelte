<script lang="ts">

    import { onDestroy } from 'svelte'

    import { getEquipment }
        from '../../lib/api/equipment'

    import {

        getEquipmentCargoSpaces,

        cargoSpaceTypeLabels,

        type EquipmentCargoSpace

    } from '../../lib/api/equipmentCargoSpaces'

    import {

        categoryLabels,

        type Equipment

    } from '../../lib/models/equipment'

    import {

        ApiError,

        getOperationalErrorMessage

    } from '../../lib/api/apiError'

    import {

        assessTransportationEquipment,

        type TransportationEquipmentAssessmentResult

    } from '../../lib/api/transportationEquipmentAssessment'

    import type {

        ShipmentGeographicSnapshot,

        ShipmentGeographicSequence

    } from '../../lib/api/shipmentGeographicDiscovery'

    import EquipmentAssessmentDetails
        from './EquipmentAssessmentDetails.svelte'

    import TransportationRoadRouting
        from './TransportationRoadRouting.svelte'

    interface Props {

        referenceShipment: ShipmentGeographicSnapshot

        candidateShipment: ShipmentGeographicSnapshot

        sequence: ShipmentGeographicSequence

        initialArrivalAt: string
    }

    let {

        referenceShipment,

        candidateShipment,

        sequence,

        initialArrivalAt

    }: Props = $props()

    // ========================================================
    // Selection state
    // ========================================================

    let expanded = $state(false)

    let equipment = $state<Equipment[]>([])

    let cargoSpaces = $state<EquipmentCargoSpace[]>([])

    let selectedEquipmentId = $state('')

    let selectedCargoSpaceId = $state('')

    let loadingEquipment = $state(false)

    let loadingCargoSpaces = $state(false)

    let assessing = $state(false)

    let refreshRequired = $state(false)

    let error = $state<string | null>(null)

    let result =
        $state.raw<TransportationEquipmentAssessmentResult | null>(null)

    let equipmentController: AbortController | null = null

    let cargoSpaceController: AbortController | null = null

    let assessmentController: AbortController | null = null

    let active = true

    let canAssess = $derived(

        !refreshRequired &&

        !loadingEquipment &&

        !loadingCargoSpaces &&

        !assessing &&

        equipment.some(item =>
            item.id === selectedEquipmentId
        ) &&

        cargoSpaces.some(space =>

            space.id === selectedCargoSpaceId &&

            space.equipmentId === selectedEquipmentId
        )
    )

    // ========================================================
    // Request cancellation
    // ========================================================

    function invalidateAssessment(): void {

        assessmentController?.abort()

        assessmentController = null

        assessing = false

        result = null
    }

    function matchesSelectedScenario(

        assessment: TransportationEquipmentAssessmentResult

    ): boolean {

        return (

            assessment.equipment.equipmentId === selectedEquipmentId &&

            assessment.equipment.cargoSpace.cargoSpaceId ===
                selectedCargoSpaceId &&

            assessment.referenceShipment.shipmentId ===
                referenceShipment.shipmentId &&

            assessment.referenceShipment.demandRevision ===
                referenceShipment.demandRevision &&

            assessment.candidateShipment.shipmentId ===
                candidateShipment.shipmentId &&

            assessment.candidateShipment.demandRevision ===
                candidateShipment.demandRevision &&

            assessment.sequence === sequence &&

            Date.parse(assessment.initialArrivalAt) ===
                Date.parse(initialArrivalAt)
        )
    }

    function updateEquipmentAssessmentFromRouting(

        updated: TransportationEquipmentAssessmentResult

    ): void {

        if (result && matchesSelectedScenario(updated)) {

            result = updated
        }
    }

    function requireTransportationRefresh(): void {

        invalidateAssessment()

        refreshRequired = true

        error =
            'Shipment demand has changed. Refresh the transportation opportunity.'
    }

    function cancelCargoSpaceRequest(): void {

        cargoSpaceController?.abort()

        cargoSpaceController = null

        loadingCargoSpaces = false

        cargoSpaces = []

        selectedCargoSpaceId = ''
    }

    function closeAssessment(): void {

        expanded = false

        equipmentController?.abort()

        equipmentController = null

        loadingEquipment = false

        cancelCargoSpaceRequest()

        invalidateAssessment()

        equipment = []

        selectedEquipmentId = ''

        error = null
    }

    // ========================================================
    // Retrieve equipment only on demand
    // ========================================================

    async function loadEquipment(): Promise<void> {

        equipmentController?.abort()

        cancelCargoSpaceRequest()

        invalidateAssessment()

        equipment = []

        selectedEquipmentId = ''

        const current = new AbortController()

        equipmentController = current

        loadingEquipment = true

        error = null

        try {

            const response =
                await getEquipment(current.signal)

            if (

                !active ||

                current.signal.aborted ||

                equipmentController !== current

            ) {

                return
            }

            equipment = response

        } catch (failure) {

            if (

                !active ||

                current.signal.aborted ||

                equipmentController !== current

            ) {

                return
            }

            error = getOperationalErrorMessage(

                failure,

                'Unable to retrieve equipment.'
            )

        } finally {

            if (active && equipmentController === current) {

                equipmentController = null

                loadingEquipment = false
            }
        }
    }

    function openAssessment(): void {

        if (expanded) {

            return
        }

        expanded = true

        if (!refreshRequired) {

            void loadEquipment()
        }
    }

    // ========================================================
    // Selected equipment cargo spaces
    // ========================================================

    async function selectEquipment(
        equipmentId: string
    ): Promise<void> {

        cancelCargoSpaceRequest()

        invalidateAssessment()

        selectedEquipmentId = equipmentId

        error = null

        if (!equipmentId) {

            return
        }

        const current = new AbortController()

        cargoSpaceController = current

        loadingCargoSpaces = true

        try {

            const response =
                await getEquipmentCargoSpaces(

                    equipmentId,

                    current.signal
                )

            if (

                !active ||

                current.signal.aborted ||

                cargoSpaceController !== current ||

                equipmentId !== selectedEquipmentId

            ) {

                return
            }

            cargoSpaces = response.filter(
                space => space.equipmentId === equipmentId
            )

            if (cargoSpaces.length === 1) {

                selectedCargoSpaceId = cargoSpaces[0].id
            }

        } catch (failure) {

            if (

                !active ||

                current.signal.aborted ||

                cargoSpaceController !== current

            ) {

                return
            }

            error = getOperationalErrorMessage(

                failure,

                'Unable to retrieve equipment cargo spaces.'
            )

        } finally {

            if (active && cargoSpaceController === current) {

                cargoSpaceController = null

                loadingCargoSpaces = false
            }
        }
    }

    function selectCargoSpace(cargoSpaceId: string): void {

        invalidateAssessment()

        selectedCargoSpaceId = cargoSpaceId

        error = null
    }

    // ========================================================
    // Equipment-specific transportation assessment
    // ========================================================

    async function evaluateEquipment(): Promise<void> {

        if (!canAssess) {

            return
        }

        invalidateAssessment()

        const current = new AbortController()

        assessmentController = current

        assessing = true

        error = null

        const equipmentId = selectedEquipmentId

        const cargoSpaceId = selectedCargoSpaceId

        try {

            const response =
                await assessTransportationEquipment(

                    referenceShipment.shipmentId,

                    {

                        expectedReferenceDemandRevision:
                        referenceShipment.demandRevision,

                        candidateShipmentId:
                        candidateShipment.shipmentId,

                        expectedCandidateDemandRevision:
                        candidateShipment.demandRevision,

                        sequence,

                        initialArrivalAt,

                        equipmentId,

                        cargoSpaceId
                    },

                    current.signal
                )

            if (

                !active ||

                current.signal.aborted ||

                assessmentController !== current

            ) {

                return
            }

            if (

                equipmentId !== selectedEquipmentId ||

                cargoSpaceId !== selectedCargoSpaceId ||

                response.equipment.equipmentId !== equipmentId ||

                response.equipment.cargoSpace.cargoSpaceId !== cargoSpaceId ||

                response.referenceShipment.shipmentId !==
                referenceShipment.shipmentId ||

                response.referenceShipment.demandRevision !==
                referenceShipment.demandRevision ||

                response.candidateShipment.shipmentId !==
                candidateShipment.shipmentId ||

                response.candidateShipment.demandRevision !==
                candidateShipment.demandRevision ||

                response.sequence !== sequence ||

                Date.parse(response.initialArrivalAt) !==
                Date.parse(initialArrivalAt)

            ) {

                throw new Error(

                    'The returned assessment does not match ' +
                    'the selected transportation scenario.'
                )
            }

            result = response

        } catch (failure) {

            if (

                !active ||

                current.signal.aborted ||

                assessmentController !== current

            ) {

                return
            }

            if (

                failure instanceof ApiError &&

                failure.code ===
                'TRANSPORTATION_SHIPMENT_DEMAND_REVISION_CHANGED'

            ) {

                refreshRequired = true

                error =

                    'Shipment demand has changed. Run a new ' +
                    'transportation assessment before evaluating equipment.'

            } else {

                error = getOperationalErrorMessage(

                    failure,

                    'Unable to assess the selected equipment.'
                )
            }

        } finally {

            if (active && assessmentController === current) {

                assessmentController = null

                assessing = false
            }
        }
    }

    // ========================================================
    // Component lifecycle
    // ========================================================

    onDestroy(() => {

        active = false

        equipmentController?.abort()

        cargoSpaceController?.abort()

        assessmentController?.abort()

        equipmentController = null

        cargoSpaceController = null

        assessmentController = null
    })

</script>

<section class="space-y-4 rounded-lg
                border border-border-default
                bg-surface-base p-4">

    <header class="flex flex-wrap items-center
                   justify-between gap-3">

        <div>

            <h5 class="font-medium text-white">

                Equipment assessment

            </h5>

            <p class="mt-1 text-xs text-content-secondary">

                Evaluate this transportation sequence using
                registered equipment and a selected cargo space.

            </p>

        </div>

        {#if expanded}

            <button
                    type="button"
                    onclick={closeAssessment}
                    class="rounded-lg border border-border-strong
                       px-3 py-2 text-xs hover:bg-surface-hover"
            >

                Close assessment

            </button>

        {:else}

            <button
                    type="button"
                    onclick={openAssessment}
                    class="rounded-lg bg-action-primary
                       px-4 py-2 text-sm font-medium
                       text-action-text hover:bg-action-accent"
            >

                Select equipment

            </button>

        {/if}

    </header>

    {#if expanded}

        {#if refreshRequired}

            <p role="alert"
               class="rounded-lg border border-amber-500/30
                      bg-amber-500/5 p-3 text-sm text-amber-300">

                Shipment demand has changed. Run a new
                transportation assessment above to continue.

            </p>

        {:else}

            {#if error}

                <p role="alert"
                   class="rounded-lg border border-amber-500/30
                          bg-amber-500/5 p-3 text-sm text-amber-300">

                    {error}

                </p>

            {/if}

            <div class="grid gap-4 sm:grid-cols-2">

                <label class="space-y-2">

                    <span class="block text-sm text-white">

                        Equipment

                    </span>

                    <select

                            value={selectedEquipmentId}

                            onchange={(event) => void selectEquipment(
                            event.currentTarget.value
                        )}

                            disabled={loadingEquipment}

                            class="w-full rounded-lg border border-border-strong
                               bg-surface-panel px-3 py-2 text-sm text-white
                               disabled:opacity-50"
                    >

                        <option value="">

                            {loadingEquipment

                                ? 'Loading equipment…'

                                : 'Select equipment'}

                        </option>

                        {#each equipment as item (item.id)}

                            <option value={item.id}>

                                {item.name} — {categoryLabels[item.category]}

                            </option>

                        {/each}

                    </select>

                </label>

                <label class="space-y-2">

                    <span class="block text-sm text-white">

                        Cargo space

                    </span>

                    <select

                            value={selectedCargoSpaceId}

                            onchange={(event) => selectCargoSpace(
                            event.currentTarget.value
                        )}

                            disabled={!selectedEquipmentId ||
                            loadingCargoSpaces}

                            class="w-full rounded-lg border border-border-strong
                               bg-surface-panel px-3 py-2 text-sm text-white
                               disabled:opacity-50"
                    >

                        <option value="">

                            {loadingCargoSpaces

                                ? 'Loading cargo spaces…'

                                : 'Select cargo space'}

                        </option>

                        {#each cargoSpaces as space (space.id)}

                            <option value={space.id}>

                                {space.name} — {cargoSpaceTypeLabels[space.type]}

                            </option>

                        {/each}

                    </select>

                </label>

            </div>

            {#if !loadingEquipment && equipment.length === 0}

                <p class="text-sm text-content-secondary">

                    No equipment is currently available for selection.
                    Register equipment in the Resources workspace.

                </p>

            {/if}

            {#if selectedEquipmentId &&
            !loadingCargoSpaces &&
            cargoSpaces.length === 0}

                <p class="text-sm text-content-secondary">

                    No cargo spaces are available for this equipment.
                    Configure a cargo space before assessing it.

                </p>

            {/if}

            <div class="flex flex-wrap items-center gap-3">

                <button
                        type="button"
                        onclick={evaluateEquipment}
                        disabled={!canAssess}
                        class="rounded-lg bg-action-primary
                           px-4 py-2 text-sm font-medium
                           text-action-text hover:bg-action-accent
                           disabled:cursor-not-allowed
                           disabled:opacity-50"
                >

                    {assessing

                        ? 'Assessing equipment…'

                        : 'Assess selected equipment'}

                </button>

                <button
                        type="button"
                        onclick={loadEquipment}
                        disabled={loadingEquipment}
                        class="rounded-lg border border-border-strong
                           px-3 py-2 text-xs hover:bg-surface-hover
                           disabled:opacity-50"
                >

                    Refresh equipment

                </button>

                {#if selectedEquipmentId &&
                !loadingCargoSpaces &&
                cargoSpaces.length === 0}

                    <button
                            type="button"
                            onclick={() => void selectEquipment(
                            selectedEquipmentId
                        )}
                            class="rounded-lg border border-border-strong
                               px-3 py-2 text-xs hover:bg-surface-hover"
                    >

                        Refresh cargo spaces

                    </button>

                {/if}

            </div>

            {#if assessing}

                <p role="status" class="text-sm text-content-secondary">

                    Evaluating cargo weight, spatial arrangements,
                    loading transitions and estimated schedules…

                </p>

            {/if}

            {#if result && matchesSelectedScenario(result)}

                <EquipmentAssessmentDetails {result} />

                <TransportationRoadRouting

                    assessment={result}

                    onAssessmentUpdated={
                        updateEquipmentAssessmentFromRouting
                    }

                    onRefreshRequired={
                        requireTransportationRefresh
                    }

                />

            {/if}

        {/if}

    {/if}

</section>