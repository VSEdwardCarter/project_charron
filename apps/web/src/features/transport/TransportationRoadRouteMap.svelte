<script lang="ts">

    import { onMount } from 'svelte'

    import 'ol/ol.css'

    import OlMap from 'ol/Map.js'
    import View from 'ol/View.js'
    import Feature from 'ol/Feature.js'

    import GeoJSON from 'ol/format/GeoJSON.js'

    import TileLayer from 'ol/layer/Tile.js'
    import VectorLayer from 'ol/layer/Vector.js'

    import OSM from 'ol/source/OSM.js'
    import VectorSource from 'ol/source/Vector.js'

    import type Geometry from 'ol/geom/Geometry.js'
    import Point from 'ol/geom/Point.js'

    import Style from 'ol/style/Style.js'
    import Stroke from 'ol/style/Stroke.js'
    import Fill from 'ol/style/Fill.js'
    import CircleStyle from 'ol/style/Circle.js'
    import TextStyle from 'ol/style/Text.js'

    import { fromLonLat } from 'ol/proj.js'

    import type {

        TransportationRoadRoutingAssessmentResult

    } from '../../lib/api/transportationRoadRoutingAssessment'

    interface Props {

        result: TransportationRoadRoutingAssessmentResult
    }

    let { result }: Props = $props()

    let mapTarget: HTMLDivElement

    let mapInstance: OlMap | undefined

    let vectorSource:
        VectorSource<Feature<Geometry>> | undefined

    let basemapLayer:
        TileLayer<OSM> | undefined

    let showBasemap = $state(false)

    const legColors = [

        '#2563eb',

        '#059669',

        '#d97706'
    ]

    function stopLabel(action: string): string {

        const shipment = action.startsWith('FIRST')

            ? result.equipmentAssessment.referenceShipment

            : result.equipmentAssessment.candidateShipment

        const operation = action.endsWith('PICKUP')

            ? 'pickup'

            : 'delivery'

        return `${shipment.reference} ${operation}`
    }

    // ========================================================
    // Road geometry and operational stop markers
    // ========================================================

    function createSource():
        VectorSource<Feature<Geometry>> {

        const features: Feature<Geometry>[] = []

        const reader = new GeoJSON()

        const transfers =
            result.roadRoutingAssessment.transfers

        transfers.forEach((transfer, index) => {

            if (

                transfer.status !== 'SUCCESS' ||

                !transfer.feature

            ) {

                return
            }

            const routeFeatures = reader.readFeatures(

                transfer.feature,

                {

                    dataProjection: 'EPSG:4326',

                    featureProjection: 'EPSG:3857'
                }
            )

            for (const feature of routeFeatures) {

                feature.setStyle(

                    new Style({

                        stroke: new Stroke({

                            color:
                                legColors[index % legColors.length],

                            width: 5
                        }),

                        zIndex: 2
                    })
                )

                features.push(feature)
            }
        })

        // Preserve all operational stops, including stops that
        // do not have a successfully calculated road route.

        const grouped = new Map<string, {

            coordinate: number[]

            numbers: number[]
        }>()

        result.equipmentAssessment.stops.forEach((stop, index) => {

            const shipment = stop.action.startsWith('FIRST')

                ? result.equipmentAssessment.referenceShipment

                : result.equipmentAssessment.candidateShipment

            const endpoint = stop.action.endsWith('PICKUP')

                ? shipment.origin

                : shipment.destination

            const coordinate = fromLonLat([

                endpoint.longitude,

                Math.max(

                    -85.05112878,

                    Math.min(85.05112878, endpoint.latitude)
                )
            ])

            const key = coordinate.join(',')

            const existing = grouped.get(key)

            if (existing) {

                existing.numbers.push(index + 1)

            } else {

                grouped.set(key, {

                    coordinate,

                    numbers: [index + 1]
                })
            }
        })

        for (const group of grouped.values()) {

            const label = group.numbers.join('/')

            const marker = new Feature<Geometry>({

                geometry: new Point(group.coordinate)
            })

            marker.setStyle(

                new Style({

                    image: new CircleStyle({

                        radius: Math.max(13, label.length * 4.5),

                        fill: new Fill({
                            color: '#334155'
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
    // View controls
    // ========================================================

    function fitRoute(): void {

        const extent = vectorSource?.getExtent()

        if (

            !mapInstance ||

            !extent ||

            extent.some(value => !Number.isFinite(value))

        ) {

            return
        }

        mapInstance.updateSize()

        mapInstance.getView().fit(

            extent,

            {

                padding: [50, 50, 50, 50],

                maxZoom: 14,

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

        const source = createSource()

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

                center: fromLonLat([-105, 39.7]),

                zoom: 7,

                maxZoom: 19
            })
        })

        mapInstance = map

        vectorSource = source

        basemapLayer = basemap

        fitRoute()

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

<section class="space-y-3">

    <header class="flex flex-wrap items-center justify-between gap-3">

        <h5 class="font-medium text-white">

            Road route map

        </h5>

        <div class="flex flex-wrap gap-2">

            <button
                    type="button"
                    onclick={toggleBasemap}
                    class="rounded-lg border border-border-strong
                       px-3 py-2 text-xs hover:bg-surface-hover"
            >

                {showBasemap
                    ? 'Hide street map'
                    : 'Show street map'}

            </button>

            <button
                    type="button"
                    onclick={fitRoute}
                    class="rounded-lg border border-border-strong
                       px-3 py-2 text-xs hover:bg-surface-hover"
            >

                Fit route

            </button>

        </div>

    </header>

    <div
            bind:this={mapTarget}
            class="road-route-map overflow-hidden rounded-lg
               border border-border-default"
            aria-label="Transportation road routes and shipment stops"
    ></div>

    <div class="grid gap-2 text-xs text-content-secondary">

        {#each result.roadRoutingAssessment.transfers as transfer, index}

            {#if transfer.status === 'SUCCESS'}

                <div class="flex items-center gap-2">

                    <span
                            class="h-1 w-6 rounded-full"
                            style:background-color={
                            legColors[index % legColors.length]
                        }
                    ></span>

                    {index + 1}.
                    {stopLabel(transfer.departureAction)}
                    →
                    {stopLabel(transfer.arrivalAction)}

                </div>

            {/if}

        {/each}

    </div>

    <p class="text-xs text-content-secondary">

        Numbered markers identify operational stops.
        Colored lines represent calculated road routes only.

        Missing lines indicate uncalculated or unsuccessful
        routing transfers.

    </p>

    <p class="text-xs text-content-secondary">

        Enabling the street basemap requests tiles from
        OpenStreetMap. Transportation overlays are rendered locally.

    </p>

</section>

<style>

    .road-route-map {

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