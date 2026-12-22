<script lang="ts">
    import { onMount } from 'svelte'

    import FreightBalanceMap from './FreightBalanceMap.svelte'
    import FreightZoneHeatmap from './FreightZoneHeatmap.svelte'
    import CommodityFreightExplorer from './CommodityFreightExplorer.svelte'
    import SeasonalHeatmap from './SeasonalHeatmap.svelte'
    import MarketTrendChart from './MarketTrendChart.svelte'

    import { apiClient } from '../../lib/api/apiClient'

    type Resource =
        | 'seasonal'
        | 'directional'
        | 'market-pressure'
        | 'gateways'

    let {
        view = 'overview'
    }: {
        view?: Resource | 'overview'
    } = $props()

    const defaultDatasets: Record<Resource, string> = {
        seasonal: 'regional_profiles',
        directional: 'state_balances',
        'market-pressure': 'monthly_pressure',
        gateways: 'border_port_seasonality'
    }

    type Observation = Record<string, unknown>

    type Dataset = {
        assessment: string
        product: string
        assessment_version: string
        methodology_version: string
        source_records: number
        published_records: number
        interpretation: string
        limitations: string[]
        records: Observation[]
    }

    type PublicationSection = {
        publication_version: string
        release_id: string
        catalog_id: string
        section: string
        title: string
        baseline_start_year?: number
        baseline_end_year?: number
        reference_year?: number
        structural_reference_year?: number
        through_year?: number
        through_month?: number
        datasets: Record<string, Dataset>
    }

    type Format =
        | 'text'
        | 'number'
        | 'percent'
        | 'points'
        | 'index'
        | 'month'
        | 'boolean'

    type Column = {
        field: string
        label: string
        format: Format
    }

    const tabs: {
        id: Resource
        label: string
    }[] = [
        { id: 'seasonal', label: 'Seasonal Freight' },
        { id: 'directional', label: 'Directional Freight' },
        { id: 'market-pressure', label: 'Market Pressure' },
        { id: 'gateways', label: 'International Gateways' }
    ]

    const datasetTitles: Record<string, string> = {
        commodity_seasonal_profiles: 'Commodity seasonal profiles',
        state_commodity_balances: 'State commodity balances',
        freight_zone_balances: 'Freight zone commodity activity',
        regional_profiles: 'Regional seasonal profiles',
        shipping_windows: 'Recurring shipping windows',
        regional_reliability: 'Seasonal reliability',
        regional_market_evidence: 'Seasonal rate and capacity evidence',
        state_balances: 'State freight balances',
        corridor_balances: 'Interstate corridor balances',
        monthly_pressure: 'Monthly market pressure',
        annual_gateway_totals: 'International gateway freight',
        border_port_seasonality: 'Border port seasonality',
        border_country_comparison: 'Cross-border activity',
        agricultural_gateway_evidence: 'Agricultural gateway evidence'
    }

    function column(
        field: string,
        label: string,
        format: Format = 'text'
    ): Column {
        return { field, label, format }
    }

    const columnDefinitions: Record<string, Column[]> = {

        commodity_seasonal_profiles: [
            column('commodity', 'Commodity'),
            column('region', 'Reporting region'),
            column('month', 'Month', 'month'),
            column('median_reported_tons', 'Median short tons', 'number'),
            column('minimum_reported_tons', 'Minimum short tons', 'number'),
            column('maximum_reported_tons', 'Maximum short tons', 'number'),
            column('observed_years', 'Observed years', 'number'),
            column('valid_years', 'Valid years', 'number'),
            column('expected_years', 'Baseline years', 'number')
        ],

        freight_zone_balances: [
            column('zone_name', 'Freight zone'),
            column('commodity_name', 'Commodity'),
            column('outbound_tons', 'Outbound short tons', 'number'),
            column('inbound_tons', 'Inbound short tons', 'number'),
            column('within_zone_tons', 'Local short tons', 'number'),
            column('combined_tons', 'Combined activity', 'number'),
            column('imbalance_index', 'Imbalance', 'percent')
        ],

        state_commodity_balances: [
            column('commodity_code', 'SCTG code'),
            column('commodity_name', 'Commodity'),
            column('state', 'State'),
            column('inbound', 'Inbound short tons', 'number'),
            column('outbound', 'Outbound short tons', 'number'),
            column('directional_tons', 'Total directional short tons', 'number'),
            column('net_outbound_tons', 'Net outbound short tons', 'number'),
            column('imbalance_index', 'Imbalance', 'percent')
        ],

        regional_profiles: [
            column('region', 'Region'),
            column('month', 'Month', 'month'),
            column('median_index', 'Seasonal index', 'index'),
            column('minimum_index', 'Minimum index', 'index'),
            column('maximum_index', 'Maximum index', 'index'),
            column('median_daily_tons', 'Daily short tons', 'number'),
            column('eligible_years', 'Baseline years', 'number'),
            column('profile_qualified', 'Qualified', 'boolean')
        ],

        shipping_windows: [
            column('region', 'Region'),
            column('month', 'Month', 'month'),
            column('threshold', 'Index threshold', 'number'),
            column('high_volume_years', 'High-volume years', 'number'),
            column('eligible_years', 'Eligible years', 'number'),
            column('recurrence_pct', 'Recurrence', 'percent'),
            column('recurring_high_volume', 'Recurring window', 'boolean')
        ],

        regional_reliability: [
            column('region', 'Region'),
            column('validation_years', 'Validation years', 'number'),
            column('exact_peak_pct', 'Exact peak match', 'percent'),
            column('within_one_month_pct', 'Within one month', 'percent'),
            column('high_volume_precision_pct', 'Precision', 'percent'),
            column('high_volume_recall_pct', 'Recall', 'percent'),
            column('mean_absolute_index_error', 'Mean index error', 'index'),
            column('validation_qualified', 'Qualified', 'boolean')
        ],

        regional_market_evidence: [
            column('analytical_region', 'Region'),
            column('rate_groups', 'Rate groups', 'number'),
            column('median_rate_premium_pct', 'Rate premium', 'percent'),
            column('availability_groups', 'Availability groups', 'number'),
            column('median_capacity_change_pp', 'Capacity change', 'points'),
            column('matched_groups', 'Matched groups', 'number'),
            column('matched_rate_premium_pct', 'Matched premium', 'percent'),
            column('matched_capacity_change_pp', 'Matched capacity', 'points'),
            column('corroborating_groups', 'Corroborating groups', 'number')
        ],

        state_balances: [
            column('state', 'State'),
            column('outbound', 'Outbound short tons', 'number'),
            column('inbound', 'Inbound short tons', 'number'),
            column('net_outbound_tons', 'Net outbound short tons', 'number'),
            column('imbalance_index', 'Imbalance', 'percent')
        ],

        corridor_balances: [
            column('state_a', 'State A'),
            column('state_b', 'State B'),
            column('a_to_b_tons', 'A → B short tons', 'number'),
            column('b_to_a_tons', 'B → A short tons', 'number'),
            column('total_tons', 'Total short tons', 'number'),
            column('directional_balance_pct', 'Directional balance', 'percent'),
            column('same_commodity_overlap_pct', 'Commodity overlap', 'percent'),
            column('estimate_type', 'Estimate type')
        ],

        monthly_pressure: [
            column('month_label', 'Period'),
            column('median_rate_change_pct', 'Rate YoY', 'percent'),
            column('median_capacity_change_pp', 'Capacity change', 'points'),
            column('agricultural_volume_change_pct', 'Agricultural volume YoY', 'percent'),
            column('national_diesel', 'National diesel YoY', 'percent'),
            column('truckload_ppi', 'Truckload PPI YoY', 'percent'),
            column('matched_corridors', 'Matched corridors', 'number'),
            column('matched_origins', 'Matched origins', 'number'),
            column('rate_sample_qualified', 'Qualified rate sample', 'boolean')
        ],

        annual_gateway_totals: [
            column('gateway', 'Gateway zone'),
            column('trade', 'Trade'),
            column('international_mode', 'International mode'),
            column('year', 'Year'),
            column('short_tons', 'Short tons', 'number')
        ],

        border_port_seasonality: [
            column('port', 'Border port'),
            column('country', 'Border country'),
            column('month', 'Month', 'month'),
            column('median_index', 'Crossing index', 'index'),
            column('minimum_index', 'Minimum index', 'index'),
            column('maximum_index', 'Maximum index', 'index'),
            column('historical_years', 'Baseline years', 'number')
        ],

        border_country_comparison: [
            column('country', 'Border country'),
            column('previous_year', 'Previous year'),
            column('current_year', 'Reporting year'),
            column('through_month', 'Through month', 'month'),
            column('matched_ports', 'Matched ports', 'number'),
            column('previous_crossings', 'Previous crossings', 'number'),
            column('current_crossings', 'Current crossings', 'number'),
            column('change_pct', 'Change', 'percent')
        ],

        agricultural_gateway_evidence: [
            column('port', 'Border port'),
            column('state', 'State'),
            column('border_country', 'Border country'),
            column('agricultural_tons', 'Agricultural short tons', 'number'),
            column('truck_crossings', 'Inbound truck crossings', 'number'),
            column('monthly_spearman', 'Monthly correlation', 'index'),
            column('seasonal_spearman', 'Seasonal correlation', 'index'),
            column('agricultural_peak_month', 'Agricultural peak', 'month'),
            column('truck_peak_month', 'Truck crossing peak', 'month'),
            column('assessment_status', 'Assessment status')
        ]
    }

    const months = [
        'January', 'February', 'March', 'April',
        'May', 'June', 'July', 'August',
        'September', 'October', 'November', 'December'
    ]

    const integerFormatter = new Intl.NumberFormat(
        'en-US',
        { maximumFractionDigits: 0 }
    )

    const decimalFormatter = new Intl.NumberFormat(
        'en-US',
        {
            minimumFractionDigits: 0,
            maximumFractionDigits: 2
        }
    )

    const pageSize = 50

    let activeResource = $state<Resource>('seasonal')

    let section = $state<PublicationSection | null>(null)

    let marketContext =
        $state<PublicationSection | null>(null)

    let marketContextLoading = $state(false)

    let marketContextError = $state('')

    let selectedDataset = $state('')

    let search = $state('')

    let selectedMonth = $state('all')

    let sortField = $state('')

    let sortDescending = $state(false)

    let page = $state(0)

    let loading = $state(false)

    let error = $state('')

    let request: AbortController | undefined

    let dataset = $derived(
        section?.datasets[selectedDataset]
    )

    let columns = $derived(
        columnDefinitions[selectedDataset] ?? []
    )

    let hasMonthFilter = $derived(
        columns.some(item => item.field === 'month')
    )

    let filteredRecords = $derived.by(() => {

        if (!dataset) return []

        const query = search.trim().toLowerCase()

        const records = dataset.records.filter(record => {

            const matchesSearch = !query ||
                columns.some(item =>
                    formatValue(
                        record[item.field],
                        item.format
                    ).toLowerCase().includes(query)
                )

            const matchesMonth =
                !hasMonthFilter ||
                selectedMonth === 'all' ||
                record.month === Number(selectedMonth)

            return matchesSearch && matchesMonth
        })

        if (sortField) {

            records.sort((left, right) => {

                const a = left[sortField]
                const b = right[sortField]

                if (a == null && b == null) return 0
                if (a == null) return 1
                if (b == null) return -1

                const comparison =
                    typeof a === 'number' &&
                    typeof b === 'number'
                        ? a - b
                        : String(a).localeCompare(String(b))

                return sortDescending
                    ? -comparison
                    : comparison
            })
        }

        return records
    })

    let pageCount = $derived(
        Math.max(
            1,
            Math.ceil(filteredRecords.length / pageSize)
        )
    )

    let visibleRecords = $derived(
        filteredRecords.slice(
            page * pageSize,
            (page + 1) * pageSize
        )
    )

    function formatValue(
        value: unknown,
        format: Format
    ): string {

        if (value === null || value === undefined) {
            return '—'
        }

        if (format === 'boolean') {
            return value === true ? 'Yes' : 'No'
        }

        if (format === 'month' &&
            typeof value === 'number') {

            return months[value - 1] ?? String(value)
        }

        if (typeof value === 'number') {

            switch (format) {

                case 'number':
                    return integerFormatter.format(value)

                case 'percent':
                    return `${decimalFormatter.format(value)}%`

                case 'points':
                    return `${decimalFormatter.format(value)} pp`

                case 'index':
                    return decimalFormatter.format(value)
            }
        }

        return String(value)
    }

    function resetFilters() {

        search = ''

        selectedMonth = 'all'

        sortField = ''

        sortDescending = false

        page = 0
    }

    function sortBy(field: string) {

        if (sortField === field) {

            sortDescending = !sortDescending

        } else {

            sortField = field

            sortDescending = false
        }

        page = 0
    }

    async function loadMarketContext(
        controller: AbortController,
        expected: PublicationSection
    ) {

        marketContextLoading = true

        marketContextError = ''

        try {

            const response =
                await apiClient.get<PublicationSection>(
                    '/api/intelligence/freight/market-pressure',
                    {
                        signal: controller.signal,
                        cache: 'no-store',
                        fallbackMessage:
                            'Unable to load market context.'
                    }
                )

            if (controller.signal.aborted) return

            if (
                response.catalog_id !== expected.catalog_id ||
                response.release_id !== expected.release_id ||
                response.publication_version !==
                    expected.publication_version
            ) {

                throw new Error(
                    'Market context publication does not match the freight map.'
                )
            }

            marketContext = response

        } catch (cause) {

            if (controller.signal.aborted) return

            marketContextError = cause instanceof Error
                ? cause.message
                : 'Market context is unavailable.'

        } finally {

            if (!controller.signal.aborted) {
                marketContextLoading = false
            }
        }
    }

    async function load(resource: Resource) {

        request?.abort()

        const current = new AbortController()

        request = current

        activeResource = resource

        loading = true

        error = ''

        section = null

        marketContext = null

        marketContextLoading = false

        marketContextError = ''

        selectedDataset = ''

        resetFilters()

        try {

            const response =
                await apiClient.get<PublicationSection>(
                    `/api/intelligence/freight/${resource}`,
                    {
                        signal: current.signal,
                        cache: 'no-store',
                        fallbackMessage:
                            'Unable to load freight intelligence.'
                    }
                )

            if (current.signal.aborted) return

            section = response

            const preferred =
                view === 'directional' &&
                'freight_zone_balances' in response.datasets
                    ? 'freight_zone_balances'
                    : view === 'seasonal' &&
                'commodity_seasonal_profiles' in response.datasets
                    ? 'commodity_seasonal_profiles'
                    : view === 'directional' &&
                      'state_commodity_balances' in response.datasets
                        ? 'state_commodity_balances'
                        : defaultDatasets[resource]

            selectedDataset =
                preferred in response.datasets
                    ? preferred
                    : Object.keys(response.datasets)[0] ?? ''

            if (
                view === 'directional' &&
                resource === 'directional'
            ) {

                void loadMarketContext(
                    current,
                    response
                )
            }

        } catch (cause) {

            if (current.signal.aborted) return

            error = cause instanceof Error
                ? cause.message
                : 'Freight intelligence could not be loaded.'

        } finally {

            if (!current.signal.aborted) {
                loading = false
            }
        }
    }

    onMount(() => {

        void load(
            view === 'overview'
                ? 'seasonal'
                : view
        )

        return () => request?.abort()
    })
