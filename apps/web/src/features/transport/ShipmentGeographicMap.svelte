<script lang="ts">

    import { onMount } from 'svelte'

    import 'ol/ol.css'

    import OlMap from 'ol/Map.js'
    import View from 'ol/View.js'
    import Feature from 'ol/Feature.js'

    import TileLayer from 'ol/layer/Tile.js'
    import VectorLayer from 'ol/layer/Vector.js'

    import OSM from 'ol/source/OSM.js'
    import VectorSource from 'ol/source/Vector.js'

    import type Geometry from 'ol/geom/Geometry.js'
    import Point from 'ol/geom/Point.js'
    import LineString from 'ol/geom/LineString.js'

    import Style from 'ol/style/Style.js'
    import Fill from 'ol/style/Fill.js'
    import Stroke from 'ol/style/Stroke.js'
    import CircleStyle from 'ol/style/Circle.js'
    import TextStyle from 'ol/style/Text.js'

    import { fromLonLat } from 'ol/proj.js'

    import type {
        ShipmentGeographicSnapshot,
        ShipmentGeographicEndpoint,
        ShipmentGeographicSequence
    } from '../../lib/api/shipmentGeographicDiscovery'

    interface Props {

        reference: ShipmentGeographicSnapshot

        candidate: ShipmentGeographicSnapshot

        sequence: ShipmentGeographicSequence
    }

    let {

        reference,

        candidate,

        sequence

    }: Props = $props()

    // ========================================================
    // Transportation stop definitions
    // ========================================================

    type StopKey =
        | 'FIRST_PICKUP'
        | 'FIRST_DELIVERY'
        | 'SECOND_PICKUP'
        | 'SECOND_DELIVERY'

    interface TransportationStop {

        number: number

        shipmentReference: string

        shipmentRole: 'REFERENCE' | 'CANDIDATE'

        action: 'Pickup' | 'Delivery'

        endpoint: ShipmentGeographicEndpoint
    }

    interface ProjectedStop extends TransportationStop {

        coordinate: number[]
    }

    const sequenceOrders: Record<
        ShipmentGeographicSequence,
        StopKey[]
    > = {

        FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY: [
            'FIRST_PICKUP',
            'SECOND_PICKUP',
            'FIRST_DELIVERY',
            'SECOND_DELIVERY'
        ],

        FIRST_PICKUP_SECOND_PICKUP_SECOND_DELIVERY_FIRST_DELIVERY: [
            'FIRST_PICKUP',
            'SECOND_PICKUP',
            'SECOND_DELIVERY',
            'FIRST_DELIVERY'
        ],

        SECOND_PICKUP_FIRST_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY: [
            'SECOND_PICKUP',
            'FIRST_PICKUP',
            'FIRST_DELIVERY',
            'SECOND_DELIVERY'
        ],

        SECOND_PICKUP_FIRST_PICKUP_SECOND_DELIVERY_FIRST_DELIVERY: [
            'SECOND_PICKUP',
            'FIRST_PICKUP',
            'SECOND_DELIVERY',
            'FIRST_DELIVERY'
        ],

        FIRST_PICKUP_FIRST_DELIVERY_SECOND_PICKUP_SECOND_DELIVERY: [
            'FIRST_PICKUP',
            'FIRST_DELIVERY',
            'SECOND_PICKUP',
            'SECOND_DELIVERY'
        ],

        SECOND_PICKUP_SECOND_DELIVERY_FIRST_PICKUP_FIRST_DELIVERY: [
            'SECOND_PICKUP',
            'SECOND_DELIVERY',
            'FIRST_PICKUP',
            'FIRST_DELIVERY'
        ]
    }

    function resolveStops(

        first: ShipmentGeographicSnapshot,

        second: ShipmentGeographicSnapshot,

        order: ShipmentGeographicSequence

    ): TransportationStop[] {

        return sequenceOrders[order].map((key, index) => {

            const isReference = key.startsWith('FIRST')

            const pickup = key.endsWith('PICKUP')

            const shipment = isReference ? first : second

            return {

                number: index + 1,

                shipmentReference: shipment.reference,

                shipmentRole: isReference
                    ? 'REFERENCE'
                    : 'CANDIDATE',

                action: pickup
                    ? 'Pickup'
                    : 'Delivery',

                endpoint: pickup
                    ? shipment.origin
                    : shipment.destination
            }
        })
    }

    let stops = $derived(
        resolveStops(reference, candidate, sequence)
    )

    // ========================================================
    // Map state
    // ========================================================

    let mapTarget: HTMLDivElement

    let mapInstance: OlMap | undefined

    let vectorSource:
        VectorSource<Feature<Geometry>> | undefined

    let basemapLayer:
        TileLayer<OSM> | undefined

    let showBasemap = $state(false)

    const colors = {

        reference: '#2563eb',

        candidate: '#d97706',

        shared: '#7c3aed',

        connection: '#334155'
    }

    // ========================================================
    // Geographic projection
    // ========================================================

    function projectStops(

        orderedStops: TransportationStop[]

    ): ProjectedStop[] {

        let previousLongitude: number | undefined

        return orderedStops.map(stop => {

            let longitude = stop.endpoint.longitude

            // Preserve geographic continuity across the
            // international date line.

            if (previousLongitude !== undefined) {

                while (longitude - previousLongitude > 180) {

                    longitude -= 360
                }

                while (longitude - previousLongitude < -180) {

                    longitude += 360
                }
            }

            previousLongitude = longitude

            const latitude = Math.max(

                -85.05112878,

                Math.min(
                    85.05112878,
                    stop.endpoint.latitude
                )
            )

            return {

                ...stop,

                coordinate: fromLonLat([
                    longitude,
                    latitude
                ])
            }
        })
    }

    // ========================================================
    // Geographic sequence features
    // ========================================================

    function createSource(

        orderedStops: TransportationStop[]

    ): VectorSource<Feature<Geometry>> {

        const projected = projectStops(orderedStops)

        const features: Feature<Geometry>[] = []

        const connection = new Feature<Geometry>({

            geometry: new LineString(

                projected.map(
                    stop => stop.coordinate
                )
            )
        })

        connection.setStyle(

            new Style({

                stroke: new Stroke({

                    color: colors.connection,

                    width: 3,

                    lineDash: [8, 6]
                }),

                zIndex: 1
            })
        )

        features.push(connection)

        // Multiple actions can occur at the same location.
        // Combine their stop numbers into a single marker.

        const grouped = new Map<string, ProjectedStop[]>()

        for (const stop of projected) {

            const key = stop.coordinate.join(',')

            const existing = grouped.get(key)

            if (existing) {

                existing.push(stop)

            } else {

                grouped.set(key, [stop])
            }
        }

        for (const group of grouped.values()) {

            const firstStop = group[0]!

            const hasReference = group.some(

                stop => stop.shipmentRole === 'REFERENCE'
            )

            const hasCandidate = group.some(

                stop => stop.shipmentRole === 'CANDIDATE'
            )

            const color = hasReference && hasCandidate

                ? colors.shared

                : hasReference

                    ? colors.reference

                    : colors.candidate

            const label = group.map(

                stop => stop.number

            ).join('/')

            const marker = new Feature<Geometry>({

                geometry: new Point(
                    firstStop.coordinate
                ),

                stopNumbers: label
            })

            marker.setStyle(

                new Style({

                    image: new CircleStyle({

                        radius: group.length === 1
                            ? 13
                            : Math.max(19, label.length * 3.5),

                        fill: new Fill({
                            color
                        }),

                        stroke: new Stroke({

                            color: '#ffffff',

                            width: 2
                        })
                    }),

                    text: new TextStyle({

                        text: label,

                        font: 'bold 12px sans-serif',

                        fill: new Fill({
                            color: '#ffffff'
                        })
                    }),

                    zIndex: 10
                })
            )

            features.push(marker)
        }

        return new VectorSource({

            features,

            wrapX: false
        })
    }

    // ========================================================
    // Viewport controls
    // ========================================================

    function fitSequence(): void {

        const extent = vectorSource?.getExtent()

        if (!mapInstance || !extent) {

            return
        }

        mapInstance.updateSize()

        mapInstance.getView().fit(

            extent,

            {
                padding: [50, 50, 50, 50],

                maxZoom: 13,

                duration: 250
            }
        )
    }

    function toggleBasemap(): void {

        showBasemap = !showBasemap

        basemapLayer?.setVisible(showBasemap)
    }

    // ========================================================
    // Map lifecycle
    // ========================================================

    onMount(() => {

        const source = createSource(stops)

        const basemap = new TileLayer({

            source: new OSM(),

            visible: false
        })

        const map = new OlMap({

            target: mapTarget,

            layers: [

                basemap,

                new VectorLayer({
                    source
                })
            ],

            view: new View({

                center: fromLonLat([-98.5, 39.5]),

                zoom: 4,

                minZoom: 1,

                maxZoom: 19,

                multiWorld: true
            })
        })

        mapInstance = map

        vectorSource = source

        basemapLayer = basemap

        fitSequence()

        const resizeObserver = new ResizeObserver(() => {

            map.updateSize()
        })

        resizeObserver.observe(mapTarget)

        return () => {

            resizeObserver.disconnect()

            map.setTarget(undefined)

            map.dispose()

            mapInstance = undefined

            vectorSource = undefined

            basemapLayer = undefined
        }
    })

