import { apiClient } from './apiClient'

// ============================================================
// Spatial demand contracts
// ============================================================

export interface GeographicCoordinates {
    latitude: number
    longitude: number
}

export interface DestinationDemand {
    locationId: string
    name: string
    locationType: string
    coordinates: GeographicCoordinates
    shipmentCount: number
    outboundShipmentCount: number
}

export interface SpatialDemandCell {
    cellId: string
    resolution: number
    shipmentCount: number
    destinationCount: number
    boundary: GeographicCoordinates[]
}

export interface SpatialDemandSnapshot {
    windowStart: string
    windowEnd: string
    resolution: number
    totalShipments: number
    totalLocations: number
    activeDestinations: number
    locations: DestinationDemand[]
    cells: SpatialDemandCell[]
}

export interface SpatialDemandQuery {
    windowStart: string
    windowEnd: string
    resolution: number
}

// ============================================================
// Spatial demand constraints
// ============================================================

export const MINIMUM_H3_RESOLUTION = 0

export const MAXIMUM_H3_RESOLUTION = 15

export const DEFAULT_H3_RESOLUTION = 7

export const MAXIMUM_DEMAND_WINDOW_DAYS = 366

// ============================================================
// Retrieve spatial demand
// ============================================================

export function getSpatialDemand(
    query: SpatialDemandQuery,
    signal?: AbortSignal
): Promise<SpatialDemandSnapshot> {

    const parameters = new URLSearchParams({
        windowStart: query.windowStart,
        windowEnd: query.windowEnd,
        resolution: String(query.resolution)
    })

    return apiClient.get<SpatialDemandSnapshot>(
        `/api/spatial-demand?${parameters.toString()}`,
        {
            signal,
            fallbackMessage:
                'Unable to retrieve spatial shipment demand.'
        }
    )
}