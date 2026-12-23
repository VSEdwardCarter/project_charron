<script lang="ts">

    import { onMount } from 'svelte'

    import FuelPriceTrendChart
        from './FuelPriceTrendChart.svelte'

    import FuelCostEstimator
        from './FuelCostEstimator.svelte'

    import FuelPriceMap
        from './FuelPriceMap.svelte'

    import {
        loadFuelIntelligence,
        type FuelIntelligenceData,
        type FuelForecast,
        type FuelType
    } from '../../lib/api/fuelIntelligence'

    const NATIONAL_SERIES: Record<FuelType, string> = {
        diesel: 'EMD_EPD2D_PTE_NUS_DPG',
        regular_gasoline: 'EMM_EPMR_PTE_NUS_DPG'
    }

    const fuelLabels: Record<FuelType, string> = {
        diesel: 'Diesel',
        regular_gasoline: 'Regular gasoline'
    }

    const historyWindows = [
        { value: '13', label: '3 months' },
        { value: '52', label: '1 year' },
        { value: '260', label: '5 years' },
        { value: 'all', label: 'Complete history' }
    ]

    const modelLabels: Record<string, string> = {
        naive: 'Most Recent Price',
        eia_steo: 'EIA Short-Term Forecast',
        moving_average_4: '4-week moving average',
        moving_average_12: '12-week moving average',
        'exponential_smoothing_0.2': 'Weighted Historical Average',
        'exponential_smoothing_0.5': 'Weighted Historical Average',
        seasonal_naive_52: 'Historical seasonal price',
        moving_average_3m: '3-month moving average',
        moving_average_6m: '6-month moving average',
        seasonal_naive_12m: 'Historical seasonal price'
    }

    let data = $state.raw<FuelIntelligenceData | null>(
        null
    )

    let loading = $state(true)

    let error = $state('')

    let selectedFuel = $state<FuelType>('diesel')

    let selectedSeries = $state(
        NATIONAL_SERIES.diesel
    )

    let historyWindow = $state('52')

    let request: AbortController | undefined

    let geographyNames = $derived(
        new Map(
            data?.geographies.map(
                item => [
                    item.geography_id,
                    item.name
                ]
            ) ?? []
        )
    )

    let availableSeries = $derived(
        (data?.series ?? [])
            .filter(
                item =>
                    item.frequency === 'weekly' &&
                    item.fuel_type === selectedFuel
            )
            .sort((a, b) => {

                const national =
                    NATIONAL_SERIES[selectedFuel]

                if (a.source_series_id === national) {
                    return -1
                }

                if (b.source_series_id === national) {
                    return 1
                }

                return (
                    geographyNames.get(a.geography_id) ??
                    a.name
                ).localeCompare(
                    geographyNames.get(b.geography_id) ??
                    b.name
                )
            })
    )

    let activeSeries = $derived(
        availableSeries.find(
            item =>
                item.source_series_id === selectedSeries
        ) ?? availableSeries[0] ?? null
    )

    let geographyName = $derived(
        activeSeries
            ? geographyNames.get(
            activeSeries.geography_id
        ) ?? activeSeries.name
            : 'Unavailable'
    )

    let history = $derived(
        historyWindow === 'all'
            ? activeSeries?.observations ?? []
            : (activeSeries?.observations ?? [])
                .slice(-Number(historyWindow))
    )

    let weeklyForecasts = $derived(
        (data?.forecasts ?? [])
            .filter(
                item =>
                    item.frequency === 'weekly' &&
                    item.source_series_id ===
                    activeSeries?.source_series_id
            )
            .sort(
                (a, b) => a.horizon - b.horizon
            )
    )

    let monthlyForecasts = $derived(
        (data?.forecasts ?? [])
            .filter(
                item =>
                    item.frequency === 'monthly' &&
                    item.source_series_id ===
                    NATIONAL_SERIES[selectedFuel]
            )
            .sort(
                (a, b) => a.horizon - b.horizon
            )
    )

    let latestPrice = $derived(
        activeSeries?.latest_observation
            .price_usd_per_gallon ?? null
    )

    let previousPrice = $derived(
        activeSeries?.observations.at(-2)?.[1] ?? null
    )

    let weeklyChange = $derived(
        latestPrice !== null &&
        previousPrice !== null
            ? latestPrice - previousPrice
            : null
    )

    function formatPrice(
        value: number | null | undefined
    ): string {

        return value === null || value === undefined
            ? '—'
            : `$${value.toFixed(3)}`
    }

    function formatChange(
        value: number | null
    ): string {

        if (value === null) return '—'

        const sign =
            value > 0
                ? '+'
                : value < 0
                    ? '−'
                    : ''

        return `${sign}$${Math.abs(value).toFixed(3)}`
    }

    function nationalPrice(
        fuel: FuelType
    ): number | null {

        const series = data?.series.find(
            item =>
                item.frequency === 'weekly' &&
                item.source_series_id ===
                NATIONAL_SERIES[fuel]
        )

        return series?.latest_observation
            .price_usd_per_gallon ?? null
    }

    function changeFuel(fuel: FuelType): void {

        selectedFuel = fuel

        selectedSeries = NATIONAL_SERIES[fuel]
    }

    function forecastModel(
        forecast: FuelForecast
    ): string {

        return modelLabels[forecast.model_id]
            ?? forecast.model_id
    }

    async function load(): Promise<void> {

        request?.abort()

        const controller = new AbortController()

        request = controller

        loading = true

        error = ''

        data = null

        try {

            const result = await loadFuelIntelligence(
                controller.signal
            )

            if (controller.signal.aborted) return

            data = result

        } catch (cause) {

            if (controller.signal.aborted) return

            error = cause instanceof Error
                ? cause.message
                : 'Fuel intelligence is unavailable.'

        } finally {

            if (!controller.signal.aborted) {

                loading = false
            }
        }
    }

    onMount(() => {

        void load()

        return () => request?.abort()
    })

