<script lang="ts">

    import type {

        TransportationRoadRoutingAssessmentResult,

        RoadRoutingTransfer,

        RoadRoutingFailureReason,

        RoadRoutingNotRoutedReason,

        RoadRoutingLimitation

    } from '../../lib/api/transportationRoadRoutingAssessment'

    import type {

        TransportationStopReference

    } from '../../lib/api/transportationOpportunityAssessment'

    import TransportationRoadRouteMap
        from './TransportationRoadRouteMap.svelte'

    import TransportationSequenceDetails
        from './TransportationSequenceDetails.svelte'

    interface Props {

        result: TransportationRoadRoutingAssessmentResult
    }

    let { result }: Props = $props()

    let transfers = $derived(

        result.roadRoutingAssessment.transfers
    )

    let successful = $derived(

        transfers.filter(
            transfer => transfer.status === 'SUCCESS'
        )
    )

    let failed = $derived(

        transfers.filter(
            transfer => transfer.status === 'FAILURE'
        )
    )

    let notRouted = $derived(

        transfers.filter(
            transfer => transfer.status === 'NOT_ROUTED'
        )
    )

    let coveredDistance = $derived(

        successful.reduce(

            (total, transfer) =>

                total + (transfer.distanceMeters ?? 0),

            0
        )
    )

    let coveredDuration = $derived(

        successful.reduce(

            (total, transfer) =>

                total + (transfer.travelDurationSeconds ?? 0),

            0
        )
    )

    let limitations = $derived(

        Array.from(

            new Set(

                successful.flatMap(
                    transfer => transfer.limitations
                )
            )
        )
    )

    const failureLabels: Record<RoadRoutingFailureReason, string> = {

        INVALID_REQUEST:
            'Invalid routing request',

        REQUEST_LIMIT_EXCEEDED:
            'Routing request exceeds supported limits',

        CAPACITY_EXCEEDED:
            'Routing service is busy',

        INCOMPLETE_VEHICLE_PROFILE:
            'Vehicle profile is incomplete',

        UNSUPPORTED_REQUEST:
            'Routing request is unsupported',

        OUTSIDE_COVERAGE:
            'Outside routing coverage',

        NO_ROUTE_FOUND:
            'No road route found',

        PROVIDER_REJECTED_REQUEST:
            'Routing provider rejected the request',

        PROVIDER_UNAVAILABLE:
            'Routing provider unavailable',

        PROVIDER_TIMEOUT:
            'Routing provider timed out',

        INVALID_PROVIDER_RESPONSE:
            'Routing provider returned invalid data'
    }

    const notRoutedLabels: Record<RoadRoutingNotRoutedReason, string> = {

        SAME_OPERATIONAL_LOCATION:
            'Same operational location',

        COINCIDENT_COORDINATES:
            'Locations share geographic coordinates',

        PAYLOAD_EXCEEDS_CAPACITY:
            'Planned cargo exceeds modeled payload capacity',

        INCOMPLETE_VEHICLE_PROFILE:
            'Insufficient vehicle or cargo weight information',

        GROSS_WEIGHT_OUT_OF_RANGE:
            'Gross operating weight exceeds supported numeric range'
    }

    const limitationLabels: Record<RoadRoutingLimitation, string> = {

        INCOMPLETE_VEHICLE_CHARACTERISTICS:
            'Incomplete vehicle characteristics',

        PROVIDER_VEHICLE_DEFAULTS:
            'Provider uses additional vehicle defaults',

        REGIONAL_GRAPH_COVERAGE:
            'Regional road network coverage',

        INCOMPLETE_ADMINISTRATIVE_DATA:
            'Administrative restriction data incomplete',

        NO_LIVE_TRAFFIC:
            'Live traffic information unavailable',

        NO_ELEVATION_DATA:
            'Elevation data unavailable',

        PARTIAL_CONDITIONAL_RESTRICTIONS:
            'Some conditional road restrictions are not modeled'
    }

    // ========================================================
    // Presentation formatting
    // ========================================================

    function stopLabel(
        action: TransportationStopReference
    ): string {

        const shipment = action.startsWith('FIRST')

            ? result.equipmentAssessment.referenceShipment

            : result.equipmentAssessment.candidateShipment

        return `${shipment.reference} ${
            action.endsWith('PICKUP') ? 'pickup' : 'delivery'
        }`
    }

    function formatWeight(
        value: string | null | undefined
    ): string {

        if (!value || !/^\d+$/.test(value)) {

            return 'Unavailable'
        }

        const grams = BigInt(value)

        const kilograms = grams / BigInt(1000)

        const fraction = (grams % BigInt(1000))

            .toString()

            .padStart(3, '0')

            .replace(/0+$/, '')

        return `${kilograms.toLocaleString()}${
            fraction ? `.${fraction}` : ''
        } kg`
    }

    function formatDistance(
        value: number | null
    ): string {

        if (value === null || !Number.isFinite(value)) {

            return 'Unavailable'
        }

        const kilometers = value / 1000

        const miles = value / 1609.344

        return `${kilometers.toLocaleString(undefined, {

            maximumFractionDigits: 2

        })} km (${miles.toLocaleString(undefined, {

            maximumFractionDigits: 2

        })} mi)`
    }

    function formatDuration(
        value: number | null
    ): string {

        if (value === null || !Number.isFinite(value)) {

            return 'Unavailable'
        }

        const totalSeconds = Math.round(value)

        const hours = Math.floor(totalSeconds / 3600)

        const minutes =
            Math.floor((totalSeconds % 3600) / 60)

        const seconds = totalSeconds % 60

        return [

            hours ? `${hours} hr` : '',

            minutes ? `${minutes} min` : '',

            seconds ? `${seconds} sec` : ''

        ].filter(Boolean).join(' ') || '0 sec'
    }

    function outcomeLabel(
        transfer: RoadRoutingTransfer
    ): string {

        if (transfer.status === 'SUCCESS') {

            return 'Route calculated'
        }

        if (transfer.failureReason) {

            return failureLabels[transfer.failureReason]
        }

        if (transfer.notRoutedReason) {

            return notRoutedLabels[transfer.notRoutedReason]
        }

        return 'Routing unavailable'
    }

    function statusClass(
        transfer: RoadRoutingTransfer
    ): string {

        if (transfer.status === 'SUCCESS') {

            return 'bg-emerald-500/10 text-emerald-300'
        }

        if (transfer.status === 'FAILURE') {

            return 'bg-red-500/10 text-red-300'
        }

        return 'bg-amber-500/10 text-amber-300'
    }

