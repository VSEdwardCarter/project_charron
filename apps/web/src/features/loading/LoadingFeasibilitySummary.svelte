<script lang="ts">
    import type {
        LoadingPreviewResponse
    } from '../../lib/api/loadingPreview'

    interface Props {
        preview: LoadingPreviewResponse
        movementConnected: boolean
        savedArrangement: boolean
    }

    let {
        preview,
        movementConnected,
        savedArrangement
    }: Props = $props()

    const payload = $derived(
        preview.payloadFeasibility
    )

    const spatialValid = $derived(
        preview.spatialStatus === 'VALID'
    )

    const overallLabel = $derived(
        !movementConnected && preview.status === 'VALID'
            ? 'Spatially feasible'
            : formatStatus(preview.status)
    )

    function formatStatus(status: string): string {

        switch (status) {
            case 'VALID':
                return 'Valid'

            case 'INVALID':
                return 'Invalid'

            case 'INDETERMINATE':
                return 'Indeterminate'

            case 'NOT_PLACED':
                return 'Not placed'

            case 'NOT_EVALUATED':
                return 'Not evaluated'

            case 'FEASIBLE':
                return 'Feasible'

            case 'EXCEEDS_CAPACITY':
                return 'Exceeds capacity'

            default:
                return 'Unknown'
        }
    }

    function statusClass(status: string): string {

        switch (status) {
            case 'VALID':
            case 'FEASIBLE':
                return 'text-emerald-400'

            case 'INVALID':
            case 'EXCEEDS_CAPACITY':
                return 'text-red-400'

            case 'NOT_PLACED':
            case 'INDETERMINATE':
                return 'text-amber-400'

            default:
                return 'text-content-secondary'
        }
    }

    function formatWeight(
        grams: string | number | null | undefined
    ): string {

        if (grams == null) {
            return 'Not specified'
        }

        try {

            const exact = BigInt(grams)

            const negative = exact < 0n
            const absolute = negative ? -exact : exact

            const kilograms = absolute / 1000n

            const remainder = (
                absolute % 1000n
            ).toString()
                .padStart(3, '0')
                .replace(/0+$/, '')

            const whole = kilograms.toLocaleString()

            return `${negative ? '-' : ''}${whole}${
                remainder ? `.${remainder}` : ''
            } kg`

        } catch {

            return 'Unavailable'
        }
    }

    function utilizationPercent(
        totalWeightGrams: string | null,
        capacityGrams: number | null
    ): number | null {

        if (
            totalWeightGrams === null ||
            capacityGrams === null ||
            !Number.isSafeInteger(capacityGrams) ||
            capacityGrams <= 0
        ) {
            return null
        }

        try {

            const total = BigInt(totalWeightGrams)

            if (total < 0n) {
                return null
            }

            const capacity = BigInt(capacityGrams)

            const percentage =
                (total * 1000n) / capacity

            if (
                percentage >
                BigInt(Number.MAX_SAFE_INTEGER)
            ) {
                return null
            }

            return Number(percentage) / 10

        } catch {

            return null
        }
    }

    const utilization = $derived(
        payload
            ? utilizationPercent(
                payload.totalWeightGrams,
                payload.availablePayloadGrams
            )
            : null
    )

    const computationalLimit = $derived(
        preview.status === 'INDETERMINATE' &&
        (
            preview.reason.includes(
                'Placement computational work budget exhausted'
            ) ||
            preview.reason.includes(
                'Placement modeling limit exceeded'
            )
        )
    )
</script>

<section
        aria-label="Loading feasibility results"
        class="space-y-5 rounded-xl border
        border-border-default bg-surface-panel p-5"
