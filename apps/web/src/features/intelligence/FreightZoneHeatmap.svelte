<script lang="ts">
    import { onMount } from 'svelte'

    import OlMap from 'ol/Map.js'
    import View from 'ol/View.js'
    import Feature from 'ol/Feature.js'
    import Point from 'ol/geom/Point.js'

    import TileLayer from 'ol/layer/Tile.js'
    import Heatmap from 'ol/layer/Heatmap.js'
    import VectorLayer from 'ol/layer/Vector.js'

    import OSM from 'ol/source/OSM.js'
    import VectorSource from 'ol/source/Vector.js'

    import Style from 'ol/style/Style.js'
    import CircleStyle from 'ol/style/Circle.js'
    import Fill from 'ol/style/Fill.js'
    import Stroke from 'ol/style/Stroke.js'

    import { fromLonLat, transformExtent } from 'ol/proj.js'

    import 'ol/ol.css'

    type Observation = Record<string, unknown>

    type Metric =
        | 'combined_tons'
        | 'outbound_tons'
        | 'inbound_tons'
        | 'within_zone_tons'

    type ZonePoint = {
        code: string
        name: string
        coordinates: [number, number]
    }

    type ZoneActivity = {
        code: string
        name: string
        combined_tons: number
        outbound_tons: number
        inbound_tons: number
        within_zone_tons: number
        observations: number
    }

    let {
        records
    }: {
        records: Observation[]
    } = $props()

    let target: HTMLDivElement

    let map: OlMap | undefined

    let loading = $state(true)
    let error = $state('')

    let selectedCommodity = $state('all')

    let metric = $state<Metric>('combined_tons')

    let selectedZoneCode = $state('')

    let hoveredZoneCode = $state('')

    let hoverX = $state(0)

    let hoverY = $state(0)

    let points = $state<ZonePoint[]>([])

    let showLocations = $state(true)

    const metricOptions: {
        id: Metric
        label: string
    }[] = [
        { id: 'combined_tons', label: 'Combined freight' },
        { id: 'outbound_tons', label: 'Outbound freight' },
        { id: 'inbound_tons', label: 'Inbound freight' },
        { id: 'within_zone_tons', label: 'Local freight' }
    ]

    const regions: Record<string, number[]> = {
        continental: [-125, 24, -66, 50],
        alaska: [-180, 49, -129, 73],
        hawaii: [-161, 18, -154, 23]
    }

    const heatSource = new VectorSource<Feature<Point>>({
        wrapX: false
    })

    const locationSource = new VectorSource<Feature<Point>>({
        wrapX: false
    })

    const heatLayer = new Heatmap({
        source: heatSource,
        weight: 'weight',
        radius: 44,
        blur: 22,
        opacity: 0.96,
        gradient: [
            '#283593',
            '#1976d2',
            '#00bcd4',
            '#4caf50',
            '#ffeb3b',
            '#ff9800',
            '#e53935'
        ]
    })

    const locationLayer = new VectorLayer({
        source: locationSource,
        style: new Style({
            image: new CircleStyle({
                radius: 3,
                fill: new Fill({
                    color: 'rgba(255,255,255,0.8)'
                }),
                stroke: new Stroke({
                    color: '#17283c',
                    width: 1
                })
            })
        })
    })

    const formatter = new Intl.NumberFormat('en-US', {
        maximumFractionDigits: 0
    })

    const compactFormatter = new Intl.NumberFormat('en-US', {
        notation: 'compact',
        maximumFractionDigits: 1
    })

    function number(value: unknown): number {
        return typeof value === 'number' &&
        Number.isFinite(value)
            ? value
            : 0
    }

    function format(value: number): string {
        return formatter.format(value)
    }

    let commodities = $derived.by(() => {
        const unique = new Map<string, string>()

        for (const record of records) {
            if (
                typeof record.commodity_code === 'string' &&
                typeof record.commodity_name === 'string'
            ) {
                unique.set(
                    record.commodity_code,
                    record.commodity_name
                )
            }
        }

        return [...unique.entries()]
            .map(([code, name]) => ({ code, name }))
            .sort(
                (a, b) => a.name.localeCompare(b.name)
            )
    })

    let zoneActivity = $derived.by(() => {
        const zones = new Map<string, ZoneActivity>()

        for (const record of records) {
            if (
                selectedCommodity !== 'all' &&
                record.commodity_code !== selectedCommodity
            ) {
                continue
            }

            if (typeof record.zone_code !== 'string') {
                continue
            }

            const code = record.zone_code

            let zone = zones.get(code)

            if (!zone) {
                zone = {
                    code,
                    name: String(record.zone_name),
                    combined_tons: 0,
                    outbound_tons: 0,
                    inbound_tons: 0,
                    within_zone_tons: 0,
                    observations: 0
                }

                zones.set(code, zone)
            }

            zone.combined_tons += number(
                record.combined_tons
            )

            zone.outbound_tons += number(
                record.outbound_tons
            )

            zone.inbound_tons += number(
                record.inbound_tons
            )

            zone.within_zone_tons += number(
                record.within_zone_tons
            )

            zone.observations++
        }

        return zones
    })

    let maximum = $derived(
        Math.max(
            0,
            ...Array.from(zoneActivity.values()).map(
                zone => zone[metric]
            )
        )
    )

    let selectedZone = $derived(
        zoneActivity.get(selectedZoneCode)
    )

    let activeCommodityLabel = $derived(
        selectedCommodity === 'all'
            ? 'All commodities'
            : commodities.find(
            commodity => commodity.code === selectedCommodity
        )?.name ?? 'Selected commodity'
    )

    let activeMetricLabel = $derived(
        metricOptions.find(
            option => option.id === metric
        )?.label ?? 'Freight activity'
    )

    let hoveredZone = $derived(
        zoneActivity.get(hoveredZoneCode)
    )

    let hoveredPoint = $derived(
        points.find(
            point => point.code === hoveredZoneCode
        )
    )

    let selectedTotal = $derived(
        Array.from(zoneActivity.values()).reduce(
            (total, zone) => total + zone[metric],
            0
        )
    )

    let selectedRank = $derived.by(() => {

        if (!selectedZone) return null

        const selectedValue = selectedZone[metric]

        return 1 + Array.from(
            zoneActivity.values()
        ).filter(
            zone => zone[metric] > selectedValue
        ).length
    })

    let selectedNetOutbound = $derived(
        selectedZone
            ? selectedZone.outbound_tons -
              selectedZone.inbound_tons
            : null
    )

    let selectedImbalance = $derived.by(() => {

        if (!selectedZone) return null

        const directional =
            selectedZone.outbound_tons +
            selectedZone.inbound_tons

        return directional > 0
            ? (
                (selectedZone.outbound_tons -
                    selectedZone.inbound_tons) /
                directional
            ) * 100
            : null
    })

    let selectedActivityShare = $derived(
        selectedZone && selectedTotal > 0
            ? selectedZone[metric] /
              selectedTotal * 100
            : null
    )

    let selectedLocalShare = $derived(
        selectedZone && selectedZone.combined_tons > 0
            ? selectedZone.within_zone_tons /
              selectedZone.combined_tons * 100
            : null
    )

    let leadingCommodities = $derived.by(() => {

        if (!selectedZoneCode) return []

        return records
            .filter(
                record =>
                    record.zone_code === selectedZoneCode
            )
            .map(record => ({
                code: String(record.commodity_code),
                name: String(record.commodity_name),
                value: number(record[metric])
            }))
            .filter(commodity => commodity.value > 0)
            .sort((a, b) => b.value - a.value)
            .slice(0, 8)
    })

    function percentage(value: number | null): string {

        return value === null
            ? '—'
            : `${value.toFixed(2)}%`
    }

    function clearHover() {

        hoveredZoneCode = ''

        if (target) {
            target.style.cursor = ''
        }
    }

    function focusRegion(region: string) {
        if (!map) return

        map.getView().fit(
            transformExtent(
                regions[region],
                'EPSG:4326',
                'EPSG:3857'
            ),
            {
                padding: [20, 20, 20, 20],
                duration: 350,
                maxZoom: 7
            }
        )
    }

    $effect(() => {
        const features: Feature<Point>[] = []

        for (const point of points) {
            const activity = zoneActivity.get(point.code)

            if (!activity) {
                continue
            }

            const value = activity[metric]

            if (maximum <= 0 || value <= 0) {
                continue
            }

            // Square-root scaling keeps smaller freight
            // markets visible alongside dominant markets.
            const weight = Math.sqrt(value / maximum)

            features.push(
                new Feature({
                    geometry: new Point(
                        fromLonLat(point.coordinates)
                    ),
                    zoneCode: point.code,
                    weight
                })
            )
        }

        heatSource.clear()
        heatSource.addFeatures(features)
    })

    $effect(() => {
        locationLayer.setVisible(showLocations)
    })

    onMount(() => {
        const controller = new AbortController()

        async function initialize() {
            try {
                const response = await fetch(
                    `${import.meta.env.BASE_URL}geography/faf5-zone-points.geojson`,
                    { signal: controller.signal }
                )

                if (!response.ok) {
                    throw new Error(
                        'Freight zone geography could not be loaded.'
                    )
                }

                const document = await response.json()

                if (controller.signal.aborted) return

                if (
                    document.type !== 'FeatureCollection' ||
                    !Array.isArray(document.features) ||
                    document.features.length !== 132
                ) {
                    throw new Error(
                        'Unexpected freight zone geographic coverage.'
                    )
                }

                const loadedPoints: ZonePoint[] = document.features.map(
                    (feature: {
                        properties: {
                            zone_code: string
                            zone_name: string
                        }
                        geometry: {
                            type: string
                            coordinates: [number, number]
                        }
                    }) => {
                        const [longitude, latitude] =
                            feature.geometry.coordinates

                        if (
                            feature.geometry.type !== 'Point' ||
                            !Number.isFinite(longitude) ||
                            !Number.isFinite(latitude) ||
                            longitude < -180 ||
                            longitude > 180 ||
                            latitude < -90 ||
                            latitude > 90
                        ) {
                            throw new Error(
                                'Invalid geographic zone coordinates.'
                            )
                        }

                        return {
                            code: feature.properties.zone_code,
                            name: feature.properties.zone_name,
                            coordinates: [longitude, latitude]
                        }
                    }
                )

                const codes = new Set(
                    loadedPoints.map(point => point.code)
                )

                if (
                    codes.size !== 132 ||
                    records.some(
                        record => !codes.has(String(record.zone_code))
                    )
                ) {
                    throw new Error(
                        'Freight observations do not match the geography.'
                    )
                }

                locationSource.addFeatures(
                    loadedPoints.map(point =>
                        new Feature({
                            geometry: new Point(
                                fromLonLat(point.coordinates)
                            ),
                            zoneCode: point.code
                        })
                    )
                )

                map = new OlMap({
                    target,
                    layers: [
                        new TileLayer({
                            source: new OSM()
                        }),
                        heatLayer,
                        locationLayer
                    ],
                    view: new View({
                        center: fromLonLat([-96, 38]),
                        zoom: 4,
                        minZoom: 2,
                        maxZoom: 9,
                        multiWorld: false
                    })
                })

                map.on('pointermove', event => {

                    if (event.dragging || !showLocations) {
                        clearHover()
                        return
                    }

                    const feature = map?.forEachFeatureAtPixel(
                        event.pixel,
                        item => item,
                        {
                            layerFilter: layer =>
                                layer === locationLayer,
                            hitTolerance: 10
                        }
                    )

                    if (!feature) {
                        clearHover()
                        return
                    }

                    hoveredZoneCode = String(
                        feature.get('zoneCode')
                    )

                    hoverX = Math.max(
                        8,
                        Math.min(
                            event.pixel[0] + 15,
                            target.clientWidth - 290
                        )
                    )

                    hoverY = Math.max(
                        8,
                        Math.min(
                            event.pixel[1] + 15,
                            target.clientHeight - 230
                        )
                    )

                    target.style.cursor = 'pointer'
                })

                map?.getViewport()?.addEventListener(
                    'pointerleave',
                    clearHover
                )

                map.on('singleclick', event => {

                    clearHover()
                    const feature = map?.forEachFeatureAtPixel(
                        event.pixel,
                        item => item,
                        {
                            layerFilter: layer =>
                                layer === locationLayer,
                            hitTolerance: 10
                        }
                    )

                    selectedZoneCode = feature
                        ? String(feature.get('zoneCode'))
                        : ''
                })

                points = loadedPoints

                map.updateSize()

                focusRegion('continental')

            } catch (cause) {

                if (controller.signal.aborted) return

                error = cause instanceof Error
                    ? cause.message
                    : 'Unable to initialize freight heat map.'

            } finally {

                if (!controller.signal.aborted) {
                    loading = false
                }
            }
        }

        void initialize()

        return () => {
            controller.abort()
            map?.getViewport()?.removeEventListener(
                'pointerleave',
                clearHover
            )

            map?.setTarget(undefined)
            map?.dispose()
            map = undefined
        }
    })