</script>

<section class="space-y-4">

    <div class="flex flex-wrap items-center justify-between gap-3">

        <h4 class="font-medium text-white">
            Transportation sequence map
        </h4>

        <div class="flex flex-wrap gap-2">

            <button
                    type="button"
                    onclick={fitSequence}
                    class="rounded-lg border border-border-strong
                       px-3 py-2 text-xs hover:bg-surface-hover"
            >
                Fit sequence
            </button>

            <button
                    type="button"
                    onclick={toggleBasemap}
                    aria-pressed={showBasemap}
                    class="rounded-lg border border-border-strong
                       px-3 py-2 text-xs hover:bg-surface-hover"
            >

                {showBasemap
                    ? 'Hide street basemap'
                    : 'Show street basemap'}

            </button>

        </div>

    </div>

    <!-- svelte-ignore a11y_no_noninteractive_tabindex (OpenLayers keyboard navigation requires a focusable map target) -->
    <div
            bind:this={mapTarget}
            tabindex="0"
            role="region"
            aria-label="Geographic transportation sequence map"
            class="sequence-map overflow-hidden rounded-xl
               border border-border-default"
    ></div>

    <div class="flex flex-wrap gap-4 text-xs text-content-secondary">

        <div class="flex items-center gap-2">

            <span
                    class="h-3 w-3 rounded-full border border-white
                       bg-blue-600"
            ></span>

            Reference shipment

        </div>

        <div class="flex items-center gap-2">

            <span
                    class="h-3 w-3 rounded-full border border-white
                       bg-amber-600"
            ></span>

            Candidate shipment

        </div>

        <div class="flex items-center gap-2">

            <span
                    class="h-3 w-3 rounded-full border border-white
                       bg-violet-600"
            ></span>

            Shared location

        </div>

        <div class="flex items-center gap-2">

            <span class="w-6 border-t-2 border-dashed border-slate-400">
            </span>

            Geographic connection

        </div>

    </div>

    <ol class="grid gap-3 sm:grid-cols-2">

        {#each stops as stop (stop.number)}

            <li
                    class="flex items-start gap-3 rounded-lg
                       border border-border-default p-3"
            >

                <span
                        class={`flex h-7 w-7 shrink-0 items-center
                            justify-center rounded-full text-xs
                            font-semibold text-white ${
                                stop.shipmentRole === 'REFERENCE'
                                    ? 'bg-blue-600'
                                    : 'bg-amber-600'
                            }`}
                >

                    {stop.number}

                </span>

                <div class="min-w-0 space-y-1">

                    <p class="text-sm font-medium text-white">

                        {stop.action} · {stop.shipmentReference}

                    </p>

                    <p class="text-xs text-content-secondary">

                        {stop.endpoint.latitude.toFixed(5)},

                        {stop.endpoint.longitude.toFixed(5)}

                    </p>

                </div>

            </li>

        {/each}

    </ol>

    <p class="text-xs text-content-secondary">

        Dashed connections illustrate stop order only.
        They do not represent navigable roads or exact
        great-circle paths.

    </p>

    <p class="text-xs text-content-secondary">

        Enabling the street basemap requests map tiles
        from OpenStreetMap. Shipment references and
        sequence overlays are rendered locally.

    </p>

</section>

<style>

    .sequence-map {

        width: 100%;

        height: clamp(350px, 48vh, 600px);

        background-color: #e2e8f0;

        background-image:
                linear-gradient(
                        rgba(100, 116, 139, 0.12) 1px,
                        transparent 1px
                ),
                linear-gradient(
                        90deg,
                        rgba(100, 116, 139, 0.12) 1px,
                        transparent 1px
                );

        background-size: 40px 40px;
    }

</style>