>
    <div class="flex flex-wrap items-start
    justify-between gap-3">

        <div>
            <p class="text-xs uppercase
            text-content-secondary">
                {movementConnected
                    ? 'Overall Arrangement Feasibility'
                    : 'Independent Loading Preview'}
            </p>

            <h4 class={`mt-1 text-lg font-semibold
                ${statusClass(preview.status)}`}>
                {overallLabel}
            </h4>
        </div>

        {#if savedArrangement}
            <span class="rounded-md bg-surface-elevated
            px-3 py-1.5 text-xs text-content-secondary">
                Result saved
            </span>
        {/if}

    </div>

    <p class="text-sm text-content-secondary">
        {preview.reason}
    </p>

    <div class="border-t border-border-default pt-4">

        <div class="flex flex-wrap items-center
        justify-between gap-2">

            <h5 class="font-medium text-white">
                Spatial Feasibility
            </h5>

            <span class={`text-sm font-medium
                ${statusClass(preview.spatialStatus)}`}>
                {formatStatus(preview.spatialStatus)}
            </span>
        </div>

        {#if spatialValid}

            <div class="mt-3 grid grid-cols-2 gap-3">

                <div class="rounded-lg
                bg-surface-base p-3">

                    <p class="text-xs text-content-secondary">
                        Cargo units positioned
                    </p>

                    <p class="mt-1 text-xl
                    font-semibold text-white">
                        {preview.placements.length.toLocaleString()}
                    </p>

                </div>

                <div class="rounded-lg
                bg-surface-base p-3">

                    <p class="text-xs text-content-secondary">
                        Elevated cargo units
                    </p>

                    <p class="mt-1 text-xl
                    font-semibold text-white">
                        {preview.placements.filter(
                            placement => placement.zMm > 0
                        ).length.toLocaleString()}
                    </p>

                </div>

            </div>

            <p class="mt-3 text-xs text-content-secondary">
                Placements satisfy the evaluated geometry,
                orientation, and structural support constraints.
            </p>

        {:else if preview.spatialStatus === 'NOT_EVALUATED'}

            <p class="mt-3 text-sm text-content-secondary">
                Spatial placement was not evaluated.
            </p>

        {:else}

            <p class="mt-3 text-sm text-content-secondary">
                No complete, validated spatial arrangement
                is available for display.
            </p>

        {/if}

    </div>

    <div class="border-t border-border-default pt-4">

        <div class="flex flex-wrap items-center
        justify-between gap-2">

            <h5 class="font-medium text-white">
                Equipment Payload Feasibility
            </h5>

            <span class={`text-sm font-medium
                ${statusClass(
                    payload?.status ?? 'NOT_EVALUATED'
                )}`}>
                {formatStatus(
                    payload?.status ?? 'NOT_EVALUATED'
                )}
            </span>

        </div>

        {#if payload}

            <p class="mt-2 text-xs text-content-secondary">
                Combined assigned cargo across all loading
                plans for this equipment within the movement.
            </p>

            <div class="mt-4 grid gap-3 sm:grid-cols-2
            lg:grid-cols-3">

                <div class="rounded-lg
                bg-surface-base p-3">

                    <p class="text-xs text-content-secondary">
                        {payload.totalWeightGrams === null
                            ? 'Known cargo weight'
                            : 'Total assigned weight'}
                    </p>

                    <p class="mt-1 break-words text-lg
                    font-semibold text-white">
                        {formatWeight(
                            payload.totalWeightGrams
                            ?? payload.knownWeightGrams
                        )}
                    </p>

                </div>

                <div class="rounded-lg
                bg-surface-base p-3">

                    <p class="text-xs text-content-secondary">
                        Available payload capacity
                    </p>

                    <p class="mt-1 break-words text-lg
                    font-semibold text-white">
                        {formatWeight(
                            payload.availablePayloadGrams
                        )}
                    </p>

                </div>

                <div class="rounded-lg
                bg-surface-base p-3">

                    <p class="text-xs text-content-secondary">
                        Remaining payload
                    </p>

                    <p class="mt-1 break-words text-lg
                    font-semibold text-white">
                        {formatWeight(
                            payload.remainingPayloadGrams
                        )}
                    </p>

                </div>

            </div>

            {#if utilization !== null}

                <div class="mt-4 space-y-2">

                    <div class="flex items-center
                    justify-between gap-2 text-xs">

                        <span class="text-content-secondary">
                            Payload utilization
                        </span>

                        <span class={statusClass(payload.status)}>
                            {utilization.toLocaleString(
                                undefined,
                                {
                                    maximumFractionDigits: 1
                                }
                            )}%
                        </span>

                    </div>

                    <div class="h-2.5 overflow-hidden
                    rounded-full bg-surface-elevated">

                        <div
                                class={`h-full rounded-full ${
                                    payload.status === 'EXCEEDS_CAPACITY'
                                        ? 'bg-red-500'
                                        : 'bg-emerald-500'
                                }`}
                                style:width={`${Math.min(
                                    utilization,
                                    100
                                )}%`}
                        ></div>

                    </div>

                </div>

            {/if}

            {#if payload.unknownWeightLines > 0}

                <p class="mt-3 text-sm text-amber-400">
                    {payload.unknownWeightLines.toLocaleString()}
                    assigned cargo lines have unspecified or
                    unusable weight measurements.
                </p>

            {/if}

            <p class="mt-3 text-sm text-content-secondary">
                {payload.reason}
            </p>

            <p class="mt-2 text-xs text-content-muted">
                Capacity basis: baseline equipment specifications.
            </p>

        {:else}

            <p class="mt-3 text-sm text-content-secondary">
                {movementConnected
                    ? 'Equipment payload information is unavailable.'
                    : 'Independent previews evaluate spatial placement only. Create a movement loading arrangement to evaluate equipment-wide payload feasibility.'}
            </p>

        {/if}

    </div>

    {#if computationalLimit}

        <div role="status"
             class="rounded-lg border border-amber-800
             bg-amber-950/20 p-3">

            <h5 class="text-sm font-medium text-amber-400">
                Computational Limit Reached
            </h5>

            <p class="mt-2 text-xs text-content-secondary">
                CHARRON could not complete the placement
                calculation within its configured computational
                limits. This does not establish that the cargo
                cannot fit.
            </p>

            <p class="mt-2 text-xs text-content-secondary">
                Consider reducing the modeled quantity or
                distributing cargo across additional suitable
                cargo spaces or equipment.
            </p>

        </div>

    {/if}

    {#if spatialValid && payload?.status === 'INDETERMINATE'}

        <div class="rounded-lg border border-amber-800
        bg-amber-950/20 p-3 text-xs text-amber-300">

            Spatial placement is valid, but equipment payload
            feasibility remains unresolved. The arrangement
            must not be treated as fully feasible.

        </div>

    {/if}

    <p class="border-t border-border-default pt-3
    text-xs text-content-muted">

        Modeled feasibility does not establish transportation
        safety. Axle weight distribution, center of gravity,
        cargo securement, and dynamic transportation forces
        have not been evaluated.

    </p>

</section>