<script lang="ts">

    import { onMount } from 'svelte'

    import {
        discoverShipmentGeography,
        GEOGRAPHIC_DISCOVERY_DEFAULT_PAGE_SIZE,
        type GeographicTransportationPattern,
        type GeographicCompatibilityStatus,
        type GeographicCompatibilityCriterion,
        type GeographicCriterionStatus,
        type GeographicCriterionEvaluation,
        type ShipmentGeographicDiscoveryResult,
        type ShipmentGeographicSequence
    } from '../../lib/api/shipmentGeographicDiscovery'

    import {
        getOperationalErrorMessage
    } from '../../lib/api/apiError'

    import {

        assessTransportationOpportunities,
        toGeographicDiscoveryResult,

        type TransportationOpportunityAssessmentResult,
        type TransportationTemporalStatus

    } from '../../lib/api/transportationOpportunityAssessment'

    import TransportationSequenceDetails
        from './TransportationSequenceDetails.svelte'

    import TransportationEquipmentAssessment
        from './TransportationEquipmentAssessment.svelte'

    interface Props {

        shipmentId: string

        shipmentReference: string

        availableForPickupAt: string

        deliveryWindowStart: string

        deliveryWindowEnd: string
    }

    let {

        shipmentId,

        shipmentReference,

        availableForPickupAt,

        deliveryWindowStart,

        deliveryWindowEnd

    }: Props = $props()

    // ========================================================
    // Discovery state
    // ========================================================

    type AssessmentMode =
        | 'GEOGRAPHIC'
        | 'TRANSPORTATION'

    let assessmentMode =
        $state<AssessmentMode>('GEOGRAPHIC')

    let initialArrivalAt = $state('')

    let transportationResult =
        $state<TransportationOpportunityAssessmentResult | null>(null)

    let windowStart = $state('')

    let windowEnd = $state('')

    let pattern =
        $state<GeographicTransportationPattern>('CONSOLIDATED')

    let distanceUnit = $state<'MI' | 'KM'>('MI')

    let result =
        $state<ShipmentGeographicDiscoveryResult | null>(null)

    let loading = $state(false)

    let error = $state<string | null>(null)

    let controller: AbortController | null = null

    type AssessmentTab =
        | 'GEOGRAPHIC'
        | 'TEMPORAL'
        | 'EQUIPMENT'
        | 'MAP'

    let selectedCandidateId = $state<string | null>(null)

    let selectedSequenceId =
        $state<ShipmentGeographicSequence | null>(null)

    let assessmentTab =
        $state<AssessmentTab>('GEOGRAPHIC')

    let selectedCandidate = $derived(
        result?.candidates.find(candidate =>
            candidate.shipment.shipmentId === selectedCandidateId
        )
    )

    let selectedSequence = $derived(
        selectedCandidate?.sequences.find(sequence =>
            sequence.sequence === selectedSequenceId
        )
    )

    const assessmentTabs: {
        id: AssessmentTab
        label: string
    }[] = [
        { id: 'GEOGRAPHIC', label: 'Geographic' },
        { id: 'TEMPORAL', label: 'Temporal' },
        { id: 'EQUIPMENT', label: 'Equipment & Loading' },
        { id: 'MAP', label: 'Map' }
    ]

    function clearSelection(): void {

        selectedCandidateId = null
        selectedSequenceId = null
        assessmentTab = 'GEOGRAPHIC'
    }

    function selectCandidate(candidateId: string): void {

        if (loading || queryChanged) return

        const candidate = result?.candidates.find(item =>
            item.shipment.shipmentId === candidateId
        )

        if (!candidate) return

        if (selectedCandidateId === candidateId) return

        selectedCandidateId = candidateId

        selectedSequenceId =
            candidate.representativeSequence

        assessmentTab = 'GEOGRAPHIC'
    }

    function selectSequence(
        sequence: ShipmentGeographicSequence
    ): void {

        if (loading || queryChanged) return

        if (selectedSequenceId === sequence) return

        selectedSequenceId = sequence

        assessmentTab = 'GEOGRAPHIC'
    }

    function changeAssessmentMode(mode: AssessmentMode): void {

        if (loading || assessmentMode === mode) {

            return
        }

        assessmentMode = mode

        result = null

        transportationResult = null

        clearSelection()

        error = null
    }

    let queryChanged = $derived(

        result !== null &&

        (
            pattern !== result.pattern ||

            Date.parse(windowStart) !==
            Date.parse(result.windowStart) ||

            Date.parse(windowEnd) !==
            Date.parse(result.windowEnd) ||

            (
                transportationResult !== null &&

                Date.parse(initialArrivalAt) !==
                Date.parse(transportationResult.initialArrivalAt)
            )
        )
    )

    // ========================================================
    // Presentation contracts
    // ========================================================

    const statusLabels: Record<
        GeographicCompatibilityStatus,
        string
    > = {

        SATISFIES_POLICY: 'Satisfies policy',

        VIOLATES_POLICY: 'Outside policy',

        UNEVALUABLE: 'Unable to evaluate',

        UNCONFIGURED: 'No applicable criteria'
    }

    const temporalStatusLabels: Record<
        TransportationTemporalStatus,
        string
    > = {

        ROBUSTLY_FEASIBLE: 'Robustly feasible',

        CONDITIONALLY_FEASIBLE: 'Conditionally feasible',

        INFEASIBLE: 'Infeasible',

        UNEVALUABLE: 'Unable to evaluate'
    }

    const temporalStatusClasses: Record<
        TransportationTemporalStatus,
        string
    > = {

        ROBUSTLY_FEASIBLE:
            'bg-emerald-500/10 text-emerald-300',

        CONDITIONALLY_FEASIBLE:
            'bg-amber-500/10 text-amber-300',

        INFEASIBLE:
            'bg-red-500/10 text-red-300',

        UNEVALUABLE:
            'bg-slate-500/10 text-content-secondary'
    }

    const criterionLabels: Record<
        GeographicCompatibilityCriterion,
        string
    > = {

        MAXIMUM_ADDITIONAL_DISTANCE:
            'Maximum additional distance',

        MAXIMUM_RELATIVE_DISTANCE_INCREASE:
            'Maximum relative distance increase',

        MINIMUM_CONSOLIDATION_DISTANCE_REDUCTION:
            'Minimum consolidation distance reduction',

        MAXIMUM_EMPTY_TRANSFER_DISTANCE:
            'Maximum empty transfer distance'
    }

    const criterionStatusLabels: Record<
        GeographicCriterionStatus,
        string
    > = {

        SATISFIED: 'Satisfied',

        VIOLATED: 'Violated',

        UNCONFIGURED: 'Not configured',

        NOT_APPLICABLE: 'Not applicable',

        UNEVALUABLE: 'Unable to evaluate'
    }

    const numberFormatter = new Intl.NumberFormat(

        undefined,

        {
            maximumFractionDigits: 2
        }
    )

    // ========================================================
    // Display formatting
    // ========================================================

    function localDateTime(value: string): string {

        const date = new Date(value)

        if (!Number.isFinite(date.getTime())) {

            return ''
        }

        const local = new Date(

            date.getTime() -

            date.getTimezoneOffset() * 60_000
        )

        return local.toISOString().slice(0, 19)
    }

    function formatDate(value: string): string {

        return new Date(value).toLocaleString()
    }

    function formatDistance(value: number): string {

        const converted = distanceUnit === 'MI'

            ? value / 1609.344

            : value / 1000

        const unit = distanceUnit === 'MI'
            ? 'mi'
            : 'km'

        if (converted !== 0 && Math.abs(converted) < 0.01) {

            return converted < 0
                ? `−<0.01 ${unit}`
                : `<0.01 ${unit}`
        }

        return `${numberFormatter.format(converted)} ${unit}`
    }

    function formatPercentage(value: number | null): string {

        if (value === null) {

            return 'Not available'
        }

        return `${numberFormatter.format(value * 100)}%`
    }

    function formatCriterionValue(

        criterion: GeographicCriterionEvaluation,

        value: number | null

    ): string {

        if (value === null) {

            return '—'
        }

        return criterion.criterion ===
        'MAXIMUM_RELATIVE_DISTANCE_INCREASE'

            ? formatPercentage(value)

            : formatDistance(value)
    }

    function statusClass(
        status: GeographicCompatibilityStatus
    ): string {

        switch (status) {

            case 'SATISFIES_POLICY':

                return 'bg-emerald-500/10 text-emerald-300'

            case 'VIOLATES_POLICY':

                return 'bg-amber-500/10 text-amber-300'

            case 'UNEVALUABLE':

                return 'bg-orange-500/10 text-orange-300'

            default:

                return 'bg-slate-500/10 text-content-secondary'
        }
    }

    function sequenceLabel(
        sequence: ShipmentGeographicSequence
    ): string {

        const stops = sequence.match(
            /(?:FIRST|SECOND)_(?:PICKUP|DELIVERY)/g
        ) ?? []

        return stops.map(stop => {

            const shipment = stop.startsWith('FIRST')
                ? 'Reference'
                : 'Candidate'

            const action = stop.endsWith('PICKUP')
                ? 'pickup'
                : 'delivery'

            return `${shipment} ${action}`

        }).join(' → ')
    }

    // ========================================================
    // Geographic discovery
    // ========================================================

    async function loadDiscovery(offset: number): Promise<void> {

        const start = new Date(windowStart)

        const end = new Date(windowEnd)

        if (

            !Number.isFinite(start.getTime()) ||

            !Number.isFinite(end.getTime()) ||

            start.getTime() >= end.getTime()

        ) {

            error =
                'Specify a valid search window with an end after its start.'

            return
        }

        const arrival = new Date(initialArrivalAt)

        if (

            assessmentMode === 'TRANSPORTATION' &&

            !Number.isFinite(arrival.getTime())

        ) {

            error =
                'Specify a valid assumed arrival time at the first pickup.'

            return
        }

        if (offset > 0 && queryChanged) {

            error =
                'Run a new discovery after changing the search criteria.'

            return
        }

        controller?.abort()

        const current = new AbortController()

        controller = current

        loading = true

        error = null

        clearSelection()

        if (offset === 0) {

            result = null

            transportationResult = null
        }

        try {

            const query = {

                windowStart: start.toISOString(),

                windowEnd: end.toISOString(),

                pattern,

                offset,

                limit: GEOGRAPHIC_DISCOVERY_DEFAULT_PAGE_SIZE
            }

            let response: ShipmentGeographicDiscoveryResult

            let completedAssessment:
                TransportationOpportunityAssessmentResult | null = null

            if (assessmentMode === 'TRANSPORTATION') {

                completedAssessment =
                    await assessTransportationOpportunities(

                        shipmentId,

                        {
                            ...query,

                            initialArrivalAt: arrival.toISOString()
                        },

                        current.signal
                    )

                response =
                    toGeographicDiscoveryResult(completedAssessment)

            } else {

                response = await discoverShipmentGeography(

                    shipmentId,

                    query,

                    current.signal
                )
            }

            if (

                current.signal.aborted ||

                controller !== current

            ) {

                return
            }

            transportationResult = completedAssessment

            result = response

        } catch (failure) {

            if (

                current.signal.aborted ||

                controller !== current

            ) {

                return
            }

            error = getOperationalErrorMessage(

                failure,

                assessmentMode === 'TRANSPORTATION'
                    ? 'Unable to assess transportation opportunities.'
                    : 'Unable to discover geographic shipment opportunities.'
            )

        } finally {

            if (controller === current) {

                loading = false

                controller = null
            }
        }
    }

    function submitDiscovery(event: SubmitEvent): void {

        event.preventDefault()

        if (!loading) {

            void loadDiscovery(0)
        }
    }

    // ========================================================
    // Component lifecycle
    // ========================================================

    onMount(() => {

        windowStart = localDateTime(deliveryWindowStart)

        windowEnd = localDateTime(deliveryWindowEnd)

        initialArrivalAt =
            localDateTime(availableForPickupAt)

        return () => {

            controller?.abort()

            controller = null
        }
    })

