<script lang="ts">

    let {
        reportedPrice,
        reportingArea,
        observationDate
    }: {
        reportedPrice: number | null
        reportingArea: string
        observationDate: string | null
    } = $props()

    let distance = $state<number | undefined>(1000)

    let fuelEconomy = $state<number | undefined>(6.5)

    let priceOverride = $state<number | undefined>()

    const currencyFormatter = new Intl.NumberFormat(
        'en-US',
        {
            style: 'currency',
            currency: 'USD',
            minimumFractionDigits: 2,
            maximumFractionDigits: 2
        }
    )

    const quantityFormatter = new Intl.NumberFormat(
        'en-US',
        {
            minimumFractionDigits: 1,
            maximumFractionDigits: 1
        }
    )

    const sensitivityAdjustments = [
        -0.50,
        -0.25,
        0,
        0.25,
        0.50
    ]

    function positiveNumber(
        value: number | null | undefined
    ): value is number {

        return typeof value === 'number' &&
            Number.isFinite(value) &&
            value > 0
    }

    let effectivePrice = $derived(
        priceOverride ?? reportedPrice
    )

    function calculateEstimate(
        miles: number | undefined,
        mpg: number | undefined,
        price: number | null
    ) {

        if (
            !positiveNumber(miles) ||
            !positiveNumber(mpg) ||
            !positiveNumber(price)
        ) {

            return null
        }

        const gallons = miles / mpg

        const totalCost = gallons * price

        const costPerMile = price / mpg

        if (
            !Number.isFinite(gallons) ||
            !Number.isFinite(totalCost) ||
            !Number.isFinite(costPerMile)
        ) {

            return null
        }

        return {

            gallons,
            totalCost,
            costPerMile
        }
    }

    let estimate = $derived(
        calculateEstimate(
            distance,
            fuelEconomy,
            effectivePrice
        )
    )

    let sensitivity = $derived.by(() => {

        if (
            !estimate ||
            !positiveNumber(effectivePrice)
        ) {

            return []
        }

        const gallons = estimate.gallons

        return sensitivityAdjustments.map(adjustment => {

            const scenarioPrice =
                effectivePrice + adjustment

            const valid =
                positiveNumber(scenarioPrice)

            const projectedCost = valid
                ? gallons * scenarioPrice
                : null

            return {

                adjustment,

                price: valid
                    ? scenarioPrice
                    : null,

                totalCost: projectedCost,

                difference: valid
                    ? gallons * adjustment
                    : null
            }
        })
    })

    function formatCurrency(
        value: number | null
    ): string {

        return value === null ||
        !Number.isFinite(value)
            ? '—'
            : currencyFormatter.format(value)
    }

    function formatUnitPrice(
        value: number | null
    ): string {

        return value === null ||
        !Number.isFinite(value)
            ? '—'
            : `$${value.toFixed(3)}`
    }

    function formatDifference(
        value: number | null
    ): string {

        if (
            value === null ||
            !Number.isFinite(value)
        ) {

            return '—'
        }

        if (value === 0) {

            return '$0.00'
        }

        const sign = value > 0 ? '+' : '−'

        return `${sign}${currencyFormatter.format(
            Math.abs(value)
        )}`
    }

    function adjustmentLabel(
        adjustment: number
    ): string {

        return adjustment === 0
            ? 'Base price'
            : formatDifference(adjustment)
    }

    // Reset manual overrides when the reporting area changes.
    // This prevents a previous area's override from being
    // inadvertently applied to a newly selected area.

    $effect(() => {

        void reportingArea

        priceOverride = undefined
    })

</script>

