<script lang="ts">
    import { onMount } from 'svelte'

    import 'ol/ol.css'

    import Map from 'ol/Map.js'
    import View from 'ol/View.js'
    import Feature from 'ol/Feature.js'
    import Overlay from 'ol/Overlay.js'

    import type MapBrowserEvent from 'ol/MapBrowserEvent.js'
    import type { Coordinate } from 'ol/coordinate.js'

    import TileLayer from 'ol/layer/Tile.js'
    import VectorLayer from 'ol/layer/Vector.js'

    import OSM from 'ol/source/OSM.js'
    import VectorSource from 'ol/source/Vector.js'

    import Point from 'ol/geom/Point.js'
    import Polygon from 'ol/geom/Polygon.js'

    import Style from 'ol/style/Style.js'
    import Fill from 'ol/style/Fill.js'
    import Stroke from 'ol/style/Stroke.js'
    import CircleStyle from 'ol/style/Circle.js'
    import RegularShape from 'ol/style/RegularShape.js'

    import { fromLonLat } from 'ol/proj.js'

    import { calculateDemandBounds }
        from '../../lib/models/spatialDemandViewport'

    import {
        calculateSpatialDemandAnalytics,
        demandPercentage
    } from '../../lib/models/spatialDemandAnalytics'

    import type {
        GeographicCoordinates,
        DestinationDemand,
        SpatialDemandCell,
        SpatialDemandSnapshot
    } from '../../lib/api/spatialDemand'

    interface Props {
        snapshot: SpatialDemandSnapshot
        onZoomChange: (zoom: number) => void
    }

    let { snapshot, onZoomChange }: Props = $props()

    function formatDeliveryDate(
        value: string,
        exclusiveEnd: boolean = false
    ): string {

        const date = new Date(value)

        if (exclusiveEnd) {
            date.setUTCDate(date.getUTCDate() - 1)
        }

        return date.toLocaleDateString('en-US', {
            month: 'short',
            day: 'numeric',
            year: 'numeric',
            timeZone: 'UTC'
        })
    }

    type MapSelection =
        | {
            kind: 'LOCATION'
            location: DestinationDemand
        }
        | {
            kind: 'AREA'
            area: SpatialDemandCell
        }

    let mapTarget: HTMLDivElement

    let tooltipElement: HTMLDivElement

    let tooltipOverlay: Overlay | undefined

    let hoveredSelection: MapSelection | null = $state(null)

    let pinnedSelection: MapSelection | null = $state(null)

    let tooltipSelection = $derived.by<MapSelection | null>(() => {
        return pinnedSelection ?? hoveredSelection
    })

    let mapInstance: Map | undefined

    let renderedSnapshot: SpatialDemandSnapshot | undefined

    let analytics = $derived(
        calculateSpatialDemandAnalytics(snapshot)
    )

    let selectedAreaId: string | null = $state(null)

    let selectedLocationId: string | null = $state(null)

    let highlightedFeature:
        Feature<Polygon> | Feature<Point> | undefined

    let originalStyle:
        ReturnType<Feature['getStyle']> = undefined

    let demandVectorSource:
        VectorSource<Feature<Polygon>> | undefined

    let locationVectorSource:
        VectorSource<Feature<Point>> | undefined

    // ========================================================
    // Geographic projection
    // ========================================================

    function project(
        coordinates: GeographicCoordinates
    ): number[] {

        return fromLonLat([
            coordinates.longitude,
            Math.max(
                -85.05112878,
                Math.min(85.05112878, coordinates.latitude)
            )
        ])
    }

    // ========================================================
    // Demand area styling
    // ========================================================

    const demandColors = [
        'rgba(59, 130, 246, 0.20)',
        'rgba(59, 130, 246, 0.40)',
        'rgba(59, 130, 246, 0.60)',
        'rgba(29, 78, 216, 0.80)'
    ]

    const demandStyles = demandColors.map(
        color => new Style({
            fill: new Fill({
                color
            }),
            stroke: new Stroke({
                color: '#2563eb',
                width: 1
            })
        })
    )

    const distributionCenterStyle = new Style({
        image: new RegularShape({
            points: 4,
            radius: 9,
            angle: Math.PI / 4,
            fill: new Fill({
                color: '#172554'
            }),
            stroke: new Stroke({
                color: '#ffffff',
                width: 2
            })
        })
    })

    const activeLocationStyle = new Style({
        image: new CircleStyle({
            radius: 4,
            fill: new Fill({
                color: '#f59e0b'
            }),
            stroke: new Stroke({
                color: '#ffffff',
                width: 1
            })
        })
    })

    const outboundLocationStyle = new Style({
        image: new CircleStyle({
            radius: 4,
            fill: new Fill({
                color: '#16a34a'
            }),
            stroke: new Stroke({
                color: '#ffffff',
                width: 1
            })
        })
    })

    const inactiveLocationStyle = new Style({
        image: new CircleStyle({
            radius: 3,
            fill: new Fill({
                color: '#64748b'
            }),
            stroke: new Stroke({
                color: '#ffffff',
                width: 1
            })
        })
    })

    // ========================================================
    // Demand area features
    // ========================================================

    function createDemandSource(
        data: SpatialDemandSnapshot
    ): VectorSource<Feature<Polygon>> {

        const maximumDemand = data.cells.reduce(
            (maximum, cell) =>
                Math.max(maximum, cell.shipmentCount),
            1
        )

        const features = data.cells.map(cell => {

            const ring = cell.boundary.map(project)

            // OpenLayers requires a closed polygon ring.

            ring.push([...ring[0]])

            const feature = new Feature({
                geometry: new Polygon([ring]),
                cellId: cell.cellId,
                shipmentCount: cell.shipmentCount,
                destinationCount: cell.destinationCount
            })

            feature.setId(cell.cellId)

            const ratio =
                cell.shipmentCount / maximumDemand

            const styleIndex = Math.min(
                demandStyles.length - 1,
                Math.max(
                    0,
                    Math.ceil(ratio * demandStyles.length) - 1
                )
            )

            feature.setStyle(
                demandStyles[styleIndex]
            )

            return feature
        })

        return new VectorSource({
            features,
            wrapX: false
        })
    }

    // ========================================================
    // Operational location features
    // ========================================================

    function createLocationSource(
        data: SpatialDemandSnapshot
    ): VectorSource<Feature<Point>> {

        const features = data.locations.map(location => {

            const feature = new Feature({
                geometry: new Point(
                    project(location.coordinates)
                ),
                locationId: location.locationId,
                name: location.name,
                locationType: location.locationType,
                shipmentCount: location.shipmentCount,
                outboundShipmentCount: location.outboundShipmentCount
            })

            feature.setId(location.locationId)

            if (
                location.locationType === 'DISTRIBUTION_CENTER'
            ) {

                feature.setStyle(
                    distributionCenterStyle
                )

            } else if (location.shipmentCount > 0) {

                feature.setStyle(
                    activeLocationStyle
                )

            } else if (location.outboundShipmentCount > 0) {

                feature.setStyle(
                    outboundLocationStyle
                )

            } else {

                feature.setStyle(
                    inactiveLocationStyle
                )
            }

            return feature
        })

        return new VectorSource({
            features,
            wrapX: false
        })
    }

    // ========================================================
    // Viewport controls
    // ========================================================

    function fitEntireNetwork(): void {

        if (!mapInstance || snapshot.locations.length === 0) {

            return
        }

        const extent = locationVectorSource?.getExtent()

        if (!extent) {

            return
        }

        mapInstance.getView().fit(
            extent,
            {
                padding: [40, 40, 40, 40],
                maxZoom: 12,
                duration: 300
            }
        )
    }

    function focusDemand(duration: number = 300): void {

        if (!mapInstance) {

            return
        }

        const bounds = calculateDemandBounds(
            snapshot.locations
        )

        if (bounds === null) {

            fitEntireNetwork()

            return
        }

        const southwest = project({
            longitude: bounds.west,
            latitude: bounds.south
        })

        const northeast = project({
            longitude: bounds.east,
            latitude: bounds.north
        })

        mapInstance.getView().fit(
            [
                southwest[0],
                southwest[1],
                northeast[0],
                northeast[1]
            ],
            {
                padding: [30, 30, 30, 30],
                maxZoom: 12,
                duration
            }
        )
    }

    // ========================================================
    // Map tooltips and feature selection
    // ========================================================

    function formatLocationType(value: string): string {

        return value
            .toLowerCase()
            .replaceAll('_', ' ')
            .replace(/^./, character => character.toUpperCase())
    }

    function clearHover(): void {

        hoveredSelection = null

        if (!pinnedSelection) {

            tooltipOverlay?.setPosition(undefined)
        }
    }

    function clearHighlight(): void {

        if (highlightedFeature) {

            highlightedFeature.setStyle(originalStyle)
        }

        highlightedFeature = undefined
        originalStyle = undefined

        selectedAreaId = null
        selectedLocationId = null

        pinnedSelection = null
        hoveredSelection = null

        tooltipOverlay?.setPosition(undefined)
    }

    function selectionAtPixel(
        pixel: number[]
    ): MapSelection | null {

        if (!mapInstance) {

            return null
        }

        let locationId: string | undefined

        let cellId: string | undefined

        mapInstance.forEachFeatureAtPixel(
            pixel,
            feature => {

                const candidateLocationId =
                    feature.get('locationId')

                const candidateCellId =
                    feature.get('cellId')

                if (
                    typeof candidateLocationId === 'string'
                ) {

                    locationId = candidateLocationId

                    // Locations take priority over areas.

                    return true
                }

                if (
                    !cellId &&
                    typeof candidateCellId === 'string'
                ) {

                    cellId = candidateCellId
                }

                return undefined
            },
            {
                hitTolerance: 5
            }
        )

        if (locationId) {

            const location = snapshot.locations.find(
                candidate =>
                    candidate.locationId === locationId
            )

            if (location) {

                return {
                    kind: 'LOCATION',
                    location
                }
            }
        }

        if (cellId) {

            const area = snapshot.cells.find(
                candidate => candidate.cellId === cellId
            )

            if (area) {

                return {
                    kind: 'AREA',
                    area
                }
            }
        }

        return null
    }

    function selectArea(
        area: SpatialDemandCell,
        coordinate?: Coordinate
    ): void {

        const feature =
            demandVectorSource?.getFeatureById(area.cellId)

        const geometry = feature?.getGeometry()

        if (!feature || !geometry) {

            return
        }

        clearHighlight()

        highlightedFeature = feature
        originalStyle = feature.getStyle()
        selectedAreaId = area.cellId

        feature.setStyle(
            new Style({
                fill: new Fill({
                    color: 'rgba(37, 99, 235, 0.55)'
                }),
                stroke: new Stroke({
                    color: '#f59e0b',
                    width: 3
                }),
                zIndex: 100
            })
        )

        pinnedSelection = {
            kind: 'AREA',
            area
        }

        tooltipOverlay?.setPosition(
            coordinate ??
            geometry.getInteriorPoint().getCoordinates()
        )
    }

    function selectLocation(
        location: DestinationDemand
    ): void {

        const feature =
            locationVectorSource?.getFeatureById(
                location.locationId
            )

        if (!feature) {

            return
        }

        clearHighlight()

        highlightedFeature = feature
        originalStyle = feature.getStyle()
        selectedLocationId = location.locationId

        // Preserve the marker's original shape and color.

        const selectedStyle =
            originalStyle instanceof Style
                ? originalStyle.clone()
                : activeLocationStyle.clone()

        const image = selectedStyle.getImage()

        if (image) {

            image.setScale(1.5)
        }

        selectedStyle.setZIndex(100)

        feature.setStyle(selectedStyle)

        pinnedSelection = {
            kind: 'LOCATION',
            location
        }

        tooltipOverlay?.setPosition(
            project(location.coordinates)
        )
    }

    function navigateToArea(
        area: SpatialDemandCell
    ): void {

        if (!mapInstance) {

            return
        }

        const geometry = demandVectorSource
            ?.getFeatureById(area.cellId)
            ?.getGeometry()

        if (!geometry) {

            return
        }

        selectArea(area)

        mapInstance.getView().fit(
            geometry.getExtent(),
            {
                padding: [60, 60, 60, 60],
                maxZoom: 15,
                duration: 350
            }
        )
    }

    function navigateToLocation(
        location: DestinationDemand
    ): void {

        if (!mapInstance) {

            return
        }

        selectLocation(location)

        mapInstance.getView().animate({
            center: project(location.coordinates),
            zoom: Math.max(
                mapInstance.getView().getZoom() ?? 12,
                12
            ),
            duration: 350
        })
    }

    function handlePointerMove(
        event: MapBrowserEvent
    ): void {

        if (!mapInstance) {

            return
        }

        if (event.dragging) {

            clearHover()
            mapTarget.style.cursor = ''

            return
        }

        if (
            event.originalEvent instanceof PointerEvent &&
            event.originalEvent.pointerType === 'touch'
        ) {

            return
        }

        const selection = selectionAtPixel(event.pixel)

        mapTarget.style.cursor =
            selection ? 'pointer' : ''

        if (pinnedSelection) {

            return
        }

        hoveredSelection = selection

        if (selection) {

            tooltipOverlay?.setPosition(
                event.coordinate
            )

        } else {

            clearHover()
        }
    }

    function handleMapClick(
        event: MapBrowserEvent
    ): void {

        const selection = selectionAtPixel(event.pixel)

        if (!selection) {

            clearHover()

            return
        }

        if (selection.kind === 'LOCATION') {

            selectLocation(selection.location)

        } else {

            selectArea(
                selection.area,
                event.coordinate
            )
        }
    }

    function handlePointerLeave(): void {

        clearHover()

        mapTarget.style.cursor = ''
    }

    function handleMapKeydown(
        event: KeyboardEvent
    ): void {

        if (event.key === 'Escape') {

            clearHighlight()
        }
    }

    // ========================================================
    // Reactive demand feature updates
    // ========================================================

    $effect(() => {

        const data = snapshot

        if (
            !mapInstance ||
            !demandVectorSource ||
            !locationVectorSource ||
            renderedSnapshot === data
        ) {

            return
        }

        const previousSelection = pinnedSelection

        const sameDeliveryWindow =
            renderedSnapshot?.windowStart === data.windowStart &&
            renderedSnapshot?.windowEnd === data.windowEnd

        clearHighlight()

        const demandFeatures =
            createDemandSource(data).getFeatures()

        const locationFeatures =
            createLocationSource(data).getFeatures()

        demandVectorSource.clear()
        demandVectorSource.addFeatures(demandFeatures)

        locationVectorSource.clear()
        locationVectorSource.addFeatures(locationFeatures)

        renderedSnapshot = data

        if (
            sameDeliveryWindow &&
            previousSelection?.kind === 'LOCATION'
        ) {

            const previousLocation =
                previousSelection.location

            const currentLocation = data.locations.find(
                location =>
                    location.locationId ===
                    previousLocation.locationId
            )

            if (currentLocation) {

                selectLocation(currentLocation)
            }

        } else if (
            sameDeliveryWindow &&
            previousSelection?.kind === 'AREA'
        ) {

            const previousArea =
                previousSelection.area

            const currentArea = data.cells.find(
                area => area.cellId === previousArea.cellId
            )

            if (currentArea) {

                selectArea(currentArea)
            }
        }

        // Intentionally preserve the current center and zoom.
    })

    // ========================================================
    // Map lifecycle
    // ========================================================

    onMount(() => {

        const demandSource =
            createDemandSource(snapshot)

        const locationSource =
            createLocationSource(snapshot)

        const map = new Map({

            target: mapTarget,

            layers: [
                new TileLayer({
                    source: new OSM()
                }),

                new VectorLayer({
                    source: demandSource
                }),

                new VectorLayer({
                    source: locationSource
                })
            ],

            view: new View({
                center: fromLonLat([-98.5, 39.5]),
                zoom: 4,
                minZoom: 2,
                maxZoom: 19
            })
        })

        mapInstance = map

        demandVectorSource = demandSource
        locationVectorSource = locationSource

        renderedSnapshot = snapshot

        tooltipOverlay = new Overlay({
            element: tooltipElement,
            positioning: 'bottom-center',
            offset: [0, -16],
            stopEvent: false,
            autoPan: false
        })

        map.addOverlay(tooltipOverlay)

        map.on('pointermove', handlePointerMove)
        map.on('singleclick', handleMapClick)

        mapTarget.addEventListener(
            'pointerleave',
            handlePointerLeave
        )

        mapTarget.addEventListener(
            'keydown',
            handleMapKeydown
        )

        function reportZoom(): void {

            const zoom = map.getView().getZoom()

            if (zoom !== undefined) {

                onZoomChange(zoom)
            }
        }

        map.on('moveend', reportZoom)

        focusDemand(0)

        reportZoom()

        const resizeObserver = new ResizeObserver(() => {

            map.updateSize()
        })

        resizeObserver.observe(mapTarget)

        return () => {

            resizeObserver.disconnect()

            map.un('moveend', reportZoom)

            map.un('pointermove', handlePointerMove)
            map.un('singleclick', handleMapClick)

            mapTarget.removeEventListener(
                'pointerleave',
                handlePointerLeave
            )

            mapTarget.removeEventListener(
                'keydown',
                handleMapKeydown
            )

            if (tooltipOverlay) {

                map.removeOverlay(tooltipOverlay)

                tooltipOverlay = undefined
            }

            map.setTarget(undefined)

            map.dispose()

            mapInstance = undefined
            demandVectorSource = undefined
            locationVectorSource = undefined
            renderedSnapshot = undefined
        }
    })