</script>

<div class="space-y-6">

    <header class="flex flex-wrap items-start justify-between gap-4">

        <div>

            <h1 class="text-2xl font-semibold">
                Fuel Intelligence
            </h1>

            <p class="text-sm text-content-secondary mt-1">
                Nationwide fuel prices and transportation planning estimates.
            </p>

        </div>

        <button
                type="button"
                onclick={() => void load()}
                disabled={loading}
                class="rounded-lg border border-border-strong px-4 py-2 text-sm hover:bg-surface-hover disabled:opacity-50"
        >
            Refresh
        </button>

    </header>

    {#if loading}

        <p
                role="status"
                class="text-content-secondary"
        >
            Loading fuel intelligence…
        </p>

    {:else if error}

        <div
                role="alert"
                class="rounded-xl border border-border-default p-4 text-sm text-red-300"
        >
            {error}
        </div>

    {:else if data}

        <section class="grid grid-cols-1 sm:grid-cols-2 gap-4">

            {#each ['diesel', 'regular_gasoline'] as fuel}

                <button
                        type="button"
                        onclick={() => changeFuel(fuel as FuelType)}
                        class="rounded-xl border border-border-default p-4 text-left hover:bg-surface-hover"
                >

                    <p class="text-sm text-content-secondary">
                        National {fuelLabels[fuel as FuelType]}
                    </p>

                    <p class="text-3xl font-semibold tabular-nums mt-2">
                        {formatPrice(nationalPrice(fuel as FuelType))}
                    </p>

                    <p class="text-xs text-content-secondary mt-2">
                        USD per gallon · {data.publication.freshness.latest_weekly_observation}
                    </p>

                </button>

            {/each}

        </section>

        <section class="rounded-xl border border-border-default p-4 space-y-4">

            <div class="grid grid-cols-1 md:grid-cols-3 gap-4">

                <label class="space-y-1">

                    <span class="text-xs text-content-secondary">
                        Fuel product
                    </span>

                    <select
                            value={selectedFuel}
                            onchange={event =>
                                changeFuel(
                                    event.currentTarget.value as FuelType
                                )}
                            class="w-full rounded-lg border border-border-default px-3 py-2 text-sm"
                    >
                        <option value="diesel">
                            Diesel
                        </option>

                        <option value="regular_gasoline">
                            Regular gasoline
                        </option>
                    </select>

                </label>

                <label class="space-y-1">

                    <span class="text-xs text-content-secondary">
                        EIA reporting area
                    </span>

                    <select
                            value={activeSeries?.source_series_id ?? ''}
                            onchange={event =>
                                selectedSeries =
                                    event.currentTarget.value}
                            class="w-full rounded-lg border border-border-default px-3 py-2 text-sm"
                    >

                        {#each availableSeries as series (series.source_series_id)}

                            <option value={series.source_series_id}>

                                {geographyNames.get(
                                    series.geography_id
                                ) ?? series.name}

                            </option>

                        {/each}

                    </select>

                </label>

                <label class="space-y-1">

                    <span class="text-xs text-content-secondary">
                        Historical window
                    </span>

                    <select
                            bind:value={historyWindow}
                            class="w-full rounded-lg border border-border-default px-3 py-2 text-sm"
                    >

                        {#each historyWindows as window}

                            <option value={window.value}>
                                {window.label}
                            </option>

                        {/each}

                    </select>

                </label>

            </div>

            <div class="grid grid-cols-1 sm:grid-cols-2 gap-4 border-t border-border-default pt-4">

                <div>

                    <p class="text-sm text-content-secondary">
                        {geographyName} · {fuelLabels[selectedFuel]}
                    </p>

                    <p class="text-3xl font-semibold tabular-nums">
                        {formatPrice(latestPrice)}
                    </p>

                    <p class="text-xs text-content-secondary">
                        {activeSeries?.latest_observation.date}
                        · USD per gallon
                    </p>

                </div>

                <div>

                    <p class="text-sm text-content-secondary">
                        Week-over-week price change
                    </p>

                    <p class="text-2xl font-semibold tabular-nums">
                        {formatChange(weeklyChange)}
                    </p>

                </div>

            </div>

        </section>

        <div class="grid grid-cols-1 xl:grid-cols-2 gap-4 items-start">

            <div class="min-w-0">

                <FuelPriceMap
                        records={data.statePrices}
                        fuel={selectedFuel}
                        onInspectSource={sourceSeriesId =>
                            selectedSeries = sourceSeriesId}
                />

            </div>

            <div class="min-w-0 space-y-4">

                <FuelPriceTrendChart
                        observations={history}
                        label={`${fuelLabels[selectedFuel]} · ${geographyName}`}
                />

                <FuelCostEstimator
                        reportedPrice={latestPrice}
                        reportingArea={`${fuelLabels[selectedFuel]} · ${geographyName}`}
                        observationDate={activeSeries?.latest_observation.date ?? null}
                />

            </div>

        </div>

        <section class="rounded-xl border border-border-default p-4 space-y-4">

            <div>

                <h2 class="font-semibold">
                    Weekly fuel price forecasts
                </h2>

                <p class="text-xs text-content-secondary mt-1">
                    {geographyName} · {fuelLabels[selectedFuel]}
                </p>

            </div>

            {#if weeklyForecasts.length > 0}

                <div class="overflow-x-auto">

                    <table class="w-full text-sm text-left whitespace-nowrap">

                        <thead class="text-xs text-content-secondary">

                        <tr class="border-b border-border-default">

                            <th class="p-3">Horizon</th>
                            <th class="p-3">Target date</th>
                            <th class="p-3">Estimated Price / Gallon</th>
                            <th class="p-3">Average Forecast Error</th>
                            <th class="p-3">Forecast model</th>

                        </tr>

                        </thead>

                        <tbody>

                        {#each weeklyForecasts as forecast (forecast.horizon)}

                            <tr class="border-b border-border-default">

                                <td class="p-3">
                                    {forecast.horizon} {forecast.horizon === 1 ? 'week' : 'weeks'}
                                </td>

                                <td class="p-3">
                                    {forecast.target_date}
                                </td>

                                <td class="p-3 font-semibold tabular-nums">
                                    {formatPrice(forecast.forecast_usd_per_gallon)}
                                </td>

                                <td class="p-3 tabular-nums">
                                    {formatPrice(forecast.historical_mae_usd_per_gallon)}
                                </td>

                                <td class="p-3">
                                    {forecastModel(forecast)}
                                </td>

                            </tr>

                        {/each}

                        </tbody>

                    </table>

                </div>

            {:else}

                <p class="text-sm text-content-secondary">
                    No weekly forecasts are available for this reporting area.
                </p>

            {/if}

        </section>

        <section class="rounded-xl border border-border-default p-4 space-y-4">

            <div>

                <h2 class="font-semibold">
                    National monthly outlook
                </h2>

                <p class="text-xs text-content-secondary mt-1">
                    United States · {fuelLabels[selectedFuel]}
                    · STEO issue {data.publication.freshness.latest_steo_issue_month}
                </p>

            </div>

            {#if monthlyForecasts.length > 0}

                <div class="text-xs text-content-secondary">

                    Historical reference:
                    {monthlyForecasts[0].last_historical_date}

                    ·

                    {formatPrice(
                        monthlyForecasts[0].reference_price_usd_per_gallon
                    )}/gal

                </div>

                <div class="overflow-x-auto">

                    <table class="w-full text-sm text-left whitespace-nowrap">

                        <thead class="text-xs text-content-secondary">

                        <tr class="border-b border-border-default">

                            <th class="p-3">Horizon</th>
                            <th class="p-3">Target month</th>
                            <th class="p-3">Estimated Price / Gallon</th>
                            <th class="p-3">Average Forecast Error</th>
                            <th class="p-3">Forecast model</th>

                        </tr>

                        </thead>

                        <tbody>

                        {#each monthlyForecasts as forecast (forecast.horizon)}

                            <tr class="border-b border-border-default">

                                <td class="p-3">
                                    {forecast.horizon} {forecast.horizon === 1 ? 'month' : 'months'}
                                </td>

                                <td class="p-3">
                                    {forecast.target_date.slice(0, 7)}
                                </td>

                                <td class="p-3 font-semibold tabular-nums">
                                    {formatPrice(forecast.forecast_usd_per_gallon)}
                                </td>

                                <td class="p-3 tabular-nums">
                                    {formatPrice(forecast.historical_mae_usd_per_gallon)}
                                </td>

                                <td class="p-3">
                                    {forecastModel(forecast)}
                                </td>

                            </tr>

                        {/each}

                        </tbody>

                    </table>

                </div>

            {/if}

            <p class="text-xs text-content-secondary">
                Monthly forecasts use national monthly information
                and are separate from weekly regional forecasts.
            </p>

        </section>

        <section class="rounded-xl border border-border-default p-4 space-y-3">

            <h2 class="font-semibold">
                Source and data coverage
            </h2>

            <dl class="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-4 text-sm">

                <div>
                    <dt class="text-content-secondary text-xs">
                        Source
                    </dt>
                    <dd>U.S. Energy Information Administration</dd>
                </div>

                <div>
                    <dt class="text-content-secondary text-xs">
                        Latest weekly observation
                    </dt>
                    <dd>
                        {data.publication.freshness.latest_weekly_observation}
                    </dd>
                </div>

                <div>
                    <dt class="text-content-secondary text-xs">
                        Latest monthly observation
                    </dt>
                    <dd>
                        {data.publication.freshness.latest_monthly_observation}
                    </dd>
                </div>

                <div>
                    <dt class="text-content-secondary text-xs">
                        Historical Price Records
                    </dt>
                    <dd>
                        {data.publication.summary.total_observations.toLocaleString()}
                    </dd>
                </div>

            </dl>

            <p class="text-xs text-content-secondary">
                Forecasts are planning estimates.
                Average forecast error indicates how far previous estimates differed from actual fuel prices, on average. Future prices may vary by more or less than this amount.
                Prediction intervals are not published.
            </p>

            <p class="text-xs text-content-secondary">
                Prices represent geographic averages,
                not individual fuel station prices.
            </p>

        </section>

    {/if}

</div>

<style>

    select {

        color-scheme: dark;

        background-color: #0d1e30;

        color: #e2e8f0;
    }

    select option {

        background-color: #0d1e30;

        color: #e2e8f0;
    }

</style>