</script>

<div class="space-y-6 min-w-0">

    {#if view === 'overview'}

        <label class="flex flex-col gap-2 max-w-sm">

            <span class="text-xs text-content-secondary">
                Intelligence category
            </span>

            <select
                value={activeResource}
                onchange={(event) =>
                    void load(event.currentTarget.value as Resource)
                }
                class="rounded-lg border border-border-default px-3 py-2 text-sm"
            >
                {#each tabs as tab}
                    <option value={tab.id}>
                        {tab.label}
                    </option>
                {/each}
            </select>

        </label>

    {/if}

    {#if loading}

        <p role="status" class="text-content-secondary">
            Loading freight intelligence…
        </p>

    {:else if error}

        <section class="rounded-xl border border-border-default p-6 space-y-3">

            <p role="alert" class="text-sm text-amber-300">
                {error}
            </p>

            <button
                    type="button"
                    onclick={() => void load(activeResource)}
                    class="rounded-lg border border-border-strong px-4 py-2 text-sm hover:bg-surface-hover"
            >
                Retry
            </button>

        </section>

    {:else if section && dataset}

        {#if view !== 'overview'}

        {#if activeResource === 'seasonal'}

            {#if section.datasets.commodity_seasonal_profiles}

                <CommodityFreightExplorer
                    mode="seasonal"
                    records={section.datasets.commodity_seasonal_profiles.records}
                    aggregateRecords={section.datasets.regional_profiles.records}
                />

            {:else}

                <p class="text-sm text-content-secondary">
                    Commodity-level seasonality requires
                    publication version 1.1.0 or later.
                </p>

                <SeasonalHeatmap
                    records={section.datasets.regional_profiles.records}
                    identityField="region_id"
                    labelField="region"
                    title="Agricultural freight seasonality"
                    description="Compare historical shipping intensity by region and calendar month."
                />

            {/if}

        {:else if activeResource === 'directional'}

            {#if section.datasets.freight_zone_balances}

                <FreightZoneHeatmap
                    records={section.datasets.freight_zone_balances.records}
                />

            {:else if section.datasets.state_commodity_balances}

                <CommodityFreightExplorer
                    mode="directional"
                    records={section.datasets.state_commodity_balances.records}
                />

            {:else}

                <p class="text-sm text-content-secondary">
                    Commodity-level geographic freight requires
                    publication version 1.1.0 or later.
                </p>

                <FreightBalanceMap
                    records={section.datasets.state_balances.records}
                />

            {/if}

            <details class="rounded-xl border border-border-default p-4">

                <summary class="cursor-pointer font-medium text-sm">

                    Market Pressure

                    {#if marketContext?.through_year &&
                         marketContext?.through_month}

                        <span class="ml-2 text-xs text-content-secondary">

                            Through
                            {months[marketContext.through_month - 1]}
                            {marketContext.through_year}

                        </span>

                    {/if}

                </summary>

                <div class="mt-4 space-y-4">

                    <p class="text-xs text-content-secondary">

                        National and matched-market pricing,
                        capacity, agricultural demand and fuel trends.
                        These indicators are not specific to the
                        selected geographic freight zone or commodity.

                    </p>

                    {#if marketContextLoading}

                        <p role="status" class="text-sm text-content-secondary">
                            Loading market context…
                        </p>

                    {:else if marketContextError}

                        <p role="alert" class="text-sm text-amber-300">
                            {marketContextError}
                        </p>

                    {:else if marketContext?.datasets.monthly_pressure}

                        <MarketTrendChart
                            records={marketContext.datasets.monthly_pressure.records}
                        />

                    {:else}

                        <p class="text-sm text-content-secondary">
                            Market context is unavailable.
                        </p>

                    {/if}

                </div>

            </details>

        {:else if activeResource === 'market-pressure'}

            <MarketTrendChart
                records={section.datasets.monthly_pressure.records}
            />

        {:else if activeResource === 'gateways'}

            <SeasonalHeatmap
                records={section.datasets.border_port_seasonality.records}
                identityField="port_geography_id"
                labelField="port"
                title="Border crossing seasonality"
                description="Compare historical inbound truck crossing intensity by port and calendar month."
            />

        {/if}

        {/if}

        {#if view === 'overview'}

        <div class="grid gap-3 sm:grid-cols-2 xl:grid-cols-3">

            <div class="rounded-xl border border-border-default p-4">

                <p class="text-xs text-content-secondary">
                    Reporting period
                </p>

                <p class="mt-2 text-lg font-semibold">

                    {#if section.through_year && section.through_month}

                        Through {months[section.through_month - 1]}
                        {section.through_year}

                    {:else if section.reference_year}

                        {section.reference_year}

                    {:else if section.baseline_start_year}

                        {section.baseline_start_year}–{section.baseline_end_year}

                    {:else}

                        Source-specific reporting period

                    {/if}

                </p>

                {#if section.structural_reference_year}
                    <p class="text-xs text-content-secondary mt-1">
                        Structural estimates:
                        {section.structural_reference_year}
                    </p>
                {/if}

            </div>

            <div class="rounded-xl border border-border-default p-4">

                <p class="text-xs text-content-secondary">
                    Published observations
                </p>

                <p class="mt-2 text-lg font-semibold">
                    {integerFormatter.format(dataset.published_records)}
                </p>

            </div>

            <div class="rounded-xl border border-border-default p-4">

                <p class="text-xs text-content-secondary">
                    Intelligence release
                </p>

                <p
                        class="mt-2 font-mono text-sm"
                        title={section.release_id}
                >
                    {section.release_id.slice(0, 16)}…
                </p>

                <p class="mt-1 text-xs text-content-secondary">
                    Publication v{section.publication_version}
                </p>

            </div>

        </div>

        <section class="rounded-xl border border-border-default">

            <div class="p-4 space-y-4">

                <div class="flex flex-wrap items-end gap-4">

                    <label class="flex flex-col gap-2 flex-1 min-w-52">

                        <span class="text-xs text-content-secondary">
                            Analytical dataset
                        </span>

                        <select
                                bind:value={selectedDataset}
                                onchange={resetFilters}
                                class="rounded-lg border border-border-default bg-transparent px-3 py-2 text-sm"
                        >
                            {#each Object.keys(section.datasets) as name}
                                <option value={name}>
                                    {datasetTitles[name] ?? name}
                                </option>
                            {/each}
                        </select>

                    </label>

                    <label class="flex flex-col gap-2 flex-1 min-w-52">

                        <span class="text-xs text-content-secondary">
                            Search observations
                        </span>

                        <input
                                type="search"
                                bind:value={search}
                                oninput={() => page = 0}
                                placeholder="Search states, regions or values"
                                class="rounded-lg border border-border-default bg-transparent px-3 py-2 text-sm"
                        />

                    </label>

                    {#if hasMonthFilter}

                        <label class="flex flex-col gap-2">

                            <span class="text-xs text-content-secondary">
                                Month
                            </span>

                            <select
                                    bind:value={selectedMonth}
                                    onchange={() => page = 0}
                                    class="rounded-lg border border-border-default bg-transparent px-3 py-2 text-sm"
                            >
                                <option value="all">All months</option>

                                {#each months as month, index}
                                    <option value={String(index + 1)}>
                                        {month}
                                    </option>
                                {/each}
                            </select>

                        </label>

                    {/if}

                    <button
                            type="button"
                            onclick={resetFilters}
                            class="rounded-lg border border-border-default px-4 py-2 text-sm hover:bg-surface-hover"
                    >
                        Reset
                    </button>

                </div>

                <p class="text-sm text-content-secondary leading-relaxed">
                    {dataset.interpretation}
                </p>

            </div>

            <div class="overflow-x-auto border-t border-border-default">

                <table class="min-w-full text-sm">

                    <thead>

                    <tr class="border-b border-border-default">

                        {#each columns as item}

                            <th
                                    scope="col"
                                    aria-sort={sortField === item.field
                                        ? sortDescending
                                            ? 'descending'
                                            : 'ascending'
                                        : 'none'}
                                    class="px-4 py-3 text-left whitespace-nowrap"
                            >

                                <button
                                        type="button"
                                        onclick={() => sortBy(item.field)}
                                        class="font-medium hover:underline"
                                >
                                    {item.label}

                                    {#if sortField === item.field}
                                        {sortDescending ? '↓' : '↑'}
                                    {/if}

                                </button>

                            </th>

                        {/each}

                    </tr>

                    </thead>

                    <tbody>

                    {#each visibleRecords as record}

                        <tr class="border-b border-border-default hover:bg-surface-hover">

                            {#each columns as item}

                                <td class="px-4 py-3 whitespace-nowrap tabular-nums">

                                    {formatValue(
                                        record[item.field],
                                        item.format
                                    )}

                                </td>

                            {/each}

                        </tr>

                    {:else}

                        <tr>
                            <td
                                    colspan={columns.length || 1}
                                    class="p-8 text-center text-content-secondary"
                            >
                                No observations match the selected filters.
                            </td>
                        </tr>

                    {/each}

                    </tbody>

                </table>

            </div>

            <div class="flex flex-wrap justify-between items-center gap-3 p-4">

                <p class="text-xs text-content-secondary">

                    {#if filteredRecords.length}

                        Showing
                        {integerFormatter.format(page * pageSize + 1)}–
                        {integerFormatter.format(
                            Math.min(
                                (page + 1) * pageSize,
                                filteredRecords.length
                            )
                        )}
                        of {integerFormatter.format(filteredRecords.length)}
                        observations

                    {:else}

                        0 observations

                    {/if}

                </p>

                <div class="flex items-center gap-3">

                    <button
                            type="button"
                            disabled={page === 0}
                            onclick={() => page--}
                            class="rounded-lg border border-border-default px-3 py-2 text-sm disabled:opacity-40"
                    >
                        Previous
                    </button>

                    <span class="text-sm">
                        {page + 1} / {pageCount}
                    </span>

                    <button
                            type="button"
                            disabled={page + 1 >= pageCount}
                            onclick={() => page++}
                            class="rounded-lg border border-border-default px-3 py-2 text-sm disabled:opacity-40"
                    >
                        Next
                    </button>

                </div>

            </div>

        </section>

        {/if}

        <details class="rounded-xl border border-border-default p-4">

            <summary class="cursor-pointer font-medium text-sm">
                Methodology and source limitations
            </summary>

            <div class="mt-4 space-y-3 text-sm text-content-secondary">

                <p>
                    Assessment: {dataset.assessment}
                </p>

                <p>
                    Product: {dataset.product}
                </p>

                <p>
                    Assessment version: {dataset.assessment_version}
                </p>

                <ul class="list-disc pl-5 space-y-1">

                    {#each dataset.limitations as limitation}
                        <li>{limitation}</li>
                    {/each}

                </ul>

                <p>
                    Missing measurements are displayed as a dash.
                    Historical freight intelligence does not guarantee
                    available loads or future market conditions.
                </p>

            </div>

        </details>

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
