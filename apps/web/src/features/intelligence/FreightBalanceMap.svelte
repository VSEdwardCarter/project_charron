<script lang="ts">
    import { onMount } from 'svelte'

    import Map from 'ol/Map'
    import View from 'ol/View'
    import GeoJSON from 'ol/format/GeoJSON'
    import VectorLayer from 'ol/layer/Vector'
    import VectorSource from 'ol/source/Vector'

    import Fill from 'ol/style/Fill'
    import Stroke from 'ol/style/Stroke'
    import Style from 'ol/style/Style'

    import { transformExtent } from 'ol/proj'

    import 'ol/ol.css'

    type Observation = Record<string, unknown>

    let {
        records
    }: {
        records: Observation[]
    } = $props()

    let target: HTMLDivElement

    let map: Map | undefined

    let layer: VectorLayer | undefined

    let selectedCode = $state('')

    let selectedRegion = $state('continental')

    type MapMetric = 'volume' | 'imbalance'

    let metric = $state<MapMetric>('volume')

    let loading = $state(true)

    let error = $state('')

    let stateRecords = $derived(
        Object.fromEntries(
            records.map(record => [
                String(record.state_code).padStart(2, '0'),
                record
            ])
        )
    )

    let selected = $derived(
        stateRecords[selectedCode]
    )

    const regions: Record<string, number[]> = {
        continental: [-125, 24, -66, 50],
        alaska: [-180, 49, -129, 73],
        hawaii: [-161, 18, -154, 23]
    }

    const imbalanceLegend = [
        { color: '#a93d23', label: 'Strong net inbound' },
        { color: '#e59555', label: 'Net inbound' },
        { color: '#929eac', label: 'Near balance' },
        { color: '#62a7dc', label: 'Net outbound' },
        { color: '#175b9d', label: 'Strong net outbound' },
        { color: '#374151', label: 'No observation' }
    ]

    const volumeLegend = [
        { color: '#26394c', label: 'Reported zero' },
        { color: '#bde8f8', label: 'Above 0 – below 10,000' },
        { color: '#79c7ed', label: '10,000 – below 100,000' },
        { color: '#329bd5', label: '100,000 – below 1 million' },
        { color: '#1764ac', label: '1 million – below 10 million' },
        { color: '#7c3aed', label: '10 million or more' },
        { color: '#374151', label: 'No observation' }
    ]

    let legend = $derived(
        metric === 'volume'
            ? volumeLegend
            : imbalanceLegend
    )

    function volumeColor(value: unknown): string {

        if (
            typeof value !== 'number' ||
            !Number.isFinite(value) ||
            value < 0
        ) {
            return '#374151'
        }

        if (value === 0) return '#26394c'
        if (value < 10_000) return '#bde8f8'
        if (value < 100_000) return '#79c7ed'
        if (value < 1_000_000) return '#329bd5'
        if (value < 10_000_000) return '#1764ac'

        return '#7c3aed'
    }

    function colorFor(value: unknown): string {

        if (
            typeof value !== 'number' ||
            !Number.isFinite(value)
        ) {
            return '#374151'
        }

        if (value <= -15) return '#a93d23'
        if (value < -5) return '#e59555'
        if (value <= 5) return '#929eac'
        if (value < 15) return '#62a7dc'

        return '#175b9d'
    }

    function format(value: unknown): string {

        return typeof value === 'number'
            ? value.toLocaleString('en-US', {
                maximumFractionDigits: 0
            })
            : '—'
    }

    function percentage(value: unknown): string {

        return typeof value === 'number'
            ? `${value.toFixed(2)}%`
            : '—'
    }

    function focusRegion(region: string) {

        selectedRegion = region

        if (!map) return

        map.getView().fit(
            transformExtent(
                regions[region],
                'EPSG:4326',
                'EPSG:3857'
            ),
            {
                padding: [24, 24, 24, 24],
                duration: 400,
                maxZoom: 7
            }
        )
    }

    $effect(() => {

        // Redraw when the analytical records or selected state change.
        void stateRecords
        void selectedCode
        void metric

        layer?.changed()
    })

    onMount(() => {

        const controller = new AbortController()

        async function initialize() {

            try {

                const response = await fetch(
                    `${import.meta.env.BASE_URL}geography/us-states-2024.geojson`,
                    { signal: controller.signal }
                )

                if (!response.ok) {
                    throw new Error(
                        'State geographic reference is unavailable.'
                    )
                }

                const geography = await response.json()

                if (controller.signal.aborted) return

                const features = new GeoJSON().readFeatures(
                    geography,
                    {
                        dataProjection: 'EPSG:4326',
                        featureProjection: 'EPSG:3857'
                    }
                )

                const source = new VectorSource({
                    features,
                    wrapX: true
                })

                layer = new VectorLayer({
                    source,

                    style: feature => {

                        const code = String(
                            feature.get('GEOID')
                        )

                        const record = stateRecords[code]

                        return new Style({

                            fill: new Fill({
                                color: metric === 'volume'
                                    ? volumeColor(record?.directional_tons)
                                    : colorFor(record?.imbalance_index)
                            }),

                            stroke: new Stroke({
                                color: code === selectedCode
                                    ? '#ffffff'
                                    : '#17283c',
                                width: code === selectedCode
                                    ? 3
                                    : 1
                            })
                        })
                    }
                })

                map = new Map({

                    target,

                    layers: [layer],

                    view: new View({
                        center: [0, 0],
                        zoom: 3,
                        multiWorld: true,
                        minZoom: 2,
                        maxZoom: 9
                    })
                })

                map.on('singleclick', event => {

                    const feature = map?.forEachFeatureAtPixel(
                        event.pixel,
                        item => item
                    )

                    selectedCode = feature
                        ? String(feature.get('GEOID'))
                        : ''
                })

                focusRegion('continental')

            } catch (cause) {

                if (controller.signal.aborted) return

                error = cause instanceof Error
                    ? cause.message
                    : 'Unable to initialize freight map.'

            } finally {

                if (!controller.signal.aborted) {
                    loading = false
                }
            }
        }

        void initialize()

        return () => {

            controller.abort()

            map?.setTarget(undefined)
            map?.dispose()

            map = undefined
        }
    })
