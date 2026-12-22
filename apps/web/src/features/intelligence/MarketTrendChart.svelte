<script lang="ts">

    type Observation = Record<string, unknown>

    let {
        records
    }: {
        records: Observation[]
    } = $props()

    const metrics = [
        {
            field: 'median_rate_change_pct',
            label: 'Refrigerated freight rate change',
            unit: '%'
        },
        {
            field: 'national_diesel',
            label: 'National diesel price change',
            unit: '%'
        },
        {
            field: 'agricultural_volume_change_pct',
            label: 'Agricultural freight volume change',
            unit: '%'
        },
        {
            field: 'median_capacity_change_pp',
            label: 'Reported tight-capacity change',
            unit: 'pp'
        },
        {
            field: 'truckload_ppi',
            label: 'Truckload producer price index change',
            unit: '%'
        },
        {
            field: 'truck_tonnage',
            label: 'Truck tonnage index change',
            unit: '%'
        }
    ]

    let selectedMetric = $state(
        'median_rate_change_pct'
    )

    let metric = $derived(
        metrics.find(item =>
            item.field === selectedMetric
        )!
    )

    let observations = $derived(
        [...records].sort(
            (a, b) => Number(a.period) - Number(b.period)
        )
    )

    function measurement(
        observation: Observation
    ): number | null {

        const value = observation[selectedMetric]

        return typeof value === 'number' &&
        Number.isFinite(value)
            ? value
            : null
    }

    let measurements = $derived(
        observations
            .map(measurement)
            .filter(
                (value): value is number => value !== null
            )
    )

    let maximum = $derived(
        Math.max(1, ...measurements.map(Math.abs))
    )

    let latest = $derived(
        [...observations]
            .reverse()
            .find(item => measurement(item) !== null)
    )

    function format(value: number | null): string {

        return value === null
            ? '—'
            : `${value > 0 ? '+' : ''}${value.toFixed(2)} ${metric.unit}`
    }

</script>

<section class="rounded-xl border border-border-default p-4 space-y-4">

    <div class="flex flex-wrap justify-between items-start gap-4">

        <div>

            <h2 class="font-semibold text-base">
                Freight market trends
            </h2>

            <p class="text-xs text-content-secondary mt-1">
                Matched year-over-year monthly changes
            </p>

        </div>

        {#if latest}

            <div class="text-right">

                <p class="text-xs text-content-secondary">
                    {latest.month_label}
                </p>

                <p class="text-2xl font-semibold tabular-nums">
                    {format(measurement(latest))}
                </p>

            </div>

        {/if}

    </div>

    <select
            bind:value={selectedMetric}
            aria-label="Select market trend measurement"
            class="rounded-lg border border-border-default bg-transparent px-3 py-2 text-sm"
    >

        {#each metrics as item}

            <option value={item.field}>
                {item.label}
            </option>

        {/each}

    </select>

    <div class="overflow-x-auto">

        <div class="flex min-w-[750px] gap-1">

            <div class="flex flex-col justify-between h-[220px] pr-2 text-xs text-content-secondary">

                <span>
                    +{maximum.toFixed(0)} {metric.unit}
                </span>

                <span>0</span>

                <span>
                    −{maximum.toFixed(0)} {metric.unit}
                </span>

            </div>

            <div class="flex flex-1 gap-1">

                {#each observations as observation, index}

                    {@const value = measurement(observation)}

                    <div
                            class="flex-1 min-w-3"
                            title={`${observation.month_label}: ${format(value)}`}
                    >

                        <div class="relative h-[220px]">

                            <div class="absolute top-1/2 left-0 right-0 border-t border-border-strong"></div>

                            {#if value !== null && value !== 0}

                                <div
                                        class={`absolute left-0 right-0 rounded-sm ${
                                        value > 0
                                            ? 'bg-[#4296d2]'
                                            : 'bg-[#d29049]'
                                    }`}
                                        style={`height: ${Math.abs(value) / maximum * 50}%; ${
                                        value > 0
                                            ? 'bottom: 50%;'
                                            : 'top: 50%;'
                                    }`}
                                ></div>

                            {:else if value === null}

                                <div
                                        class="absolute top-1/2 w-full text-center text-content-secondary text-xs"
                                >
                                    ·
                                </div>

                            {/if}

                        </div>

                        {#if index % 3 === 0}

                            <div
                                    class="text-[10px] text-content-secondary whitespace-nowrap mt-2"
                                    style="writing-mode: vertical-rl;"
                            >
                                {observation.month_label}
                            </div>

                        {/if}

                    </div>

                {/each}

            </div>

        </div>

    </div>

    <div class="flex flex-wrap gap-4 text-xs text-content-secondary">

        <span class="flex items-center gap-2">
            <span class="w-3 h-3 rounded-sm bg-[#4296d2]"></span>
            Positive change
        </span>

        <span class="flex items-center gap-2">
            <span class="w-3 h-3 rounded-sm bg-[#d29049]"></span>
            Negative change
        </span>

    </div>

    <p class="text-xs text-content-secondary">
        Direction of change does not establish profitability.
        See the associated table for sample qualification and coverage.
    </p>

</section>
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
