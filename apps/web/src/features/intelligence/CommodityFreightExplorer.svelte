<script lang="ts">
    import FreightBalanceMap from './FreightBalanceMap.svelte'
    import SeasonalHeatmap from './SeasonalHeatmap.svelte'

    type Observation = Record<string, unknown>

    type Mode = 'seasonal' | 'directional'

    type Commodity = {
        id: string
        label: string
    }

    type Region = {
        id: string
        label: string
    }

    let {
        mode,
        records,
        aggregateRecords = []
    }: {
        mode: Mode
        records: Observation[]
        aggregateRecords?: Observation[]
    } = $props()

    const months = [
        'Jan', 'Feb', 'Mar', 'Apr',
        'May', 'Jun', 'Jul', 'Aug',
        'Sep', 'Oct', 'Nov', 'Dec'
    ]

    const fullMonths = [
        'January', 'February', 'March', 'April',
        'May', 'June', 'July', 'August',
        'September', 'October', 'November', 'December'
    ]

    const numberFormatter = new Intl.NumberFormat('en-US', {
        maximumFractionDigits: 1
    })

    const compactFormatter = new Intl.NumberFormat('en-US', {
        notation: 'compact',
        maximumFractionDigits: 1
    })

    let search = $state('')
    let selectedCommodity = $state('')
    let selectedRegion = $state('all_reported')
    let selectedMonth = $state<number | null>(null)

    function text(value: unknown): string {
        return typeof value === 'string' ? value : ''
    }

    function numeric(value: unknown): number | null {
        return typeof value === 'number'
        && Number.isFinite(value)
            ? value
            : null
    }

    function format(value: unknown): string {
        const result = numeric(value)

        return result === null
            ? '—'
            : numberFormatter.format(result)
    }

    function compact(value: number): string {
        return compactFormatter.format(value)
    }

    function commodityId(record: Observation): string {
        return text(
            mode === 'seasonal'
                ? record.commodity_id
                : record.commodity_code
        )
    }

    function commodityLabel(record: Observation): string {
        return text(
            mode === 'seasonal'
                ? record.commodity
                : record.commodity_name
        )
    }

    function regionId(record: Observation): string {
        return record.scope === 'all_reported'
            ? 'all_reported'
            : `region:${text(record.region_id)}`
    }

    let commodities = $derived.by(() => {
        const unique = new Map<string, Commodity>()

        for (const record of records) {
            const id = commodityId(record)
            const label = commodityLabel(record)

            if (id && label) {
                unique.set(id, { id, label })
            }
        }

        return [...unique.values()].sort(
            (a, b) => a.label.localeCompare(b.label)
        )
    })

    let filteredCommodities = $derived(
        commodities.filter(commodity =>
            commodity.label.toLowerCase().includes(
                search.trim().toLowerCase()
            ) ||
            (
                mode === 'directional' &&
                commodity.id.includes(search.trim())
            )
        )
    )

    let activeCommodity = $derived(
        commodities.find(
            commodity => commodity.id === selectedCommodity
        )
    )

    let selectedRecords = $derived(
        records.filter(
            record => commodityId(record) === selectedCommodity
        )
    )

    let regions = $derived.by(() => {
        const unique = new Map<string, Region>()

        for (const record of selectedRecords) {
            const id = regionId(record)

            const label = id === 'all_reported'
                ? 'All reporting regions'
                : text(record.region)

            if (label) {
                unique.set(id, { id, label })
            }
        }

        return [...unique.values()].sort((a, b) => {
            if (a.id === 'all_reported') return -1
            if (b.id === 'all_reported') return 1

            return a.label.localeCompare(b.label)
        })
    })

    let effectiveRegion = $derived(
        regions.some(region => region.id === selectedRegion)
            ? selectedRegion
            : regions[0]?.id ?? ''
    )

    let monthlyObservations = $derived.by(() => {
        const byMonth = new Map<number, Observation>()

        for (const record of selectedRecords) {
            if (regionId(record) !== effectiveRegion) {
                continue
            }

            const month = numeric(record.month)

            if (month !== null) {
                byMonth.set(month, record)
            }
        }

        return months.map((label, index) => {
            const record = byMonth.get(index + 1)

            const value = numeric(
                record?.median_reported_tons
            )

            const validYears = numeric(record?.valid_years)
            const expectedYears = numeric(record?.expected_years)

            return {
                month: index + 1,
                label,
                record,
                value,
                validYears,
                expectedYears,
                partial:
                    validYears !== null &&
                    expectedYears !== null &&
                    validYears < expectedYears
            }
        })
    })

    let values = $derived(
        monthlyObservations.flatMap(
            observation => observation.value === null
                ? []
                : [observation.value]
        )
    )

    let maximum = $derived(
        Math.max(1, ...values)
    )

    let minimum = $derived(
        Math.min(0, ...values)
    )

    let chartRange = $derived(maximum - minimum)

    let zeroPosition = $derived(
        maximum / chartRange * 100
    )

    let inspectedMonth = $derived(
        monthlyObservations.find(
            observation => observation.month === selectedMonth
        )
    )

    function chooseCommodity(id: string) {
        selectedCommodity = id
        selectedRegion = 'all_reported'
        selectedMonth = null
    }

    function clearSelection() {
        selectedCommodity = ''
        selectedRegion = 'all_reported'
        selectedMonth = null
        search = ''
    }
