import type {
    DestinationDemand,
    SpatialDemandCell,
    SpatialDemandSnapshot
} from '../api/spatialDemand'

export interface SpatialDemandAnalytics {
    busiestArea: SpatialDemandCell | null
    busiestAreas: SpatialDemandCell[]
    busiestAreaShare: number
    busiestAreasShare: number
    topArrivalLocations: DestinationDemand[]
    topDepartureLocations: DestinationDemand[]
    activeOriginCount: number
    distributionCenterCount: number
    destinationActivityRate: number
}

// ============================================================
// Network demand percentage
// ============================================================

export function demandPercentage(
    shipmentCount: number,
    totalShipments: number
): number {

    return totalShipments > 0
        ? shipmentCount / totalShipments * 100
        : 0
}

// ============================================================
// Geographic demand analysis
// ============================================================

export function calculateSpatialDemandAnalytics(
    snapshot: SpatialDemandSnapshot
): SpatialDemandAnalytics {

    const rankedAreas = [...snapshot.cells].sort(
        (left, right) =>
            right.shipmentCount - left.shipmentCount ||
            left.cellId.localeCompare(right.cellId)
    )

    const busiestAreas = rankedAreas.slice(0, 5)

    const busiestArea = busiestAreas[0] ?? null

    const busiestAreasShipmentCount = busiestAreas.reduce(
        (total, area) => total + area.shipmentCount,
        0
    )

    const topArrivalLocations = snapshot.locations
        .filter(location => location.shipmentCount > 0)
        .sort(
            (left, right) =>
                right.shipmentCount - left.shipmentCount ||
                left.name.localeCompare(right.name) ||
                left.locationId.localeCompare(right.locationId)
        )
        .slice(0, 5)

    const activeOrigins = snapshot.locations
        .filter(location => location.outboundShipmentCount > 0)

    const topDepartureLocations = [...activeOrigins]
        .sort(
            (left, right) =>
                right.outboundShipmentCount -
                left.outboundShipmentCount ||
                left.name.localeCompare(right.name) ||
                left.locationId.localeCompare(right.locationId)
        )
        .slice(0, 5)

    const distributionCenterCount = snapshot.locations
        .filter(location =>
            location.locationType === 'DISTRIBUTION_CENTER'
        )
        .length

    return {
        busiestArea,

        busiestAreas,

        busiestAreaShare: demandPercentage(
            busiestArea?.shipmentCount ?? 0,
            snapshot.totalShipments
        ),

        busiestAreasShare: demandPercentage(
            busiestAreasShipmentCount,
            snapshot.totalShipments
        ),

        topArrivalLocations,

        topDepartureLocations,

        activeOriginCount: activeOrigins.length,

        distributionCenterCount,

        destinationActivityRate: demandPercentage(
            snapshot.activeDestinations,
            snapshot.totalLocations
        )
    }
}