</script>

<section class="space-y-5">

    <div class="grid gap-3 sm:grid-cols-3">

        <div class="rounded-lg border border-border-default p-3">

            <p class="text-xs text-content-secondary">
                Successful road transfers
            </p>

            <p class="mt-2 text-xl font-semibold text-white">

                {successful.length} / {transfers.length}

            </p>

        </div>

        <div class="rounded-lg border border-border-default p-3">

            <p class="text-xs text-content-secondary">

                {successful.length === transfers.length
                    ? 'Total road distance'
                    : 'Calculated road distance'}

            </p>

            <p class="mt-2 font-medium text-white">

                {successful.length
                    ? formatDistance(coveredDistance)
                    : 'Unavailable'}

            </p>

        </div>

        <div class="rounded-lg border border-border-default p-3">

            <p class="text-xs text-content-secondary">

                {successful.length === transfers.length
                    ? 'Estimated driving duration'
                    : 'Calculated driving duration'}

            </p>

            <p class="mt-2 font-medium text-white">

                {successful.length
                    ? formatDuration(coveredDuration)
                    : 'Unavailable'}

            </p>

        </div>

    </div>

    {#if failed.length || notRouted.length}

        <p role="status"
           class="rounded-lg border border-amber-500/30
                  bg-amber-500/5 p-3 text-sm text-amber-300">

            {failed.length} failed and
            {notRouted.length} unperformed transfers.

            Calculated distance and driving duration cover
            successful transfers only.

        </p>

    {/if}

    {#if successful.length}

        <TransportationRoadRouteMap {result} />

    {/if}

    <div class="space-y-3">

        <h5 class="font-medium text-white">

            Transfer routing evidence

        </h5>

        {#each transfers as transfer, index (transfer.departureAction)}

            <article class="space-y-3 rounded-lg
                            border border-border-default p-4">

                <header class="flex flex-wrap items-start
                               justify-between gap-2">

                    <p class="text-sm font-medium text-white">

                        Leg {index + 1}:
                        {stopLabel(transfer.departureAction)}
                        →
                        {stopLabel(transfer.arrivalAction)}

                    </p>

                    <span
                            class={`rounded-full px-2 py-1 text-xs ${
                            statusClass(transfer)
                        }`}
                    >

                        {outcomeLabel(transfer)}

                    </span>

                </header>

                <dl class="grid gap-3 sm:grid-cols-3">

                    <div>

                        <dt class="text-xs text-content-secondary">
                            Gross operating weight
                        </dt>

                        <dd class="mt-1 text-sm text-white">

                            {formatWeight(
                                transfer.vehicleProfile
                                    ?.grossOperatingWeightGrams
                            )}

                        </dd>

                    </div>

                    <div>

                        <dt class="text-xs text-content-secondary">
                            Road distance
                        </dt>

                        <dd class="mt-1 text-sm text-white">

                            {formatDistance(
                                transfer.distanceMeters
                            )}

                        </dd>

                    </div>

                    <div>

                        <dt class="text-xs text-content-secondary">
                            Estimated driving duration
                        </dt>

                        <dd class="mt-1 text-sm text-white">

                            {formatDuration(
                                transfer.travelDurationSeconds
                            )}

                        </dd>

                    </div>

                </dl>

                {#if transfer.provenance}

                    <p class="text-xs text-content-secondary">

                        Provider: {transfer.provenance.provider}

                        {#if transfer.provenance.datasetReference}

                            · Dataset:
                            {transfer.provenance.datasetReference}

                        {/if}

                        · Calculated
                        {new Date(
                            transfer.provenance.calculatedAt
                        ).toLocaleString()}

                    </p>

                {/if}

            </article>

        {/each}

    </div>

    {#if limitations.length}

        <div class="space-y-2 rounded-lg
                    border border-amber-500/30
                    bg-amber-500/5 p-4">

            <h5 class="text-sm font-medium text-amber-300">

                Routing limitations

            </h5>

            <ul class="list-disc space-y-1 pl-5
                       text-sm text-content-secondary">

                {#each limitations as limitation (limitation)}

                    <li>
                        {limitationLabels[limitation]}
                    </li>

                {/each}

            </ul>

        </div>

    {/if}

    <section class="space-y-3">

        <h5 class="font-medium text-white">

            Road-based temporal assessment

        </h5>

        <p class="text-xs text-content-secondary">

            Timing estimates do not establish legal route
            compliance, driver availability or dispatch readiness.

        </p>

        <TransportationSequenceDetails

                assessment={result.roadTemporalAssessment}

                referenceShipment={
                result.equipmentAssessment
                    .referenceShipment.reference
            }

                candidateShipment={
                result.equipmentAssessment
                    .candidateShipment.reference
            }

        />

    </section>

</section>