</script>

<section class="rounded-xl border border-border-default overflow-hidden">

    <div class="p-4 space-y-3">

        <h2 class="font-semibold text-base">
            {metric === 'volume'
                ? 'Geographic freight volume'
                : 'Geographic freight imbalance'}
        </h2>

        <p class="text-xs text-content-secondary">
            {metric === 'volume'
                ? 'Combined inbound and outbound freight weight at state endpoints.'
                : 'Relative balance between inbound and outbound freight weight.'}
            Select a state to inspect its measurements.
        </p>

        <div class="flex flex-wrap gap-2"
             role="group"
             aria-label="Map measurement">

            <button
                type="button"
                aria-pressed={metric === 'volume'}
                onclick={() => metric = 'volume'}
                class={`rounded-lg border px-3 py-2 text-xs ${
                    metric === 'volume'
                        ? 'bg-action-primary text-action-text border-transparent'
                        : 'border-border-default hover:bg-surface-hover'
                }`}
            >
                Freight volume
            </button>

            <button
                type="button"
                aria-pressed={metric === 'imbalance'}
                onclick={() => metric = 'imbalance'}
                class={`rounded-lg border px-3 py-2 text-xs ${
                    metric === 'imbalance'
                        ? 'bg-action-primary text-action-text border-transparent'
                        : 'border-border-default hover:bg-surface-hover'
                }`}
            >
                Directional imbalance
            </button>

        </div>

        <div class="flex flex-wrap gap-2">

            {#each [
                { id: 'continental', label: 'Continental US' },
                { id: 'alaska', label: 'Alaska' },
                { id: 'hawaii', label: 'Hawaii' }
            ] as region}

                <button
                        type="button"
                        aria-pressed={selectedRegion === region.id}
                        onclick={() => focusRegion(region.id)}
                        class={`rounded-lg border px-3 py-2 text-xs ${
                        selectedRegion === region.id
                            ? 'bg-action-primary text-action-text border-transparent'
                            : 'border-border-default hover:bg-surface-hover'
                    }`}
                >
                    {region.label}
                </button>

            {/each}

        </div>

    </div>

    {#if loading}
        <p role="status" class="px-4 text-sm text-content-secondary">
            Loading geographic reference…
        </p>
    {/if}

    {#if error}
        <p role="alert" class="p-4 text-sm text-amber-300">
            {error}
        </p>
    {/if}

    <div
            bind:this={target}
            class="w-full bg-[#091829]"
            style="height: clamp(460px, 65vh, 850px);"
    ></div>

    <div class="p-4 space-y-4">

        <div class="flex flex-wrap gap-x-5 gap-y-2">

            {#each legend as item}

                <div class="flex items-center gap-2">

                    <span
                            class="w-3 h-3 rounded-sm"
                            style={`background: ${item.color}`}
                    ></span>

                    <span class="text-xs text-content-secondary">
                        {item.label}
                    </span>

                </div>

            {/each}

        </div>

        <p class="text-xs text-content-secondary">
            {#if metric === 'volume'}
                Legend measurements are short tons.
                State endpoint volumes include inbound and outbound
                freight and should not be summed as unique national
                freight movements.
            {:else}
                Strong imbalance: 15% or greater in magnitude.
                Near balance: −5% to +5%.
                Thresholds are visualization choices, not market standards.
            {/if}
        </p>

        {#if selected}

            <div class="border-t border-border-default pt-4">

                <h3 class="font-semibold mb-3">
                    {selected.state}
                </h3>

                <div class="grid gap-4 sm:grid-cols-2 xl:grid-cols-5">

                    <div>
                        <p class="text-xs text-content-secondary">
                            Total directional short tons
                        </p>
                        <p class="text-lg font-semibold tabular-nums">
                            {format(selected.directional_tons)}
                        </p>
                    </div>

                    <div>
                        <p class="text-xs text-content-secondary">
                            Outbound short tons
                        </p>
                        <p class="text-lg font-semibold tabular-nums">
                            {format(selected.outbound)}
                        </p>
                    </div>

                    <div>
                        <p class="text-xs text-content-secondary">
                            Inbound short tons
                        </p>
                        <p class="text-lg font-semibold tabular-nums">
                            {format(selected.inbound)}
                        </p>
                    </div>

                    <div>
                        <p class="text-xs text-content-secondary">
                            Net outbound short tons
                        </p>
                        <p class="text-lg font-semibold tabular-nums">
                            {format(selected.net_outbound_tons)}
                        </p>
                    </div>

                    <div>
                        <p class="text-xs text-content-secondary">
                            Imbalance index
                        </p>
                        <p class="text-lg font-semibold tabular-nums">
                            {percentage(selected.imbalance_index)}
                        </p>
                    </div>

                </div>

            </div>

        {:else if selectedCode}

            <p class="text-sm text-content-secondary">
                No structural freight observation is available
                for this geographic area.
            </p>

        {/if}

        <p class="text-xs text-content-secondary">
            Boundaries: US Census Bureau, 2024.
            Freight measurements: selected FAF analytical release.
        </p>

    </div>

</section>