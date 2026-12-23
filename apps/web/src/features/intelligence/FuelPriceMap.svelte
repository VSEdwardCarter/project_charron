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

    import type {
        FuelType,
        StateFuelPrice,
        StateFuelBasis
    } from '../../lib/api/fuelIntelligence'

    import 'ol/ol.css'

    let {
        records,
        fuel,
        onInspectSource
    }: {
        records: StateFuelPrice[]
        fuel: FuelType
        onInspectSource: (sourceSeriesId: string) => void
    } = $props()

    type Region =
        | 'continental'
        | 'alaska'
        | 'hawaii'

    type Horizon =
        | 'actual'
        | '1'
        | '4'
        | '12'
        | '26'

    interface MapMeasurement {

        basis: StateFuelBasis

        price: number | null

        date: string | null

        sourceName: string | null

        sourceSeriesId: string | null

        averageError: number | null

        unavailableReason: string | null
    }

    interface StateOption {

        code: string

        name: string
    }

    const regions: Record<Region, number[]> = {

        continental: [-125, 24, -66, 50],

        alaska: [-180, 49, -129, 73],

        hawaii: [-161, 18, -154, 23]
    }

    const regionOptions: {
        value: Region
        label: string
    }[] = [

        {
            value: 'continental',
            label: 'Continental US'
        },

        {
            value: 'alaska',
            label: 'Alaska'
        },

        {
            value: 'hawaii',
            label: 'Hawaii'
        }
    ]

    const horizons: {
        value: Horizon
        label: string
    }[] = [

        {
            value: 'actual',
            label: 'Latest published price'
        },

        {
            value: '1',
            label: '1-week estimate'
        },

        {
            value: '4',
            label: '4-week estimate'
        },

        {
            value: '12',
            label: '12-week estimate'
        },

        {
            value: '26',
            label: '26-week estimate'
        }
    ]

    const priceLegend = [

        {
            color: '#69b9c6',
            label: 'Below $3'
        },

        {
            color: '#3389b8',
            label: '$3 to below $4'
        },

        {
            color: '#c2a350',
            label: '$4 to below $5'
        },

        {
            color: '#e78342',
            label: '$5 to below $6'
        },

        {
            color: '#c34c43',
            label: '$6 or more'
        },

        {
            color: '#374151',
            label: 'Unavailable'
        }
    ]

    let target: HTMLDivElement

    let map: Map | undefined

    let layer: VectorLayer | undefined

    let loading = $state(true)

    let error = $state('')

    let selectedRegion = $state<Region>(
        'continental'
    )

    let selectedHorizon = $state<Horizon>('actual')

    let selectedCode = $state('')

    let stateOptions = $state<StateOption[]>([])

    let stateRecords = $derived(
        Object.fromEntries(
            records
                .filter(record => record.fuel_type === fuel)
                .map(record => [
                    record.state_code,
                    measurement(record, selectedHorizon)
                ])
        )
    )

    let selected = $derived(
        stateRecords[selectedCode] ?? null
    )

    let selectedName = $derived(
        stateOptions.find(
            state => state.code === selectedCode
        )?.name ?? selectedCode
    )

    let availableCount = $derived(
        Object.values(stateRecords)
            .filter(record => record.price !== null)
            .length
    )

    function measurement(
        record: StateFuelPrice,
        horizon: Horizon
    ): MapMeasurement {

        if (horizon === 'actual') {

            const observation = record.observation

            return {

                basis: observation.basis,

                price:
                observation.price_usd_per_gallon,

                date:
                observation.observation_date,

                sourceName:
                observation.source_area_name,

                sourceSeriesId:
                observation.source_series_id,

                averageError: null,

                unavailableReason:
                observation.unavailable_reason
            }
        }

        const forecast = record.forecasts.find(
            item =>
                item.horizon_weeks === Number(horizon)
        )

        return {

            basis:
                forecast?.basis ?? 'UNAVAILABLE',

            price:
                forecast?.forecast
                    ?.forecast_usd_per_gallon ?? null,

            date:
                forecast?.target_date ?? null,

            sourceName:
                forecast?.source_area_name ?? null,

            sourceSeriesId:
                forecast?.source_series_id ?? null,

            averageError:
                forecast?.forecast
                    ?.historical_mae_usd_per_gallon ?? null,

            unavailableReason:
                forecast?.unavailable_reason ?? null
        }
    }

    function priceColor(
        value: number | null | undefined
    ): string {

        if (
            value === null ||
            value === undefined ||
            !Number.isFinite(value) ||
            value <= 0
        ) {

            return '#374151'
        }

        if (value < 3) return '#69b9c6'

        if (value < 4) return '#3389b8'

        if (value < 5) return '#c2a350'

        if (value < 6) return '#e78342'

        return '#c34c43'
    }

    function formatPrice(
        value: number | null
    ): string {

        return value === null
            ? 'Unavailable'
            : `$${value.toFixed(3)}`
    }

    function basisLabel(
        basis: StateFuelBasis
    ): string {

        switch (basis) {

            case 'STATE_AVERAGE':
                return 'State Average'

            case 'REGIONAL_ESTIMATE':
                return 'Regional Estimate'

            default:
                return 'Unavailable'
        }
    }

    function unavailableMessage(
        reason: string | null
    ): string {

        if (reason === 'OUTSIDE_SURVEY_COVERAGE') {

            return 'This state is not covered by the EIA weekly diesel price survey.'
        }

        return 'No applicable price is available for the selected reporting period.'
    }

    function focusRegion(region: Region): void {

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
                duration: 300,
                maxZoom: 7
            }
        )
    }

    function selectState(code: string): void {

        selectedCode = code

        if (!code) return

        const region: Region =
            code === 'AK'
                ? 'alaska'
                : code === 'HI'
                    ? 'hawaii'
                    : 'continental'

        if (selectedRegion !== region) {

            focusRegion(region)
        }
    }

    function inspectSource(): void {

        if (selected?.sourceSeriesId) {

            onInspectSource(selected.sourceSeriesId)
        }
    }

    $effect(() => {

        void stateRecords
        void selectedCode

        layer?.changed()
    })

    onMount(() => {

        const controller = new AbortController()

        async function initialize() {

            try {

                const response = await fetch(
                    `${import.meta.env.BASE_URL}geography/us-states-2024.geojson`,
                    {
                        signal: controller.signal
                    }
                )

                if (!response.ok) {

                    throw new Error(
                        'State geographic reference is unavailable.'
                    )
                }

                const geography = await response.json()

                if (controller.signal.aborted) return

                const features =
                    new GeoJSON().readFeatures(
                        geography,
                        {
                            dataProjection: 'EPSG:4326',
                            featureProjection: 'EPSG:3857'
                        }
                    )

                stateOptions = features.map(
                    feature => ({

                        code: String(
                            feature.get('STUSAB')
                        ),

                        name: String(
                            feature.get('NAME')
                        )
                    })
                ).sort(
                    (a, b) =>
                        a.name.localeCompare(b.name)
                )

                if (
                    stateOptions.length !== 51 ||
                    new Set(
                        stateOptions.map(state => state.code)
                    ).size !== 51 ||
                    stateOptions.some(
                        state => !stateRecords[state.code]
                    )
                ) {

                    throw new Error(
                        'State geography coverage does not match fuel intelligence.'
                    )
                }

                const source = new VectorSource({

                    features,

                    wrapX: true
                })

                layer = new VectorLayer({

                    source,

                    style: feature => {

                        const code = String(
                            feature.get('STUSAB')
                        )

                        const record = stateRecords[code]

                        const selectedState =
                            code === selectedCode

                        return new Style({

                            fill: new Fill({

                                color: priceColor(
                                    record?.price
                                )
                            }),

                            stroke: new Stroke({

                                color:
                                    selectedState
                                        ? '#ffffff'
                                        : record?.basis ===
                                        'STATE_AVERAGE'
                                            ? '#e2e8f0'
                                            : '#17283c',

                                width:
                                    selectedState
                                        ? 3
                                        : record?.basis ===
                                        'STATE_AVERAGE'
                                            ? 2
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

                    const feature =
                        map?.forEachFeatureAtPixel(
                            event.pixel,
                            item => item
                        )

                    selectState(
                        feature
                            ? String(feature.get('STUSAB'))
                            : ''
                    )
                })

                focusRegion('continental')

            } catch (cause) {

                if (controller.signal.aborted) return

                error =
                    cause instanceof Error
                        ? cause.message
                        : 'Unable to initialize fuel price map.'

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

            layer = undefined
        }
    })

</script>

<section class="rounded-xl border border-border-default overflow-hidden">

    <div class="p-4 space-y-4">

        <div class="flex flex-wrap justify-between gap-3">

            <div>

                <h2 class="text-base font-semibold">
                    Nationwide fuel prices
                </h2>

                <p class="text-xs text-content-secondary mt-1">
                    {fuel === 'diesel'
                        ? 'Diesel'
                        : 'Regular gasoline'}
                    · USD per gallon
                </p>

            </div>

            <p class="text-xs text-content-secondary">
                {availableCount} of {Object.keys(stateRecords).length}
                jurisdictions with available prices
            </p>

        </div>

        <div class="grid gap-3 md:grid-cols-2">

            <label class="space-y-1">

                <span class="text-xs text-content-secondary">
                    Map price period
                </span>

                <select
                        bind:value={selectedHorizon}
                        class="w-full rounded-lg border border-border-default px-3 py-2 text-sm"
                >

                    {#each horizons as horizon}

                        <option value={horizon.value}>
                            {horizon.label}
                        </option>

                    {/each}

                </select>

            </label>

            <label class="space-y-1">

                <span class="text-xs text-content-secondary">
                    Select state
                </span>

                <select
                        value={selectedCode}
                        onchange={event =>
                        selectState(event.currentTarget.value)}
                        class="w-full rounded-lg border border-border-default px-3 py-2 text-sm"
                >

                    <option value="">
                        Select a state
                    </option>

                    {#each stateOptions as state (state.code)}

                        <option value={state.code}>
                            {state.name}
                        </option>

                    {/each}

                </select>

            </label>

        </div>

        <div class="flex flex-wrap gap-2"
             role="group"
             aria-label="Map geographic region">

            {#each regionOptions as region}

                <button
                        type="button"
                        aria-pressed={selectedRegion === region.value}
                        onclick={() => focusRegion(region.value)}
                        class={`rounded-lg border px-3 py-2 text-xs ${
                        selectedRegion === region.value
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

        <p role="status"
           class="px-4 pb-3 text-sm text-content-secondary">

            Loading state geographic reference…

        </p>

    {/if}

    {#if error}

        <p role="alert"
           class="p-4 text-sm text-amber-300">

            {error}

        </p>

    {/if}

    <div
            bind:this={target}
            class="w-full bg-[#091829]"
            style="height: clamp(400px, 58vh, 700px);"
    ></div>

    <div class="p-4 space-y-4">

        <div class="flex flex-wrap gap-x-5 gap-y-2">

            {#each priceLegend as item}

                <div class="flex items-center gap-2">

                    <span
                            class="h-3 w-3 rounded-sm"
                            style={`background: ${item.color}`}
                    ></span>

                    <span class="text-xs text-content-secondary">
                        {item.label}
                    </span>

                </div>

            {/each}

        </div>

        <p class="text-xs text-content-secondary">

            Highlighted state boundaries indicate directly
            published state averages. Other available prices
            use applicable regional estimates.

        </p>

        {#if selected}

            <div class="border-t border-border-default pt-4 space-y-4">

                <div class="flex flex-wrap items-start justify-between gap-3">

                    <div>

                        <h3 class="font-semibold">
                            {selectedName}
                        </h3>

                        <p class="text-xs text-content-secondary mt-1">
                            {basisLabel(selected.basis)}
                        </p>

                    </div>

                    {#if selected.sourceSeriesId}

                        <button
                                type="button"
                                onclick={inspectSource}
                                class="rounded-lg border border-border-strong px-3 py-2 text-xs hover:bg-surface-hover"
                        >

                            View source price history

                        </button>

                    {/if}

                </div>

                {#if selected.price !== null}

                    <div class="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">

                        <div>

                            <p class="text-xs text-content-secondary">
                                {selectedHorizon === 'actual'
                                    ? 'Published price / gallon'
                                    : 'Estimated price / gallon'}
                            </p>

                            <p class="text-xl font-semibold tabular-nums">
                                {formatPrice(selected.price)}
                            </p>

                        </div>

                        <div>

                            <p class="text-xs text-content-secondary">
                                Reporting area
                            </p>

                            <p class="text-sm font-medium">
                                {selected.sourceName ?? '—'}
                            </p>

                        </div>

                        <div>

                            <p class="text-xs text-content-secondary">
                                {selectedHorizon === 'actual'
                                    ? 'Observation date'
                                    : 'Target date'}
                            </p>

                            <p class="text-sm font-medium">
                                {selected.date ?? '—'}
                            </p>

                        </div>

                        {#if selectedHorizon !== 'actual'}

                            <div>

                                <p class="text-xs text-content-secondary">
                                    Average forecast error / gallon
                                </p>

                                <p class="text-sm font-medium tabular-nums">
                                    {formatPrice(selected.averageError)}
                                </p>

                            </div>

                        {/if}

                    </div>

                    {#if selected.basis === 'REGIONAL_ESTIMATE'}

                        <p class="text-xs text-content-secondary">

                            This price represents the applicable EIA
                            reporting region, not an independently
                            measured state average.

                        </p>

                    {/if}

                {:else}

                    <p class="text-sm text-amber-300">

                        {unavailableMessage(
                            selected.unavailableReason
                        )}

                    </p>

                {/if}

            </div>

        {:else}

            <p class="text-sm text-content-secondary">

                Select a state on the map or from the state list
                to inspect its fuel price.

            </p>

        {/if}

        <p class="text-xs text-content-secondary">

            Boundaries: US Census Bureau, 2024.
            Fuel prices: U.S. Energy Information Administration.
            Forecasts are transportation planning estimates.

        </p>

    </div>

</section>