</script>

<section class="space-y-5">

    <header class="space-y-2">

        <h3 class="text-lg font-semibold text-white">
            Transportation Opportunities
        </h3>

        <p class="text-sm text-content-secondary">
            Reference shipment: {shipmentReference}
        </p>

        <p class="text-sm text-content-secondary">
            Evaluate pending shipment opportunities using geographic
            compatibility and preliminary transportation estimates.
        </p>

    </header>

    <div
            role="group"
            aria-label="Transportation assessment mode"
            class="flex flex-wrap gap-2 border-b
                   border-border-default pb-3"
    >

        <button
                type="button"
                aria-pressed={assessmentMode === 'GEOGRAPHIC'}
                disabled={loading}
                onclick={() => changeAssessmentMode('GEOGRAPHIC')}
                class={`rounded-lg px-4 py-2 text-sm font-medium
                    ${assessmentMode === 'GEOGRAPHIC'
                        ? 'bg-action-primary text-action-text'
                        : 'text-content-secondary hover:bg-surface-hover'}
                    disabled:opacity-50`}
        >
            Geographic Discovery
        </button>

        <button
                type="button"
                aria-pressed={assessmentMode === 'TRANSPORTATION'}
                disabled={loading}
                onclick={() => changeAssessmentMode('TRANSPORTATION')}
                class={`rounded-lg px-4 py-2 text-sm font-medium
                    ${assessmentMode === 'TRANSPORTATION'
                        ? 'bg-action-primary text-action-text'
                        : 'text-content-secondary hover:bg-surface-hover'}
                    disabled:opacity-50`}
        >
            Transportation Assessment
        </button>

    </div>

    <form onsubmit={submitDiscovery} class="space-y-4">

        <div class="grid gap-4 md:grid-cols-2">

            <label class="space-y-2 text-sm">

                <span class="block text-content-secondary">
                    Search window start
                </span>

                <input
                        type="datetime-local"
                        step="1"
                        required
                        bind:value={windowStart}
                        disabled={loading}
                        class="w-full rounded-lg
                           border border-border-strong
                           bg-transparent px-3 py-2 text-white"
                />

            </label>

            <label class="space-y-2 text-sm">

                <span class="block text-content-secondary">
                    Search window end
                </span>

                <input
                        type="datetime-local"
                        step="1"
                        required
                        bind:value={windowEnd}
                        disabled={loading}
                        class="w-full rounded-lg
                           border border-border-strong
                           bg-transparent px-3 py-2 text-white"
                />

            </label>

            <label class="space-y-2 text-sm">

                <span class="block text-content-secondary">
                    Transportation pattern
                </span>

                <select
                        bind:value={pattern}
                        disabled={loading}
                        class="w-full rounded-lg
                           border border-border-strong
                           bg-surface-hover px-3 py-2 text-white"
                >

                    <option value="CONSOLIDATED">
                        Consolidated transportation
                    </option>

                    <option value="SEQUENTIAL">
                        Sequential transportation
                    </option>

                </select>

            </label>

            <label class="space-y-2 text-sm">

                <span class="block text-content-secondary">
                    Distance units
                </span>

                <select
                        bind:value={distanceUnit}
                        class="w-full rounded-lg
                           border border-border-strong
                           bg-surface-hover px-3 py-2 text-white"
                >

                    <option value="MI">Miles</option>

                    <option value="KM">Kilometers</option>

                </select>

            </label>

        </div>

        {#if assessmentMode === 'TRANSPORTATION'}

            <label class="block space-y-2 text-sm">

                <span class="block text-content-secondary">
                    Assumed arrival at first pickup
                </span>

                <input
                        type="datetime-local"
                        step="1"
                        required
                        bind:value={initialArrivalAt}
                        disabled={loading}
                        class="w-full rounded-lg
                               border border-border-strong
                               bg-transparent px-3 py-2 text-white"
                />

                <span class="block text-xs text-content-secondary">
                    Applied to whichever shipment is picked up first
                    in each evaluated sequence. Travel to that first
                    pickup is not included.
                </span>

            </label>

        {/if}

        <p class="text-xs text-content-secondary">
            Search window times use your local time zone.
            Distances are geographic estimates, not road routes.
        </p>

        <button
                type="submit"
                disabled={loading}
                class="rounded-lg bg-action-primary
                   px-4 py-2.5 text-sm font-medium
                   text-action-text hover:bg-action-accent
                   disabled:cursor-not-allowed disabled:opacity-50"
        >

            {loading
                ? 'Evaluating opportunities…'
                : assessmentMode === 'TRANSPORTATION'
                    ? 'Assess transportation opportunities'
                    : 'Discover opportunities'}

        </button>

    </form>

    {#if error}

        <p
                role="alert"
                class="rounded-lg border border-amber-500/30
                   bg-amber-500/10 p-4 text-sm text-amber-300"
        >
            {error}
        </p>

    {/if}

    {#if result}

        {#if queryChanged}

            <p
                    role="status"
                    class="text-sm text-amber-300"
            >
                Search criteria have changed.
                The results below belong to the previous search.
                Run discovery again to update them.
            </p>

        {/if}

        <div class="space-y-3">

            <div class="flex flex-wrap justify-between gap-3">

                <div>

                    <h4 class="font-medium text-white">
                        {result.totalCandidates}
                        candidate opportunities
                    </h4>

                    <p class="text-xs text-content-secondary">

                        {result.pattern === 'CONSOLIDATED'
                            ? 'Consolidated transportation'
                            : 'Sequential transportation'}

                        · {result.policy.resolutionLevel === 'SYSTEM_DEFAULT'
                            ? 'CHARRON system defaults'
                            : 'Organization geographic policy'}

                        · Revision {result.policy.policyRevision}

                    </p>

                </div>

                <p class="text-xs text-content-secondary">

                    {formatDate(result.windowStart)}

                    —

                    {formatDate(result.windowEnd)}

                </p>

            </div>

            <div class="grid grid-cols-2 gap-3 xl:grid-cols-4">

                <div class="rounded-lg border border-border-default p-3">

                    <p class="text-2xl font-semibold text-emerald-300">
                        {result.statusCounts.satisfiesPolicy}
                    </p>

                    <p class="text-xs text-content-secondary">
                        Satisfies policy
                    </p>

                </div>

                <div class="rounded-lg border border-border-default p-3">

                    <p class="text-2xl font-semibold text-amber-300">
                        {result.statusCounts.violatesPolicy}
                    </p>

                    <p class="text-xs text-content-secondary">
                        Outside policy
                    </p>

                </div>

                <div class="rounded-lg border border-border-default p-3">

                    <p class="text-2xl font-semibold text-orange-300">
                        {result.statusCounts.unevaluable}
                    </p>

                    <p class="text-xs text-content-secondary">
                        Unable to evaluate
                    </p>

                </div>

                <div class="rounded-lg border border-border-default p-3">

                    <p class="text-2xl font-semibold text-white">
                        {result.statusCounts.unconfigured}
                    </p>

                    <p class="text-xs text-content-secondary">
                        Policy not configured
                    </p>

                </div>

            </div>

        </div>

        {#if transportationResult}

            <div class="space-y-3 rounded-lg
                        border border-border-default
                        bg-surface-base p-4">

                <h5 class="text-sm font-medium text-white">
                    Transportation assessment assumptions
                </h5>

                <dl class="grid gap-3 text-sm sm:grid-cols-2">

                    <div>

                        <dt class="text-xs text-content-secondary">
                            Assumed arrival at first pickup
                        </dt>

                        <dd class="mt-1 text-white">
                            {formatDate(transportationResult.initialArrivalAt)}
                        </dd>

                    </div>

                    <div>

                        <dt class="text-xs text-content-secondary">
                            Travel estimation basis
                        </dt>

                        <dd class="mt-1 text-white">

                            {transportationResult.travelPolicy.basisReference
                                .startsWith('charron:')
                                ? 'CHARRON system default'
                                : 'Organization travel policy'}

                            · Revision
                            {transportationResult.travelPolicy.policyRevision}

                        </dd>

                    </div>

                    <div>

                        <dt class="text-xs text-content-secondary">
                            Organization handling profile revision
                        </dt>

                        <dd class="mt-1 text-white">

                            {transportationResult.organizationHandlingProfileRevision}

                        </dd>

                    </div>

                    <div>

                        <dt class="text-xs text-content-secondary">
                            Scenario
                        </dt>

                        <dd class="mt-1 text-white">

                            Preliminary shipment transportation

                        </dd>

                    </div>

                </dl>

                <p class="text-xs text-content-secondary">
                    Geographic compatibility is evaluated separately from
                    temporal feasibility. Results do not establish available
                    equipment, loading feasibility or dispatch readiness.
                </p>

            </div>

        {/if}

        {#if result.policy.resolutionLevel === 'SYSTEM_DEFAULT'}

            <p class="text-sm text-content-secondary">
                Geographic compatibility is evaluated using CHARRON
                system defaults. Organization administrators can
                customize these thresholds in Planning Configuration.
            </p>

        {/if}

        {#if result.candidates.length === 0}

            <p
                    role="status"
                    class="rounded-lg border border-border-default
                       p-4 text-sm text-content-secondary"
            >

                {result.totalCandidates === 0

                    ? 'No pending shipment candidates were found in this window.'

                    : 'There are no candidates on this page. Refresh the discovery.'}

            </p>

        {:else}

            <div class="overflow-hidden rounded-lg
                        border border-border-default">

                <div class="max-h-96 overflow-auto">

                    <table
                        aria-label="Candidate transportation opportunities"
                        class="w-full text-left text-sm"
                    >

                        <thead class="sticky top-0 z-10
                                      bg-surface-elevated
                                      text-xs text-content-secondary">

                            <tr>
                                <th scope="col" class="p-3">
                                    Shipment
                                </th>
                                <th scope="col" class="p-3">
                                    Distance
                                </th>
                                <th scope="col" class="p-3">
                                    Distance reduction
                                </th>
                                <th scope="col" class="p-3">
                                    Empty transfer
                                </th>
                                <th scope="col" class="p-3">
                                    Geographic
                                </th>
                            </tr>

                        </thead>

                        <tbody class="divide-y divide-slate-800">

                            {#each result.candidates as candidate (candidate.shipment.shipmentId)}

                                {@const representative =
                                    candidate.sequences.find(item =>
                                        item.sequence ===
                                        candidate.representativeSequence
                                    )
                                }

                                <tr class={selectedCandidateId === candidate.shipment.shipmentId
                                    ? 'bg-action-primary/10'
                                    : 'hover:bg-surface-hover'}>

                                    <td class="p-3">

                                        <button
                                            type="button"
                                            aria-pressed={selectedCandidateId === candidate.shipment.shipmentId}
                                            disabled={loading || queryChanged}
                                            onclick={() => selectCandidate(candidate.shipment.shipmentId)}
                                            class="font-medium text-action-accent
                                                   hover:underline
                                                   disabled:opacity-50"
                                        >
                                            {candidate.shipment.reference}
                                        </button>

                                    </td>

                                    <td class="p-3 text-white whitespace-nowrap">

                                        {representative
                                            ? formatDistance(
                                                representative.estimatedSequenceDistanceMeters
                                            )
                                            : '—'}

                                    </td>

                                    <td class="p-3 whitespace-nowrap">

                                        {#if representative}

                                            <span class={representative.estimatedDistanceReductionMeters > 0
                                                ? 'text-emerald-300'
                                                : representative.estimatedDistanceReductionMeters < 0
                                                    ? 'text-amber-300'
                                                    : 'text-white'}>

                                                {formatDistance(
                                                    representative.estimatedDistanceReductionMeters
                                                )}

                                            </span>

                                        {:else}

                                            —

                                        {/if}

                                    </td>

                                    <td class="p-3 text-content-secondary">

                                        {representative?.pattern === 'SEQUENTIAL'
                                            ? formatDistance(
                                                representative.estimatedEmptyTransferDistanceMeters
                                            )
                                            : '—'}

                                    </td>

                                    <td class="p-3">

                                        <span class={`rounded-full px-3 py-1
                                            text-xs whitespace-nowrap
                                            ${statusClass(candidate.status)}`}>

                                            {statusLabels[candidate.status]}

                                        </span>

                                    </td>

                                </tr>

                            {/each}

                        </tbody>

                    </table>

                </div>

            </div>

        {/if}

        {#if result.totalCandidates > 0}

            <div class="flex flex-wrap items-center justify-between gap-3">

                <p class="text-sm text-content-secondary">

                    {result.candidates.length > 0
                        ? result.offset + 1
                        : 0}

                    —

                    {result.offset + result.candidates.length}

                    of {result.totalCandidates}

                </p>

                <div class="flex gap-2">

                    <button
                            type="button"
                            disabled={loading ||
                            queryChanged ||
                            result.offset === 0}
                            onclick={() => {

                            if (result) {

                                void loadDiscovery(
                                    Math.max(
                                        0,
                                        result.offset - result.limit
                                    )
                                )
                            }
                        }}
                            class="rounded-lg border border-border-strong
                               px-4 py-2 text-sm hover:bg-surface-hover
                               disabled:opacity-50"
                    >
                        Previous
                    </button>

                    <button
                            type="button"
                            disabled={loading ||
                            queryChanged ||
                            result.offset + result.limit >= result.totalCandidates}
                            onclick={() => {

                            if (result) {

                                void loadDiscovery(
                                    result.offset + result.limit
                                )
                            }
                        }}
                            class="rounded-lg border border-border-strong
                               px-4 py-2 text-sm hover:bg-surface-hover
                               disabled:opacity-50"
                    >
                        Next
                    </button>

                </div>

            </div>

        {/if}

        {#if selectedCandidate && !loading && !queryChanged}

            {@const candidate = selectedCandidate}

            {@const transportationCandidate =
                transportationResult?.candidates.find(item =>
                    item.shipment.shipmentId ===
                    candidate.shipment.shipmentId
                )
            }

            <section class="space-y-4 border-t
                            border-border-default pt-5">

                <header class="flex flex-wrap
                               items-start justify-between gap-3">

                    <div>

                        <h4 class="font-semibold text-white">
                            {shipmentReference} +
                            {candidate.shipment.reference}
                        </h4>

                        <p class="mt-1 text-xs text-content-secondary">
                            Candidate delivery window:
                            {formatDate(candidate.shipment.deliveryWindowStart)}
                            —
                            {formatDate(candidate.shipment.deliveryWindowEnd)}
                        </p>

                        <p class="mt-1 text-xs text-content-secondary">
                            Demand revision:
                            {candidate.shipment.demandRevision}
                        </p>

                    </div>

                    <button
                        type="button"
                        onclick={clearSelection}
                        class="rounded-lg border border-border-default
                               px-3 py-2 text-xs text-content-secondary
                               hover:bg-surface-hover"
                    >
                        Clear selection
                    </button>

                </header>

                <h5 class="font-medium text-white">
                    Sequence comparison
                </h5>

                <div class="overflow-x-auto rounded-lg
                            border border-border-default">

                    <table
                        aria-label="Transportation sequence comparison"
                        class="w-full text-left text-sm"
                    >

                        <thead class="bg-surface-elevated
                                      text-xs text-content-secondary">

                            <tr>
                                <th scope="col" class="p-3">
                                    Transportation sequence
                                </th>
                                <th scope="col" class="p-3">
                                    Distance
                                </th>
                                <th scope="col" class="p-3">
                                    Reduction
                                </th>
                                <th scope="col" class="p-3">
                                    Geographic
                                </th>

                                {#if transportationResult}
                                    <th scope="col" class="p-3">
                                        Temporal
                                    </th>
                                {/if}
                            </tr>

                        </thead>

                        <tbody class="divide-y divide-slate-800">

                            {#each candidate.sequences as sequence (sequence.sequence)}

                                {@const temporal =
                                    transportationCandidate?.sequences.find(item =>
                                        item.sequence === sequence.sequence
                                    )
                                }

                                <tr class={selectedSequenceId === sequence.sequence
                                    ? 'bg-action-primary/10'
                                    : 'hover:bg-surface-hover'}>

                                    <td class="p-3">

                                        <button
                                            type="button"
                                            aria-pressed={selectedSequenceId === sequence.sequence}
                                            onclick={() => selectSequence(sequence.sequence)}
                                            class="text-left text-action-accent
                                                   hover:underline"
                                        >

                                            <span class="font-medium">

                                                {sequence.pattern === 'CONSOLIDATED'
                                                    ? 'Consolidated'
                                                    : 'Sequential'}

                                            </span>

                                            <span class="mt-1 block
                                                         text-xs text-content-secondary">

                                                {sequenceLabel(sequence.sequence)}

                                            </span>

                                            {#if sequence.sequence === candidate.representativeSequence}

                                                <span class="mt-1 block text-xs
                                                             text-content-secondary">
                                                    Selected-pattern representative
                                                </span>

                                            {/if}

                                        </button>

                                    </td>

                                    <td class="p-3 whitespace-nowrap text-white">

                                        {formatDistance(
                                            sequence.estimatedSequenceDistanceMeters
                                        )}

                                    </td>

                                    <td class="p-3 whitespace-nowrap">

                                        <span class={sequence.estimatedDistanceReductionMeters > 0
                                            ? 'text-emerald-300'
                                            : sequence.estimatedDistanceReductionMeters < 0
                                                ? 'text-amber-300'
                                                : 'text-white'}>

                                            {formatDistance(
                                                sequence.estimatedDistanceReductionMeters
                                            )}

                                        </span>

                                    </td>

                                    <td class="p-3">

                                        <span class={`rounded-full px-3 py-1
                                            text-xs whitespace-nowrap
                                            ${statusClass(sequence.status)}`}>

                                            {statusLabels[sequence.status]}

                                        </span>

                                    </td>

                                    {#if transportationResult}

                                        <td class="p-3">

                                            {#if temporal}

                                                <span class={`rounded-full px-3 py-1
                                                    text-xs whitespace-nowrap
                                                    ${temporalStatusClasses[temporal.temporalStatus]}`}>

                                                    {temporalStatusLabels[temporal.temporalStatus]}

                                                </span>

                                            {:else}

                                                —

                                            {/if}

                                        </td>

                                    {/if}

                                </tr>

                            {/each}

                        </tbody>

                    </table>

                </div>

                {#if selectedSequence}

                    {@const sequence = selectedSequence}

                    {@const temporalAssessment =
                        transportationCandidate?.sequences.find(item =>
                            item.sequence === sequence.sequence
                        )
                    }

                    {#key `${candidate.shipment.shipmentId}:${sequence.sequence}`}

                        <section class="space-y-4
                                        border-t border-border-default pt-4">

                            <header>

                                <h5 class="font-medium text-white">
                                    Selected sequence
                                </h5>

                                <p class="mt-1 text-sm text-content-secondary">
                                    {sequenceLabel(sequence.sequence)}
                                </p>

                            </header>

                            <div
                                role="group"
                                aria-label="Sequence assessment view"
                                class="flex flex-wrap gap-2
                                       border-b border-border-default pb-3"
                            >

                                {#each assessmentTabs as tab (tab.id)}

                                    {#if tab.id === 'GEOGRAPHIC' ||
                                        tab.id === 'MAP' ||
                                        temporalAssessment}

                                        <button
                                            type="button"
                                            aria-pressed={assessmentTab === tab.id}
                                            onclick={() => assessmentTab = tab.id}
                                            class={`rounded-lg px-4 py-2
                                                text-sm font-medium
                                                ${assessmentTab === tab.id
                                                    ? 'bg-action-primary text-action-text'
                                                    : 'text-content-secondary hover:bg-surface-hover'}`}
                                        >

                                            {tab.label}

                                        </button>

                                    {/if}

                                {/each}

                            </div>

                            {#if assessmentTab === 'GEOGRAPHIC'}

                                <dl class="grid gap-4
                                           sm:grid-cols-2 xl:grid-cols-4">

                                    <div>
                                        <dt class="text-xs text-content-secondary">
                                            Independent distance
                                        </dt>
                                        <dd class="mt-1 text-white">
                                            {formatDistance(
                                                sequence.estimatedIndependentDistanceMeters
                                            )}
                                        </dd>
                                    </div>

                                    <div>
                                        <dt class="text-xs text-content-secondary">
                                            Sequence distance
                                        </dt>
                                        <dd class="mt-1 text-white">
                                            {formatDistance(
                                                sequence.estimatedSequenceDistanceMeters
                                            )}
                                        </dd>
                                    </div>

                                    <div>
                                        <dt class="text-xs text-content-secondary">
                                            Distance reduction
                                        </dt>
                                        <dd class="mt-1 text-white">
                                            {formatDistance(
                                                sequence.estimatedDistanceReductionMeters
                                            )}
                                            ({formatPercentage(
                                                sequence.estimatedDistanceReductionFraction
                                            )})
                                        </dd>
                                    </div>

                                    <div>
                                        <dt class="text-xs text-content-secondary">
                                            Empty transfer
                                        </dt>
                                        <dd class="mt-1 text-white">
                                            {sequence.pattern === 'SEQUENTIAL'
                                                ? formatDistance(
                                                    sequence.estimatedEmptyTransferDistanceMeters
                                                )
                                                : 'Not applicable'}
                                        </dd>
                                    </div>

                                </dl>

                                <div class="overflow-x-auto">

                                    <table class="w-full text-left text-sm">

                                        <thead class="text-xs text-content-secondary">

                                            <tr>
                                                <th scope="col" class="p-3">
                                                    Policy criterion
                                                </th>
                                                <th scope="col" class="p-3">
                                                    Threshold
                                                </th>
                                                <th scope="col" class="p-3">
                                                    Actual
                                                </th>
                                                <th scope="col" class="p-3">
                                                    Evaluation
                                                </th>
                                            </tr>

                                        </thead>

                                        <tbody>

                                            {#each sequence.criteria as criterion (criterion.criterion)}

                                                <tr class="border-t border-border-default">

                                                    <td class="p-3 text-white">
                                                        {criterionLabels[criterion.criterion]}
                                                    </td>

                                                    <td class="p-3 text-content-secondary">
                                                        {formatCriterionValue(
                                                            criterion,
                                                            criterion.configuredValue
                                                        )}
                                                    </td>

                                                    <td class="p-3 text-content-secondary">
                                                        {formatCriterionValue(
                                                            criterion,
                                                            criterion.actualValue
                                                        )}
                                                    </td>

                                                    <td class={criterion.status === 'VIOLATED'
                                                        ? 'p-3 text-amber-300'
                                                        : criterion.status === 'SATISFIED'
                                                            ? 'p-3 text-emerald-300'
                                                            : 'p-3 text-content-secondary'}>

                                                        {criterionStatusLabels[criterion.status]}

                                                    </td>

                                                </tr>

                                            {/each}

                                        </tbody>

                                    </table>

                                </div>

                            {:else if assessmentTab === 'TEMPORAL' && temporalAssessment}

                                <TransportationSequenceDetails
                                    assessment={temporalAssessment}
                                    referenceShipment={shipmentReference}
                                    candidateShipment={candidate.shipment.reference}
                                />

                            {:else if assessmentTab === 'MAP'}

                                {#await import('./ShipmentGeographicMap.svelte')}

                                    <p role="status" class="text-sm text-content-secondary">
                                        Loading sequence map…
                                    </p>

                                {:then module}

                                    <module.default
                                        reference={result.referenceShipment}
                                        candidate={candidate.shipment}
                                        sequence={sequence.sequence}
                                    />

                                {:catch}

                                    <p role="alert" class="text-sm text-amber-300">
                                        Unable to load geographic visualization.
                                    </p>

                                {/await}

                            {/if}

                            {#if transportationResult && temporalAssessment}

                                <div hidden={assessmentTab !== 'EQUIPMENT'}>

                                    <TransportationEquipmentAssessment
                                        referenceShipment={transportationResult.referenceShipment}
                                        candidateShipment={candidate.shipment}
                                        sequence={sequence.sequence}
                                        initialArrivalAt={transportationResult.initialArrivalAt}
                                    />

                                </div>

                            {/if}

                        </section>

                    {/key}

                {/if}

            </section>

        {/if}

        <p class="text-xs text-content-secondary">
            Results are recalculated on every request.

            {#if transportationResult}

                Transportation assessments use estimated travel and handling
                durations. They do not establish actual road routing,
                equipment availability, cargo loading feasibility,
                personnel availability, or dispatch readiness.

            {:else}

                Geographic compatibility does not establish road routing,
                cargo compatibility, equipment availability, load feasibility,
                or temporal feasibility.

            {/if}
        </p>

    {/if}

</section>