</script>

<section class="commodity-explorer">
    <div class="explorer-heading">
        <div>
            <h2>
                {mode === 'seasonal'
                    ? 'Agricultural commodities'
                    : 'Freight commodities'}
            </h2>

            <p class="secondary">
                {mode === 'seasonal'
                    ? 'Select a commodity to explore historical monthly shipping patterns.'
                    : 'Select a commodity to explore its geographic freight distribution.'}
            </p>
        </div>

        <span class="secondary">
            {commodities.length} commodities
        </span>
    </div>

    {#if mode === 'seasonal'}

        <div class="seasonal-toolbar">

            <label
                class="seasonal-control"
                for="seasonal-commodity-search"
            >

                <span class="secondary">
                    Search commodities
                </span>

                <input
                    id="seasonal-commodity-search"
                    type="search"
                    bind:value={search}
                    placeholder="Search agricultural commodities"
                />

            </label>

            <label
                class="seasonal-control"
                for="seasonal-commodity-selection"
            >

                <span class="secondary">
                    Commodity
                </span>

                <select
                    id="seasonal-commodity-selection"
                    value={selectedCommodity}
                    onchange={(event) =>
                        chooseCommodity(event.currentTarget.value)
                    }
                >

                    <option value="">
                        All commodities
                    </option>

                    {#if activeCommodity &&
                         !filteredCommodities.some(
                             commodity => commodity.id === selectedCommodity
                         )}

                        <option value={activeCommodity.id}>
                            {activeCommodity.label}
                        </option>

                    {/if}

                    {#each filteredCommodities as commodity (commodity.id)}

                        <option value={commodity.id}>
                            {commodity.label}
                        </option>

                    {/each}

                </select>

            </label>

            <button
                type="button"
                class="secondary-button"
                onclick={clearSelection}
            >
                Reset
            </button>

        </div>

    {:else}

    <div class="search-row">
        <input
                type="search"
                bind:value={search}
                placeholder="Search commodities"
                aria-label="Search commodities"
        />

        {#if selectedCommodity || search}
            <button
                    type="button"
                    class="secondary-button"
                    onclick={clearSelection}
            >
                Reset
            </button>
        {/if}
    </div>

    <div
            class="commodity-list"
            role="group"
            aria-label="Available commodities"
    >
        {#each filteredCommodities as commodity (commodity.id)}
            <button
                    type="button"
                    class="commodity-button"
                    class:active={selectedCommodity === commodity.id}
                    aria-pressed={selectedCommodity === commodity.id}
                    onclick={() => chooseCommodity(commodity.id)}
            >
                {#if mode === 'directional'}
                    <span class="commodity-code">
                        {commodity.id}
                    </span>
                {/if}

                <span>{commodity.label}</span>
            </button>
        {:else}
            <p class="secondary">
                No matching commodities.
            </p>
        {/each}
    </div>

    {/if}

    {#if mode === 'seasonal' &&
         !selectedCommodity &&
         aggregateRecords.length > 0}

        <div class="visualization">

            <SeasonalHeatmap
                records={aggregateRecords}
                identityField="region_id"
                labelField="region"
                title="All commodities — regional shipping seasonality"
                description="Compare historical shipping intensity across reporting regions and calendar months."
            />

        </div>

    {:else if activeCommodity}

        <div class="visualization">
            <div class="explorer-heading">
                <div>
                    <h2>{activeCommodity.label}</h2>

                    <p class="secondary">
                        {mode === 'seasonal'
                            ? 'Median monthly reported freight weight'
                            : 'Domestic structural freight — FAF 2024'}
                    </p>
                </div>

                {#if mode === 'seasonal'}
                    <label class="region-control">
                        <span class="secondary">Reporting region</span>

                        <select
                                value={effectiveRegion}
                                onchange={(event) => {
                                selectedRegion = event.currentTarget.value
                                selectedMonth = null
                            }}
                        >
                            {#each regions as region (region.id)}
                                <option value={region.id}>
                                    {region.label}
                                </option>
                            {/each}
                        </select>
                    </label>
                {/if}
            </div>

            {#if mode === 'directional'}
                {#key selectedCommodity}
                    <FreightBalanceMap records={selectedRecords} />
                {/key}

            {:else}
                <div class="chart-heading">
                    <span class="secondary">
                        Weight in short tons
                    </span>

                    <span class="secondary">
                        2023–2025 baseline
                    </span>
                </div>

                <div class="chart-scroll">
                    <div class="chart">
                        <div class="axis">
                            <span>{compact(maximum)}</span>

                            <span
                                    class="axis-zero"
                                    style={`top:${zeroPosition}%`}
                            >
                                0
                            </span>

                            {#if minimum < 0}
                                <span>{compact(minimum)}</span>
                            {/if}
                        </div>

                        <div class="chart-months">
                            {#each monthlyObservations as observation (observation.month)}
                                <button
                                        type="button"
                                        class="month-column"
                                        class:selected={selectedMonth === observation.month}
                                        aria-pressed={selectedMonth === observation.month}
                                        aria-label={`${fullMonths[observation.month - 1]}: ${format(observation.value)} short tons`}
                                        onclick={() => {
                                        selectedMonth = observation.month
                                    }}
                                >
                                    <span class="plot">
                                        <span
                                                class="baseline"
                                                style={`top:${zeroPosition}%`}
                                        ></span>

                                        {#if observation.value !== null}
                                            <span
                                                    class="bar"
                                                    class:partial={observation.partial}
                                                    class:negative={observation.value < 0}
                                                    style={`
                                                    top:${
                                                        observation.value >= 0
                                                            ? (maximum - observation.value) / chartRange * 100
                                                            : zeroPosition
                                                    }%;
                                                    height:${
                                                        Math.abs(observation.value) / chartRange * 100
                                                    }%;
                                                `}
                                            ></span>
                                        {:else}
                                            <span class="missing">—</span>
                                        {/if}
                                    </span>

                                    <span class="month-label">
                                        {observation.label}
                                    </span>

                                    <span class="month-value">
                                        {observation.value === null
                                            ? '—'
                                            : compact(observation.value)}
                                    </span>
                                </button>
                            {/each}
                        </div>
                    </div>
                </div>

                <div class="legend">
                    <span>
                        <i class="legend-swatch complete"></i>
                        Full baseline coverage
                    </span>

                    <span>
                        <i class="legend-swatch incomplete"></i>
                        Partial baseline coverage
                    </span>

                    <span>
                        <i class="legend-swatch correction"></i>
                        Negative reported weight
                    </span>

                    <span>
                        — No valid observation
                    </span>
                </div>

                {#if inspectedMonth}
                    <div class="month-details">
                        <h3>
                            {fullMonths[inspectedMonth.month - 1]}
                        </h3>

                        <div class="measurement-grid">
                            <div>
                                <span class="secondary">Median weight</span>
                                <strong>
                                    {format(inspectedMonth.value)} tons
                                </strong>
                            </div>

                            <div>
                                <span class="secondary">Minimum weight</span>
                                <strong>
                                    {format(inspectedMonth.record?.minimum_reported_tons)}
                                </strong>
                            </div>

                            <div>
                                <span class="secondary">Maximum weight</span>
                                <strong>
                                    {format(inspectedMonth.record?.maximum_reported_tons)}
                                </strong>
                            </div>

                            <div>
                                <span class="secondary">Valid baseline years</span>
                                <strong>
                                    {format(inspectedMonth.validYears)}
                                    /
                                    {format(inspectedMonth.expectedYears)}
                                </strong>
                            </div>
                        </div>
                    </div>
                {/if}

                <p class="secondary source-note">
                    Source: USDA reported agricultural freight volumes.
                    Missing months are not treated as zero.
                    Reported weight does not establish available loads.
                </p>
            {/if}
        </div>

    {:else}
        <div class="empty-state">
            <h3>Select a commodity</h3>

            <p class="secondary">
                {mode === 'seasonal'
                    ? 'Its seasonal shipping chart will appear here.'
                    : 'Its geographic freight map will appear here.'}
            </p>
        </div>
    {/if}
</section>

<style>
    .commodity-explorer {
        display: flex;
        flex-direction: column;
        gap: 1rem;
        color: #e2e8f0;
        min-width: 0;
    }

    .explorer-heading {
        display: flex;
        justify-content: space-between;
        align-items: flex-start;
        flex-wrap: wrap;
        gap: 0.75rem;
    }

    h2 {
        font-size: 1rem;
        font-weight: 600;
        margin: 0;
    }

    h3 {
        font-size: 0.875rem;
        font-weight: 600;
        margin: 0;
    }

    .secondary {
        color: #94a3b8;
        font-size: 0.75rem;
    }

    p {
        margin: 0.35rem 0 0;
    }

    .seasonal-toolbar {
        display: flex;
        flex-wrap: wrap;
        align-items: end;
        gap: 0.75rem;
    }

    .seasonal-control {
        display: flex;
        flex-direction: column;
        gap: 0.35rem;
        min-width: 200px;
        max-width: 340px;
        flex: 1;
    }

    .search-row {
        display: flex;
        gap: 0.5rem;
    }

    input,
    select,
    button {
        font: inherit;
    }

    input,
    select {
        color-scheme: dark;
        color: #e2e8f0;
        background: #0d1e30;
        border: 1px solid #304357;
        border-radius: 0.375rem;
        padding: 0.65rem 0.75rem;
        font-size: 0.8rem;
    }

    input {
        flex: 1;
        min-width: 0;
    }

    option {
        background: #0d1e30;
        color: #e2e8f0;
    }

    button {
        cursor: pointer;
    }

    button:focus-visible,
    input:focus-visible,
    select:focus-visible {
        outline: 2px solid #38bdf8;
        outline-offset: 2px;
    }

    .secondary-button {
        padding: 0.5rem 0.85rem;
        color: #cbd5e1;
        background: #12253a;
        border: 1px solid #304357;
        border-radius: 0.375rem;
        font-size: 0.75rem;
    }

    .commodity-list {
        display: grid;
        grid-template-columns: repeat(
            auto-fill,
            minmax(175px, 1fr)
        );
        align-content: start;
        gap: 0.45rem;
        max-height: 15rem;
        overflow-y: auto;
        padding: 0.35rem;
        scrollbar-color: #40536a #0d1e30;
    }

    .commodity-button {
        display: flex;
        align-items: center;
        gap: 0.5rem;
        text-align: left;
        padding: 0.65rem 0.75rem;
        min-height: 2.65rem;
        font-size: 0.75rem;
        color: #cbd5e1;
        background: #12253a;
        border: 1px solid #293e54;
        border-radius: 0.375rem;
    }

    .commodity-button:hover {
        background: #1c3854;
        border-color: #5799c6;
    }

    .commodity-button.active {
        background: #0369a1;
        border-color: #38bdf8;
        color: #ffffff;
    }

    .commodity-code {
        color: #94a3b8;
        font-size: 0.65rem;
        font-variant-numeric: tabular-nums;
    }

    .commodity-button.active .commodity-code {
        color: #ffffff;
    }

    .visualization {
        display: flex;
        flex-direction: column;
        gap: 1rem;
        padding-top: 1rem;
        border-top: 1px solid #293e54;
    }

    .region-control {
        display: flex;
        flex-direction: column;
        gap: 0.4rem;
    }

    .chart-heading {
        display: flex;
        justify-content: space-between;
        gap: 1rem;
    }

    .chart-scroll {
        overflow-x: auto;
    }

    .chart {
        display: flex;
        gap: 0.5rem;
        min-width: 670px;
    }

    .axis {
        position: relative;
        display: flex;
        flex-direction: column;
        justify-content: space-between;
        height: 275px;
        width: 3.25rem;
        flex-shrink: 0;
        text-align: right;
        font-size: 0.7rem;
        color: #94a3b8;
    }

    .axis-zero {
        position: absolute;
        right: 0;
        transform: translateY(-50%);
    }

    .chart-months {
        display: grid;
        grid-template-columns: repeat(12, minmax(0, 1fr));
        gap: 0.35rem;
        width: 100%;
    }

    .month-column {
        display: flex;
        flex-direction: column;
        align-items: center;
        gap: 0.35rem;
        padding: 0;
        border: 0;
        color: #cbd5e1;
        background: transparent;
        min-width: 0;
    }

    .plot {
        display: block;
        position: relative;
        width: 100%;
        height: 275px;
        background: repeating-linear-gradient(
                to bottom,
                #23384d 0,
                #23384d 1px,
                transparent 1px,
                transparent 25%
        );
    }

    .baseline {
        position: absolute;
        left: 0;
        right: 0;
        border-top: 1px solid #94a3b8;
    }

    .bar {
        position: absolute;
        left: 12%;
        right: 12%;
        background: #38a6e8;
        border-radius: 3px;
    }

    .bar.partial {
        background: repeating-linear-gradient(
                135deg,
                #2180b2,
                #2180b2 5px,
                #164d70 5px,
                #164d70 10px
        );
    }

    .bar.negative {
        background: #d97706;
    }

    .month-column:hover .bar,
    .month-column.selected .bar {
        box-shadow: 0 0 0 2px #bae6fd;
    }

    .month-column.selected .month-label {
        color: #7dd3fc;
        font-weight: 700;
    }

    .missing {
        position: absolute;
        left: 0;
        right: 0;
        top: 50%;
        color: #64748b;
    }

    .month-label,
    .month-value {
        font-size: 0.7rem;
    }

    .month-value {
        color: #94a3b8;
        font-variant-numeric: tabular-nums;
    }

    .legend {
        display: flex;
        flex-wrap: wrap;
        gap: 0.75rem 1rem;
        color: #94a3b8;
        font-size: 0.7rem;
    }

    .legend span {
        display: flex;
        align-items: center;
        gap: 0.35rem;
    }

    .legend-swatch {
        width: 0.65rem;
        height: 0.65rem;
        border-radius: 2px;
    }

    .complete {
        background: #38a6e8;
    }

    .incomplete {
        background: repeating-linear-gradient(
                135deg,
                #2180b2,
                #2180b2 3px,
                #164d70 3px,
                #164d70 6px
        );
    }

    .correction {
        background: #d97706;
    }

    .month-details {
        border: 1px solid #293e54;
        background: #0d1e30;
        border-radius: 0.5rem;
        padding: 1rem;
    }

    .measurement-grid {
        display: grid;
        grid-template-columns: repeat(
            auto-fit,
            minmax(145px, 1fr)
        );
        gap: 1rem;
        margin-top: 0.75rem;
    }

    .measurement-grid > div {
        display: flex;
        flex-direction: column;
        gap: 0.35rem;
    }

    strong {
        font-size: 0.85rem;
    }

    .empty-state {
        padding: 3rem 1rem;
        text-align: center;
        border: 1px dashed #304357;
        border-radius: 0.5rem;
    }

    .source-note {
        line-height: 1.5;
    }
</style>