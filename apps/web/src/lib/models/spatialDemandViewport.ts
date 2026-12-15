import type {
    DestinationDemand
} from '../api/spatialDemand'

export interface GeographicBounds {
    west: number
    south: number
    east: number
    north: number
}

interface WeightedCoordinate {
    value: number
    weight: number
}

// ============================================================
// Weighted geographic percentile
// ============================================================

function weightedPercentile(
    coordinates: WeightedCoordinate[],
    percentile: number
): number {

    const sorted = [...coordinates].sort(
        (left, right) => left.value - right.value
    )

    const totalWeight = sorted.reduce(
        (total, coordinate) => total + coordinate.weight,
        0
    )

    const threshold = totalWeight * percentile

    let accumulated = 0

    for (const coordinate of sorted) {

        accumulated += coordinate.weight

        if (accumulated >= threshold) {

            return coordinate.value
        }
    }

    return sorted[sorted.length - 1].value
}

// ============================================================
// Primary geographic demand concentration
// ============================================================

export function calculateDemandBounds(
    locations: DestinationDemand[]
): GeographicBounds | null {

    const activeLocations = locations.filter(
        location => location.shipmentCount > 0
    )

    if (activeLocations.length === 0) {

        return null
    }

    const longitudes = activeLocations.map(
        location => ({
            value: location.coordinates.longitude,
            weight: location.shipmentCount
        })
    )

    const latitudes = activeLocations.map(
        location => ({
            value: location.coordinates.latitude,
            weight: location.shipmentCount
        })
    )

    return {
        west: weightedPercentile(longitudes, 0.10),
        south: weightedPercentile(latitudes, 0.10),
        east: weightedPercentile(longitudes, 0.90),
        north: weightedPercentile(latitudes, 0.90)
    }
}