<script lang="ts">

    import type {

        TransportationSequenceAssessment,
        TransportationTemporalStatus,
        TransportationDurationRange,
        TransportationStopReference,
        TransportationHandlingActivity,
        TransportationHandlingSource,
        TransportationHandlingResolutionLevel,
        TransportationTravelSource,
        TransportationScheduleScenario

    } from '../../lib/api/transportationOpportunityAssessment'

    interface Props {

        assessment: TransportationSequenceAssessment

        referenceShipment: string

        candidateShipment: string
    }

    let {

        assessment,

        referenceShipment,

        candidateShipment

    }: Props = $props()

    const temporalLabels: Record<
        TransportationTemporalStatus,
        string
    > = {

        ROBUSTLY_FEASIBLE: 'Robustly feasible',

        CONDITIONALLY_FEASIBLE: 'Conditionally feasible',

        INFEASIBLE: 'Infeasible',

        UNEVALUABLE: 'Unable to evaluate'
    }

    const temporalClasses: Record<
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

    const activityLabels: Record<
        TransportationHandlingActivity,
        string
    > = {

        LOCATION_PROCESSING: 'Location processing',

        UNLOADING: 'Unloading',

        LOAD_RECONFIGURATION: 'Load reconfiguration',

        LOADING: 'Loading'
    }

    const handlingSourceLabels: Record<
        TransportationHandlingSource,
        string
    > = {

        ORGANIZATION_PROVIDED: 'Organization provided',

        CHARRON_ESTIMATED: 'CHARRON estimated',

        HISTORICALLY_DERIVED: 'Historically derived'
    }

    const resolutionLabels: Record<
        TransportationHandlingResolutionLevel,
        string
    > = {

        LOCATION_SPECIFIC: 'Location override',

        ORGANIZATION_DEFAULT: 'Organization default',

        FALLBACK: 'CHARRON system default'
    }

    const travelSourceLabels: Record<
        TransportationTravelSource,
        string
    > = {

        OPERATOR_PROVIDED: 'Operator provided',

        GEOGRAPHIC_APPROXIMATION: 'Geographic approximation',

        ROUTING_ESTIMATE: 'Routing estimate',

        HISTORICAL_ESTIMATE: 'Historical estimate'
    }

    // ========================================================
    // Presentation formatting
    // ========================================================

    function stopLabel(
        reference: TransportationStopReference
    ): string {

        switch (reference) {

            case 'FIRST_PICKUP':

                return `${referenceShipment} pickup`

            case 'FIRST_DELIVERY':

                return `${referenceShipment} delivery`

            case 'SECOND_PICKUP':

                return `${candidateShipment} pickup`

            case 'SECOND_DELIVERY':

                return `${candidateShipment} delivery`
        }
    }

    function formatDate(value: string): string {

        const date = new Date(value)

        if (!Number.isFinite(date.getTime())) {

            return 'Unavailable'
        }

        return date.toLocaleString()
    }

    function formatDuration(value: number): string {

        if (!Number.isFinite(value) || value < 0) {

            return 'Unavailable'
        }

        if (value === 0) {

            return '0 min'
        }

        if (value < 1) {

            return '<1 sec'
        }

        const seconds = Math.round(value)

        const hours = Math.floor(seconds / 3600)

        const minutes = Math.floor(
            (seconds % 3600) / 60
        )

        const remainder = seconds % 60

        const parts: string[] = []

        if (hours > 0) {

            parts.push(`${hours} hr`)
        }

        if (minutes > 0) {

            parts.push(`${minutes} min`)
        }

        if (remainder > 0) {

            parts.push(`${remainder} sec`)
        }

        return parts.join(' ')
    }

    function formatRange(
        range: TransportationDurationRange
    ): string {

        if (range.minimumSeconds === range.maximumSeconds) {

            return formatDuration(range.minimumSeconds)
        }

        return (

            `${formatDuration(range.minimumSeconds)} – ` +

            formatDuration(range.maximumSeconds)
        )
    }

    function scenarioMetrics(
        scenario: TransportationScheduleScenario
    ): {
        label: string
        value: number
    }[] {

        return [

            {
                label: 'Travel',
                value: scenario.travelSeconds
            },

            {
                label: 'Handling',
                value: scenario.handlingSeconds
            },

            {
                label: 'Waiting',
                value: scenario.waitingSeconds
            }
        ]
    }

</script>

<section
        class="space-y-4 rounded-lg
               border border-border-default
               bg-surface-base p-4"