</script>

<section class="freight-workspace">

    <div class="map-toolbar">

        <label>
            <span>Commodity</span>

            <select
                    bind:value={selectedCommodity}
                    onchange={() => selectedZoneCode = ''}
            >
                <option value="all">All commodities</option>

                {#each commodities as commodity (commodity.code)}
                    <option value={commodity.code}>
                        {commodity.name}
                    </option>
                {/each}
            </select>
        </label>

        <label>
            <span>Freight activity</span>

            <select bind:value={metric}>
                {#each metricOptions as option}
                    <option value={option.id}>
                        {option.label}
                    </option>
                {/each}
            </select>
        </label>

        <div class="toolbar-actions">
            <button
                    type="button"
                    onclick={() => focusRegion('continental')}
            >
                Continental US
            </button>

            <button
                    type="button"
                    onclick={() => focusRegion('alaska')}
            >
                Alaska
            </button>

            <button
                    type="button"
                    onclick={() => focusRegion('hawaii')}
            >
                Hawaii
            </button>
        </div>

        <label class="location-toggle">
            <input
                    type="checkbox"
                    bind:checked={showLocations}
            />
            Zone locations
        </label>

    </div>

    <div class="map-container">

        <!-- svelte-ignore a11y_no_noninteractive_tabindex (OpenLayers requires a focusable target for keyboard navigation.) -->
        <div
                class="map"
                bind:this={target}
                role="application"
                aria-label="Geographic freight heat map"
                tabindex="0"
        ></div>

        {#if loading}
            <div class="map-message" role="status">
                Loading geographic intelligence…
            </div>
        {/if}

        {#if error}
            <div class="map-message" role="alert">
                {error}
            </div>
        {/if}

        <div class="map-context">

            <strong>{activeCommodityLabel}</strong>

            <span>{activeMetricLabel}</span>

            <small>FAF5 · 2024 estimates</small>

        </div>

        <div class="map-legend">

            <strong>Relative freight intensity</strong>

            <div class="gradient"></div>

            <div class="legend-labels">
                <span>Lower</span>
                <span>Higher</span>
            </div>

            <small>
                Largest zone:
                {compactFormatter.format(maximum)} short tons
            </small>

            <small>
                Relative square-root scaling
            </small>

        </div>

        {#if hoveredZoneCode && hoveredPoint && showLocations}

            <div
                class="zone-tooltip"
                role="tooltip"
                style={`left:${hoverX}px;top:${hoverY}px`}
            >

                <strong>{hoveredPoint.name}</strong>

                <small>{activeCommodityLabel}</small>

                <small>{activeMetricLabel}</small>

                {#if hoveredZone}

                    <div class="tooltip-measurement">
                        {format(hoveredZone[metric])}
                    </div>

                    <small>Estimated short tons</small>

                    <div class="tooltip-breakdown">

                        <span>Inbound</span>
                        <strong>
                            {format(hoveredZone.inbound_tons)}
                        </strong>

                        <span>Outbound</span>
                        <strong>
                            {format(hoveredZone.outbound_tons)}
                        </strong>

                        <span>Local</span>
                        <strong>
                            {format(hoveredZone.within_zone_tons)}
                        </strong>

                        <span>Combined</span>
                        <strong>
                            {format(hoveredZone.combined_tons)}
                        </strong>

                    </div>

                {:else}

                    <small>
                        No published observation for this selection.
                    </small>

                {/if}

                <small>Click zone for additional intelligence</small>

            </div>

        {/if}

        {#if selectedZoneCode}

            <aside class="zone-inspector">

                <div class="inspector-header">

                    <strong>
                        {selectedZone?.name
                        ?? points.find(
                            point => point.code === selectedZoneCode
                        )?.name
                        ?? 'Freight zone'}
                    </strong>

                    <button
                            type="button"
                            aria-label="Close zone details"
                            onclick={() => selectedZoneCode = ''}
                    >
                        ×
                    </button>

                </div>

                {#if selectedZone}

                    <div class="inspector-context">

                        <small>{activeCommodityLabel}</small>

                        <small>{activeMetricLabel}</small>

                        <div class="inspector-measurement">
                            {format(selectedZone[metric])}
                        </div>

                        <small>Estimated short tons · 2024</small>

                    </div>

                    <dl>

                        <dt>Inbound short tons</dt>
                        <dd>{format(selectedZone.inbound_tons)}</dd>

                        <dt>Outbound short tons</dt>
                        <dd>{format(selectedZone.outbound_tons)}</dd>

                        <dt>Local short tons</dt>
                        <dd>{format(selectedZone.within_zone_tons)}</dd>

                        <dt>Combined activity</dt>
                        <dd>{format(selectedZone.combined_tons)}</dd>

                        <dt>Net outbound short tons</dt>
                        <dd>
                            {selectedNetOutbound === null
                                ? '—'
                                : format(selectedNetOutbound)}
                        </dd>

                        <dt>Directional imbalance</dt>
                        <dd>{percentage(selectedImbalance)}</dd>

                        <dt>Local activity share</dt>
                        <dd>{percentage(selectedLocalShare)}</dd>

                        <dt>Share of selected zone activity</dt>
                        <dd>{percentage(selectedActivityShare)}</dd>

                        <dt>Freight zone rank</dt>
                        <dd>
                            {selectedRank ?? '—'}
                            of {zoneActivity.size}
                        </dd>

                    </dl>

                    <div class="inspector-commodities">

                        <h3>Leading zone commodities</h3>

                        <small>
                            Ranked by {activeMetricLabel.toLowerCase()}
                            across all commodities.
                        </small>

                        {#each leadingCommodities as commodity (commodity.code)}

                            <button
                                type="button"
                                class="commodity-detail"
                                class:commodity-selected={
                                    selectedCommodity === commodity.code
                                }
                                onclick={() => {
                                    selectedCommodity = commodity.code
                                }}
                            >

                                <span class="commodity-detail-heading">
                                    <span>{commodity.name}</span>

                                    <strong>
                                        {compactFormatter.format(
                                            commodity.value
                                        )}
                                    </strong>
                                </span>

                                <span class="commodity-track">

                                    <span
                                        class="commodity-fill"
                                        style={`width:${
                                            leadingCommodities[0].value > 0
                                                ? commodity.value /
                                                  leadingCommodities[0].value * 100
                                                : 0
                                        }%`}
                                    ></span>

                                </span>

                            </button>

                        {/each}

                        <small>
                            Combined activity counts interzone freight
                            at both endpoints, not unique national
                            shipment weight.
                        </small>

                    </div>

                {:else}

                    <p>
                        No published observation for this selection.
                    </p>

                {/if}

            </aside>

        {/if}

    </div>

    <p class="source-note">
        Source: FAF5.7.1 domestic truck freight estimates.
        Heat is calculated from weighted freight-zone representative
        points and does not establish street-level freight density or
        live load availability.
    </p>

</section>

<style>
    .freight-workspace {
        display: flex;
        flex-direction: column;
        gap: 0.75rem;
        min-width: 0;
    }

    .map-toolbar {
        display: flex;
        flex-wrap: wrap;
        align-items: end;
        gap: 0.75rem;
    }

    .map-toolbar label {
        display: flex;
        flex-direction: column;
        gap: 0.35rem;
        font-size: 0.75rem;
        color: #94a3b8;
    }

    .map-toolbar select {
        min-width: 185px;
        max-width: 300px;
        padding: 0.65rem;
        color: #e2e8f0;
        color-scheme: dark;
        background: #0d1e30;
        border: 1px solid #304357;
        border-radius: 0.375rem;
        font-size: 0.8rem;
    }

    option {
        color: #e2e8f0;
        background: #0d1e30;
    }

    button {
        cursor: pointer;
        background: #14283c;
        color: #e2e8f0;
        border: 1px solid #304357;
        border-radius: 0.375rem;
        padding: 0.65rem;
        font-size: 0.75rem;
    }

    button:hover {
        background: #23425c;
    }

    .toolbar-actions {
        display: flex;
        flex-wrap: wrap;
        gap: 0.35rem;
    }

    .map-toolbar .location-toggle {
        flex-direction: row;
        align-items: center;
        padding: 0.65rem 0;
        margin-left: auto;
    }

    .map-container {
        position: relative;
        border: 1px solid #304357;
        border-radius: 0.5rem;
        overflow: hidden;
        isolation: isolate;
    }

    .map {
        width: 100%;
        height: clamp(500px, 75vh, 1000px);
        background: #dce5ea;
    }

    .map-context,
    .map-legend,
    .zone-inspector,
    .map-message {
        position: absolute;
        z-index: 5;
        padding: 0.9rem;
        border: 1px solid #40536a;
        border-radius: 0.45rem;
        background: rgba(13, 30, 48, 0.95);
        color: #e2e8f0;
    }

    .map-context {
        top: 0.75rem;
        right: 0.75rem;
        display: flex;
        flex-direction: column;
        gap: 0.25rem;
        pointer-events: none;
    }

    .map-context span {
        font-size: 0.8rem;
    }

    small {
        color: #a8b8c9;
        font-size: 0.7rem;
    }

    .map-legend {
        left: 0.75rem;
        bottom: 1.75rem;
        width: 220px;
        display: flex;
        flex-direction: column;
        gap: 0.4rem;
        font-size: 0.75rem;
    }

    .gradient {
        height: 12px;
        border-radius: 3px;
        background: linear-gradient(
                to right,
                #283593,
                #1976d2,
                #00bcd4,
                #4caf50,
                #ffeb3b,
                #ff9800,
                #e53935
        );
    }

    .legend-labels {
        display: flex;
        justify-content: space-between;
    }

    .zone-inspector {
        top: 6.5rem;
        right: 0.75rem;
        width: min(280px, calc(100% - 2rem));
        font-size: 0.8rem;
    }

    .inspector-header {
        display: flex;
        justify-content: space-between;
        align-items: start;
        gap: 0.5rem;
    }

    .inspector-header button {
        padding: 0.15rem 0.5rem;
        font-size: 1rem;
    }

    dl {
        margin-top: 1rem;
    }

    dt {
        color: #94a3b8;
        font-size: 0.75rem;
    }

    dd {
        font-weight: 600;
        font-size: 1rem;
        margin: 0.25rem 0 0.75rem;
    }

    .map-message {
        top: 45%;
        left: 50%;
        transform: translate(-50%, -50%);
    }

    .source-note {
        font-size: 0.75rem;
        color: #94a3b8;
        line-height: 1.5;
    }

    .zone-tooltip {
        position: absolute;
        z-index: 10;
        pointer-events: none;
        width: min(270px, calc(100% - 1rem));
        padding: 0.85rem;
        border: 1px solid #526b83;
        border-radius: 0.5rem;
        background: rgba(8, 20, 34, 0.98);
        color: #e2e8f0;
        box-shadow: 0 8px 24px rgba(0, 0, 0, 0.35);
        display: flex;
        flex-direction: column;
        gap: 0.25rem;
        font-size: 0.75rem;
    }

    .tooltip-measurement {
        color: #7dd3fc;
        font-size: 1.25rem;
        font-weight: 700;
        font-variant-numeric: tabular-nums;
    }

    .tooltip-breakdown {
        display: grid;
        grid-template-columns: 1fr auto;
        gap: 0.35rem 0.75rem;
        margin: 0.5rem 0;
        padding-top: 0.5rem;
        border-top: 1px solid #304357;
    }

    .zone-inspector {
        width: min(330px, calc(100% - 2rem));
        max-height: calc(100% - 8rem);
        overflow-y: auto;
        scrollbar-color: #40536a #0d1e30;
    }

    .inspector-context {
        display: flex;
        flex-direction: column;
        gap: 0.35rem;
        margin-top: 1rem;
    }

    .inspector-measurement {
        color: #7dd3fc;
        font-size: 1.5rem;
        font-weight: 700;
        font-variant-numeric: tabular-nums;
    }

    .inspector-commodities {
        display: flex;
        flex-direction: column;
        gap: 0.5rem;
        border-top: 1px solid #304357;
        padding-top: 1rem;
    }

    .inspector-commodities h3 {
        font-weight: 600;
        font-size: 0.85rem;
    }

    .commodity-detail {
        display: flex;
        flex-direction: column;
        gap: 0.45rem;
        width: 100%;
        text-align: left;
    }

    .commodity-detail-heading {
        display: flex;
        justify-content: space-between;
        align-items: start;
        gap: 0.5rem;
    }

    .commodity-track {
        height: 6px;
        background: #24394d;
        border-radius: 2px;
        overflow: hidden;
    }

    .commodity-fill {
        display: block;
        height: 100%;
        background: #38a6e8;
        border-radius: 2px;
    }

    .commodity-detail.commodity-selected {
        border-color: #38bdf8;
        background: #164d70;
    }

    @media (max-width: 640px) {
        .map-legend {
            width: 175px;
        }

        .map-toolbar select {
            min-width: 140px;
        }
    }
</style>