<section class="rounded-xl border border-border-default p-4 space-y-4">

    <div>

        <h2 class="font-semibold text-base">
            Fuel cost estimator
        </h2>

        <p class="text-xs text-content-secondary mt-1">
            Estimate fuel expenses for a planned transportation movement.
        </p>

    </div>

    <div class="grid grid-cols-1 sm:grid-cols-3 gap-3">

        <label class="space-y-1">

            <span class="text-xs text-content-secondary">
                Distance (miles)
            </span>

            <input
                    type="number"
                    min="1"
                    step="1"
                    bind:value={distance}
                    class="w-full rounded-lg border border-border-default px-3 py-2 text-sm tabular-nums"
            />

        </label>

        <label class="space-y-1">

            <span class="text-xs text-content-secondary">
                Fuel economy (MPG)
            </span>

            <input
                    type="number"
                    min="0.1"
                    step="0.1"
                    bind:value={fuelEconomy}
                    class="w-full rounded-lg border border-border-default px-3 py-2 text-sm tabular-nums"
            />

        </label>

        <label class="space-y-1">

            <span class="text-xs text-content-secondary">
                Fuel price ($/gal)
            </span>

            <input
                    type="number"
                    min="0.001"
                    step="0.001"
                    placeholder={reportedPrice !== null
                        ? reportedPrice.toFixed(3)
                        : 'Enter price'}
                    bind:value={priceOverride}
                    class="w-full rounded-lg border border-border-default px-3 py-2 text-sm tabular-nums"
            />

        </label>

    </div>

    <div class="flex flex-wrap items-center justify-between gap-2">

        <div class="text-xs text-content-secondary">

            {#if priceOverride !== undefined}

                Using manually entered fuel price.

            {:else if reportedPrice !== null}

                Using {reportingArea} reported price:
                {formatUnitPrice(reportedPrice)}

                {#if observationDate}

                    · {observationDate}

                {/if}

            {:else}

                No reported fuel price available.
                Enter a price manually.

            {/if}

        </div>

        {#if priceOverride !== undefined}

            <button
                    type="button"
                    onclick={() => priceOverride = undefined}
                    class="rounded-lg border border-border-default px-3 py-1.5 text-xs hover:bg-surface-hover"
            >
                Use reported price
            </button>

        {/if}

    </div>

    {#if estimate}

        <div class="grid grid-cols-1 sm:grid-cols-3 gap-3 border-t border-border-default pt-4">

            <div>

                <p class="text-xs text-content-secondary">
                    Estimated fuel required
                </p>

                <p class="text-xl font-semibold tabular-nums mt-1">

                    {quantityFormatter.format(
                        estimate.gallons
                    )}

                    <span class="text-xs text-content-secondary">
                        gal
                    </span>

                </p>

            </div>

            <div>

                <p class="text-xs text-content-secondary">
                    Estimated fuel cost
                </p>

                <p class="text-xl font-semibold tabular-nums text-[#62a7dc] mt-1">

                    {formatCurrency(
                        estimate.totalCost
                    )}

                </p>

            </div>

            <div>

                <p class="text-xs text-content-secondary">
                    Fuel cost per mile
                </p>

                <p class="text-xl font-semibold tabular-nums mt-1">

                    {formatUnitPrice(
                        estimate.costPerMile
                    )}

                </p>

            </div>

        </div>

        <div class="border-t border-border-default pt-4 space-y-3">

            <h3 class="text-sm font-semibold">
                Fuel price sensitivity
            </h3>

            <p class="text-xs text-content-secondary">
                Estimated effect of changing fuel prices on this trip.
            </p>

            <div class="overflow-x-auto">

                <table class="w-full text-sm">

                    <thead>

                    <tr class="border-b border-border-default text-xs text-content-secondary">

                        <th class="py-2 pr-2 text-left font-medium">
                            Price change
                        </th>

                        <th class="p-2 text-right font-medium">
                            Price / gal
                        </th>

                        <th class="p-2 text-right font-medium">
                            Fuel cost
                        </th>

                        <th class="py-2 pl-2 text-right font-medium">
                            Cost difference
                        </th>

                    </tr>

                    </thead>

                    <tbody>

                    {#each sensitivity as scenario}

                        <tr class={`border-b border-border-default ${
                                scenario.adjustment === 0
                                    ? 'bg-surface-hover font-semibold'
                                    : ''
                            }`}>

                            <td class="py-2 pr-2 whitespace-nowrap">

                                {adjustmentLabel(
                                    scenario.adjustment
                                )}

                            </td>

                            <td class="p-2 text-right tabular-nums whitespace-nowrap">

                                {formatUnitPrice(
                                    scenario.price
                                )}

                            </td>

                            <td class="p-2 text-right tabular-nums whitespace-nowrap">

                                {formatCurrency(
                                    scenario.totalCost
                                )}

                            </td>

                            <td class={`py-2 pl-2 text-right tabular-nums whitespace-nowrap ${
                                    scenario.difference !== null &&
                                    scenario.difference > 0
                                        ? 'text-amber-300'
                                        : scenario.difference !== null &&
                                          scenario.difference < 0
                                            ? 'text-emerald-300'
                                            : 'text-content-secondary'
                                }`}>

                                {formatDifference(
                                    scenario.difference
                                )}

                            </td>

                        </tr>

                    {/each}

                    </tbody>

                </table>

            </div>

        </div>

    {:else}

        <div
                role="status"
                class="rounded-lg border border-border-default p-3 text-sm text-content-secondary"
        >

            Enter a valid distance, fuel economy, and fuel price
            to calculate an estimate.

        </div>

    {/if}

    <p class="text-xs text-content-secondary">

        Estimates cover fuel expenses only.
        Excludes labor, tolls, maintenance, insurance,
        and other operating costs.

    </p>

</section>