>

    <header class="flex flex-wrap items-center justify-between gap-3">

        <h5 class="font-medium text-white">
            Temporal assessment
        </h5>

        <span
                class={`rounded-full px-3 py-1 text-xs
                    ${temporalClasses[assessment.temporalStatus]}`}
        >
            {temporalLabels[assessment.temporalStatus]}
        </span>

    </header>

    {#if assessment.temporalStatus === 'ROBUSTLY_FEASIBLE'}

        <p class="text-sm text-content-secondary">
            Both the minimum-duration and maximum-duration
            scenarios satisfy the shipment service windows.
        </p>

    {:else if assessment.temporalStatus === 'CONDITIONALLY_FEASIBLE'}

        <p class="text-sm text-amber-300">
            The minimum-duration scenario satisfies the service windows,
            but the maximum-duration scenario violates one or more
            service windows.
        </p>

    {:else if assessment.temporalStatus === 'INFEASIBLE'}

        <p class="text-sm text-red-300">
            Even the minimum-duration scenario violates one or more
            shipment service windows.
        </p>

    {:else}

        <p class="text-sm text-content-secondary">
            Required estimation information is incomplete.
            A transportation schedule cannot be evaluated.
        </p>

    {/if}

    {#if assessment.schedule}

        {@const schedule = assessment.schedule}

        <div class="grid gap-3 sm:grid-cols-2">

            <div class="rounded-lg border border-border-default p-3">

                <p class="text-xs text-content-secondary">
                    Estimated elapsed duration
                </p>

                <p class="mt-1 font-semibold text-white">
                    {formatRange(schedule.elapsedDuration)}
                </p>

            </div>

            <div class="rounded-lg border border-border-default p-3">

                <p class="text-xs text-content-secondary">
                    Maximum estimated lateness
                </p>

                <p
                        class={schedule.maximumLateness.maximumSeconds > 0
                            ? 'mt-1 font-semibold text-amber-300'
                            : 'mt-1 font-semibold text-emerald-300'}
                >
                    {formatRange(schedule.maximumLateness)}
                </p>

            </div>

        </div>

        <!-- Estimated schedules -->

        <details class="rounded-lg border border-border-default">

            <summary class="cursor-pointer p-3 text-sm font-medium text-white">
                Estimated schedules
            </summary>

            <div class="space-y-4 border-t border-border-default p-3">

                {#each [
                    {
                        label: 'Minimum-duration scenario',
                        scenario: schedule.minimumDurationScenario
                    },
                    {
                        label: 'Maximum-duration scenario',
                        scenario: schedule.maximumDurationScenario
                    }
                ] as item (item.label)}

                    <section class="space-y-3 rounded-lg
                                    border border-border-default p-3">

                        <div class="flex flex-wrap
                                    items-center justify-between gap-2">

                            <h6 class="text-sm font-medium text-white">
                                {item.label}
                            </h6>

                            <span
                                    class={item.scenario.violatedStopCount === 0
                                        ? 'text-xs text-emerald-300'
                                        : 'text-xs text-amber-300'}
                            >

                                {item.scenario.violatedStopCount === 0
                                    ? 'Satisfies all service windows'
                                    : `${item.scenario.violatedStopCount} service window(s) violated`}

                            </span>

                        </div>

                        <div class="grid grid-cols-3 gap-2">

                            {#each scenarioMetrics(item.scenario) as metric (metric.label)}

                                <div class="rounded-lg bg-surface-panel p-2">

                                    <p class="text-xs text-content-secondary">
                                        {metric.label}
                                    </p>

                                    <p class="mt-1 text-sm font-medium text-white">
                                        {formatDuration(metric.value)}
                                    </p>

                                </div>

                            {/each}

                        </div>

                        <div class="overflow-x-auto">

                            <table class="w-full text-left text-xs">

                                <thead class="text-content-secondary">

                                <tr>

                                    <th class="p-2">Stop</th>

                                    <th class="p-2">Arrival</th>

                                    <th class="p-2">Service start</th>

                                    <th class="p-2">Completion</th>

                                    <th class="p-2">Lateness</th>

                                </tr>

                                </thead>

                                <tbody>

                                {#each item.scenario.stops as stop (stop.stopReference)}

                                    <tr class="border-t border-border-default">

                                        <td class="p-2 font-medium text-white">

                                            {stopLabel(stop.stopReference)}

                                        </td>

                                        <td class="p-2 text-content-secondary">

                                            {formatDate(stop.arrivalAt)}

                                        </td>

                                        <td class="p-2 text-content-secondary">

                                            {formatDate(stop.serviceStartAt)}

                                        </td>

                                        <td class="p-2 text-content-secondary">

                                            {formatDate(stop.serviceCompletionAt)}

                                        </td>

                                        <td
                                                class={stop.satisfiesServiceWindow
                                                        ? 'p-2 text-emerald-300'
                                                        : 'p-2 text-red-300'}
                                        >

                                            {formatDuration(stop.latenessSeconds)}

                                        </td>

                                    </tr>

                                {/each}

                                </tbody>

                            </table>

                        </div>

                    </section>

                {/each}

                <p class="text-xs text-content-secondary">

                    Schedule times use your local time zone.
                    These scenarios are estimated bounds based on the
                    applied assumptions, not guaranteed arrival times.

                </p>

            </div>

        </details>

    {/if}

    <!-- Missing estimation information -->

    {#if assessment.missingHandlingEstimates.length > 0 ||
    assessment.undeterminedHandlingActivities.length > 0 ||
    assessment.missingTransferEstimates.length > 0}

        <div class="space-y-3 rounded-lg border
                    border-amber-500/30 bg-amber-500/5 p-3">

            <h6 class="text-sm font-medium text-amber-300">
                Assessment limitations
            </h6>

            <ul class="space-y-2 text-xs text-content-secondary">

                {#each assessment.missingHandlingEstimates as missing}

                    <li>

                        {stopLabel(missing.stopReference)}:

                        {activityLabels[missing.activity]}

                        duration unavailable.

                    </li>

                {/each}

                {#each assessment.undeterminedHandlingActivities as undetermined}

                    <li>

                        {stopLabel(undetermined.stopReference)}:

                        {activityLabels[undetermined.activity]}

                        requirement undetermined.

                    </li>

                {/each}

                {#each assessment.missingTransferEstimates as transfer}

                    <li>

                        {stopLabel(transfer.departureStopReference)}

                        →

                        {stopLabel(transfer.arrivalStopReference)}:

                        travel duration unavailable.

                    </li>

                {/each}

            </ul>

        </div>

    {/if}

    <!-- Estimation evidence -->

    <details class="rounded-lg border border-border-default">

        <summary class="cursor-pointer p-3 text-sm font-medium text-white">
            Handling assumptions
        </summary>

        <div class="space-y-3 border-t border-border-default p-3">

            {#each assessment.stops as stop (stop.stopReference)}

                <details class="rounded-lg border border-border-default">

                    <summary class="cursor-pointer p-3">

                        <div class="flex flex-wrap
                                    justify-between gap-2 text-sm">

                            <span class="font-medium text-white">
                                {stopLabel(stop.stopReference)}
                            </span>

                            <span class="text-content-secondary">

                                {formatRange(stop.knownHandlingDuration)}

                                {#if stop.undeterminedActivities.length > 0 ||
                                stop.requiredActivities.length !== stop.handlingActivities.length}

                                    (partial)

                                {/if}

                            </span>

                        </div>

                    </summary>

                    <div class="space-y-3 border-t
                                border-border-default p-3">

                        {#each stop.handlingActivities as activity (activity.activity)}

                            <div class="space-y-1">

                                <div class="flex flex-wrap
                                            justify-between gap-2 text-sm">

                                    <span class="text-white">

                                        {activityLabels[activity.activity]}

                                    </span>

                                    <span class="text-white">

                                        {formatRange(activity.duration)}

                                    </span>

                                </div>

                                <p class="text-xs text-content-secondary">

                                    {handlingSourceLabels[activity.source]}

                                    ·

                                    {resolutionLabels[activity.resolutionLevel]}

                                </p>

                                <p class="break-all text-xs text-content-secondary">

                                    {activity.basisReference}

                                </p>

                            </div>

                        {:else}

                            <p class="text-xs text-content-secondary">

                                No resolved handling activities.

                            </p>

                        {/each}

                    </div>

                </details>

            {/each}

        </div>

    </details>

    <details class="rounded-lg border border-border-default">

        <summary class="cursor-pointer p-3 text-sm font-medium text-white">
            Travel assumptions
        </summary>

        <div class="space-y-3 border-t border-border-default p-3">

            {#each assessment.transfers as transfer (transfer.departureStopReference)}

                <div class="space-y-1 rounded-lg
                            border border-border-default p-3">

                    <p class="text-sm font-medium text-white">

                        {stopLabel(transfer.departureStopReference)}

                        →

                        {stopLabel(transfer.arrivalStopReference)}

                    </p>

                    {#if transfer.estimate}

                        <p class="text-sm text-white">

                            {formatRange(transfer.estimate.duration)}

                        </p>

                        <p class="text-xs text-content-secondary">

                            {travelSourceLabels[transfer.estimate.source]}

                        </p>

                        <p class="break-all text-xs text-content-secondary">

                            {transfer.estimate.basisReference}

                        </p>

                    {:else}

                        <p class="text-xs text-amber-300">

                            Travel duration unavailable.

                        </p>

                    {/if}

                </div>

            {/each}

        </div>

    </details>

    <p class="text-xs text-content-secondary">

        This assessment does not establish equipment availability,
        cargo loading feasibility, personnel availability,
        regulatory compliance, or dispatch readiness.

    </p>

</section>