</script>

<section class="space-y-4">

    <div class="flex flex-wrap items-center
                justify-between gap-3">

        <h4 class="font-medium">
            Geographic demand map
        </h4>

    </div>

    <div class="flex flex-wrap items-center gap-2">

        <button
            type="button"
            disabled={snapshot.activeDestinations === 0}
            onclick={() => focusDemand()}
            class="rounded-lg border border-border-strong
                   px-3 py-2 text-xs hover:bg-surface-hover
                   disabled:opacity-50"
        >
            Focus demand
        </button>

        <button
            type="button"
            disabled={snapshot.locations.length === 0}
            onclick={fitEntireNetwork}
            class="rounded-lg border border-border-strong
                   px-3 py-2 text-xs hover:bg-surface-hover
                   disabled:opacity-50"
        >
            Fit entire network
        </button>

        <button
            type="button"
            disabled={!pinnedSelection}
            onclick={clearHighlight}
            class="rounded-lg border border-border-strong
                   px-3 py-2 text-xs hover:bg-surface-hover
                   disabled:opacity-50"
        >
            Clear selection
        </button>

    </div>

    <div
        class="grid min-w-0 gap-4
               xl:grid-cols-[minmax(0,11fr)_minmax(0,9fr)]"
    >

        <div class="min-w-0">

            <!-- svelte-ignore a11y_no_noninteractive_tabindex (OpenLayers keyboard navigation requires a focusable map target) -->
            <div
            bind:this={mapTarget}
            tabindex="0"
            role="region"
            aria-label="Geographic shipment demand map"
            class="demand-map overflow-hidden rounded-xl
            border border-border-default"
            ></div>

        </div>

        <aside
            aria-label="Geographic demand analysis"
            class="min-w-0 space-y-4 rounded-xl
                   border border-border-default
                   bg-surface-base p-5"
        >

            <div class="space-y-1">

                <h5 class="font-semibold">
                    Network overview
                </h5>

                <p class="text-xs text-content-secondary">
                    {formatDeliveryDate(snapshot.windowStart)}
                    –
                    {formatDeliveryDate(snapshot.windowEnd, true)}
                </p>

            </div>

            <!-- Network summary -->

            <div class="grid grid-cols-2 gap-3 2xl:grid-cols-4">

                {#each [
                    {
                        label: 'Pending shipments',
                        value: snapshot.totalShipments
                    },
                    {
                        label: 'Locations',
                        value: snapshot.totalLocations
                    },
                    {
                        label: 'Active destinations',
                        value: snapshot.activeDestinations
                    },
                    {
                        label: 'Demand areas',
                        value: snapshot.cells.length
                    }
                ] as metric}

                    <div class="space-y-1">

                        <p class="text-xl font-semibold">
                            {metric.value.toLocaleString()}
                        </p>

                        <p class="text-xs text-content-secondary">
                            {metric.label}
                        </p>

                    </div>

                {/each}

            </div>

            <div class="border-t border-border-default"></div>

            <!-- Geographic demand concentration -->

            <div class="space-y-3">

                <h5 class="text-sm font-semibold">
                    Demand concentration
                </h5>

                {#if analytics.busiestArea}

                    <button
                        type="button"
                        onclick={() => {
                            if (analytics.busiestArea) {
                                navigateToArea(analytics.busiestArea)
                            }
                        }}
                        class="flex w-full items-center
                               justify-between gap-3 text-left
                               text-sm text-action-accent
                               hover:underline"
                    >

                        <span>Highest-demand area</span>

                        <span class="font-medium">
                            {analytics.busiestArea.shipmentCount.toLocaleString()}
                            shipments
                        </span>

                    </button>

                    <div class="h-2 overflow-hidden rounded-full
                                bg-surface-panel">

                        <div
                            class="h-full rounded-full bg-blue-500"
                            style:width={analytics.busiestAreaShare + '%'}
                        ></div>

                    </div>

                    <div class="flex justify-between gap-3 text-xs
                                text-content-secondary">

                        <span>Share of network demand</span>

                        <span>
                            {analytics.busiestAreaShare.toFixed(1)}%
                        </span>

                    </div>

                    <p class="text-xs text-content-secondary">
                        The {analytics.busiestAreas.length}
                        busiest demand areas account for
                        {analytics.busiestAreasShare.toFixed(1)}%
                        of pending shipments.
                    </p>

                    <div class="space-y-1">

                        {#each analytics.busiestAreas as area, index (area.cellId)}

                            <button
                                type="button"
                                aria-pressed={selectedAreaId === area.cellId}
                                onclick={() => navigateToArea(area)}
                                class="flex w-full items-center
                                       justify-between gap-3 rounded
                                       px-2 py-1.5 text-left text-xs
                                       hover:bg-surface-hover"
                                class:bg-surface-panel={selectedAreaId === area.cellId}
                            >

                                <span class="text-action-accent">
                                    Demand area {index + 1}
                                </span>

                                <span>
                                    {area.shipmentCount.toLocaleString()}
                                    ·
                                    {demandPercentage(
                                        area.shipmentCount,
                                        snapshot.totalShipments
                                    ).toFixed(1)}%
                                </span>

                            </button>

                        {/each}

                    </div>

                {:else}

                    <p class="text-xs text-content-secondary">
                        No pending shipment demand.
                    </p>

                {/if}

            </div>

            <div class="border-t border-border-default"></div>

            <!-- Network composition -->

            <div class="grid grid-cols-3 gap-3">

                <div class="space-y-1">

                    <p class="text-lg font-semibold">
                        {analytics.distributionCenterCount.toLocaleString()}
                    </p>

                    <p class="text-xs text-content-secondary">
                        Distribution centers
                    </p>

                </div>

                <div class="space-y-1">

                    <p class="text-lg font-semibold">
                        {analytics.destinationActivityRate.toFixed(1)}%
                    </p>

                    <p class="text-xs text-content-secondary">
                        Locations receiving shipments
                    </p>

                </div>

                <div class="space-y-1">

                    <p class="text-lg font-semibold">
                        {analytics.activeOriginCount.toLocaleString()}
                    </p>

                    <p class="text-xs text-content-secondary">
                        Active origins
                    </p>

                </div>

            </div>

            <div class="border-t border-border-default"></div>

            <!-- Arrival and departure rankings -->

            <div class="space-y-3">

                <p class="text-xs text-content-secondary">
                    Shipment destinations and origins within
                    the selected delivery window.
                </p>

                <div class="grid min-w-0 grid-cols-1
                            gap-3 sm:grid-cols-2">

                    {#each [
                        {
                            title: 'Top arrivals',
                            locations: analytics.topArrivalLocations,
                            direction: 'INBOUND',
                            emptyMessage: 'No active arrival locations.'
                        },
                        {
                            title: 'Top departures',
                            locations: analytics.topDepartureLocations,
                            direction: 'OUTBOUND',
                            emptyMessage: 'No active departure locations.'
                        }
                    ] as ranking (ranking.direction)}

                        <div class="min-w-0 space-y-2
                                    rounded-lg border
                                    border-border-default p-3">

                            <h5 class="text-sm font-semibold">
                                {ranking.title}
                            </h5>

                            {#each ranking.locations as location, index (location.locationId)}

                                <button
                                    type="button"
                                    aria-pressed={selectedLocationId === location.locationId}
                                    onclick={() => navigateToLocation(location)}
                                    class="flex w-full items-start
                                           justify-between gap-2 rounded
                                           px-1 py-2 text-left text-xs
                                           hover:bg-surface-hover"
                                    class:bg-surface-panel={selectedLocationId === location.locationId}
                                >

                                    <span class="min-w-0 break-words
                                                 text-action-accent">
                                        {index + 1}. {location.name}
                                    </span>

                                    <span class="shrink-0 font-medium">
                                        {(
                                            ranking.direction === 'INBOUND'
                                                ? location.shipmentCount
                                                : location.outboundShipmentCount
                                        ).toLocaleString()}
                                    </span>

                                </button>

                            {:else}

                                <p class="text-xs text-content-secondary">
                                    {ranking.emptyMessage}
                                </p>

                            {/each}

                        </div>

                    {/each}

                </div>

            </div>

        </aside>

    </div>

    <!-- Geographic feature tooltip -->

    <div
        bind:this={tooltipElement}
        class="map-feature-tooltip"
        role="tooltip"
    >

        {#if tooltipSelection}

            <div class="space-y-2 rounded-lg border
                        border-slate-600 bg-slate-950
                        p-3 text-xs text-white shadow-lg">

                {#if tooltipSelection.kind === 'LOCATION'}

                    {@const location = tooltipSelection.location}

                    <div class="space-y-1">

                        <p class="text-sm font-semibold">
                            {location.name}
                        </p>

                        <p class="text-slate-300">
                            {formatLocationType(location.locationType)}
                        </p>

                    </div>

                    <div class="space-y-2 border-t
                                border-slate-700 pt-2">

                        <div class="flex justify-between gap-4">

                            <span>Inbound shipments</span>

                            <span class="font-semibold">
                                {location.shipmentCount.toLocaleString()}
                            </span>

                        </div>

                        <div class="flex justify-between gap-4">

                            <span>Outbound shipments</span>

                            <span class="font-semibold">
                                {location.outboundShipmentCount.toLocaleString()}
                            </span>

                        </div>

                    </div>

                {:else}

                    {@const area = tooltipSelection.area}

                    <p class="text-sm font-semibold">
                        Geographic demand area
                    </p>

                    <div class="space-y-2 border-t
                                border-slate-700 pt-2">

                        <div class="flex justify-between gap-4">

                            <span>Pending shipments</span>

                            <span class="font-semibold">
                                {area.shipmentCount.toLocaleString()}
                            </span>

                        </div>

                        <div class="flex justify-between gap-4">

                            <span>Active destinations</span>

                            <span class="font-semibold">
                                {area.destinationCount.toLocaleString()}
                            </span>

                        </div>

                        <div class="flex justify-between gap-4">

                            <span>Network demand</span>

                            <span class="font-semibold">
                                {demandPercentage(
                                    area.shipmentCount,
                                    snapshot.totalShipments
                                ).toFixed(1)}%
                            </span>

                        </div>

                    </div>

                {/if}

                {#if pinnedSelection}

                    <p class="border-t border-slate-700
                              pt-2 text-slate-400">
                        Press Esc or use Clear selection
                    </p>

                {/if}

            </div>

        {/if}

    </div>

    <!-- Map legend -->

    <div
            class="flex flex-wrap items-center gap-x-6 gap-y-3
               rounded-lg border border-border-default
               bg-surface-base p-4 text-xs"
    >

        <div class="flex items-center gap-2">

            <span
                    class="h-3 w-3 rounded-sm border
                       border-white bg-blue-950"
            ></span>

            <span>Distribution center</span>

        </div>

        <div class="flex items-center gap-2">

            <span
                    class="h-3 w-3 rounded-full border
                       border-white bg-amber-500"
            ></span>

            <span>Active destination</span>

        </div>

        <div class="flex items-center gap-2">

            <span
                    class="h-3 w-3 rounded-full border
                       border-white bg-slate-500"
            ></span>

            <span>Location without demand</span>

        </div>

        <div class="flex items-center gap-2">

            <span
                    class="h-3 w-3 rounded-full border
                           border-white bg-green-600"
            ></span>

            <span>Outbound-only location</span>

        </div>

        <div class="flex items-center gap-2">

            <span>Lower demand</span>

            {#each demandColors as color}

                <span
                        class="h-4 w-4 rounded-sm
                           border border-blue-500"
                        style:background-color={color}
                ></span>

            {/each}

            <span>Higher demand</span>

        </div>

    </div>

    <p class="text-xs text-content-secondary">
        Demand intensity is relative to the highest-volume
        geographic area within the selected delivery window
        and detail level.
    </p>

    <!-- Operational analytics -->

    <section class="space-y-4 border-t border-border-default pt-5">

        <div class="space-y-1">

            <h4 class="text-lg font-semibold">
                Operational analytics
            </h4>

            <p class="text-xs text-content-secondary">
                Evaluate shipment concentrations across
                the selected geographic areas.
            </p>

        </div>

        <div class="grid grid-cols-1 gap-4 md:grid-cols-2">

            <div
                class="space-y-2 rounded-xl border
                       border-border-default bg-surface-base p-5"
            >

                <h5 class="text-sm font-medium">
                    Average area demand
                </h5>

                <p class="text-2xl font-semibold">
                    {snapshot.cells.length > 0
                        ? (
                            snapshot.totalShipments /
                            snapshot.cells.length
                        ).toLocaleString(
                            undefined,
                            { maximumFractionDigits: 1 }
                        )
                        : '0'}
                </p>

                <p class="text-xs text-content-secondary">
                    Shipments per active demand area
                </p>

            </div>

            <div
                class="space-y-2 rounded-xl border
                       border-border-default bg-surface-base p-5"
            >

                <h5 class="text-sm font-medium">
                    Highest area demand
                </h5>

                <p class="text-2xl font-semibold">
                    {snapshot.cells.reduce(
                        (maximum, cell) =>
                            Math.max(
                                maximum,
                                cell.shipmentCount
                            ),
                        0
                    ).toLocaleString()}
                </p>

                <p class="text-xs text-content-secondary">
                    Pending shipments in the busiest
                    geographic demand area
                </p>

            </div>

        </div>

    </section>

</section>

<style>
    .map-feature-tooltip {
        width: max-content;
        min-width: 180px;
        max-width: 260px;
        pointer-events: none;
        overflow-wrap: anywhere;
    }

    .demand-map {
        width: 100%;
        height: clamp(420px, 60vh, 760px);
        background-color: #e2e8f0;
    }
</style>