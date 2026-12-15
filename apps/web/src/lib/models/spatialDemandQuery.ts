import {
    DEFAULT_H3_RESOLUTION,
    MINIMUM_H3_RESOLUTION,
    MAXIMUM_H3_RESOLUTION,
    MAXIMUM_DEMAND_WINDOW_DAYS,
    type SpatialDemandQuery
} from '../api/spatialDemand'

// ============================================================
// Spatial demand filters
// ============================================================

export interface SpatialDemandFilters {
    startDate: string
    endDate: string
    resolution: number
}

// ============================================================
// Adaptive geographic visualization
// ============================================================

export function spatialResolutionForZoom(
    zoom: number
): number {

    if (!Number.isFinite(zoom)) {
        return DEFAULT_H3_RESOLUTION
    }

    if (zoom < 6) {
        return 3
    }

    if (zoom < 9) {
        return 5
    }

    if (zoom < 12) {
        return 7
    }

    if (zoom < 15) {
        return 9
    }

    return 11
}

// ============================================================
// Date utilities
// ============================================================

function formatDate(date: Date): string {

    return date.toISOString().slice(0, 10)
}

function parseDate(value: string): Date {

    if (!/^\d{4}-\d{2}-\d{2}$/.test(value)) {

        throw new Error(
            'A valid delivery date is required.'
        )
    }

    const date = new Date(`${value}T00:00:00.000Z`)

    if (
        !Number.isFinite(date.getTime()) ||
        formatDate(date) !== value
    ) {

        throw new Error(
            'A valid delivery date is required.'
        )
    }

    return date
}

// ============================================================
// Default filter configuration
// ============================================================

export function defaultSpatialDemandFilters(
    sandboxMode: boolean
): SpatialDemandFilters {

    if (sandboxMode) {

        return {
            startDate: '2027-01-04',
            endDate: '2027-04-03',
            resolution: DEFAULT_H3_RESOLUTION
        }
    }

    const start = new Date()
    const end = new Date(start)

    end.setUTCDate(end.getUTCDate() + 29)

    return {
        startDate: formatDate(start),
        endDate: formatDate(end),
        resolution: DEFAULT_H3_RESOLUTION
    }
}

// ============================================================
// Validate and construct spatial demand query
// ============================================================

export function buildSpatialDemandQuery(
    filters: SpatialDemandFilters
): SpatialDemandQuery {

    const start = parseDate(filters.startDate)
    const end = parseDate(filters.endDate)

    if (end.getTime() < start.getTime()) {

        throw new Error(
            'The end date cannot precede the start date.'
        )
    }

    // Convert the inclusive end date selected by the user
    // into the exclusive upper boundary required by the API.

    end.setUTCDate(end.getUTCDate() + 1)

    const duration =
        end.getTime() - start.getTime()

    const maximumDuration =
        MAXIMUM_DEMAND_WINDOW_DAYS * 24 * 60 * 60 * 1000

    if (duration > maximumDuration) {

        throw new Error(
            `The delivery window cannot exceed ${
                MAXIMUM_DEMAND_WINDOW_DAYS
            } days.`
        )
    }

    if (
        !Number.isInteger(filters.resolution) ||
        filters.resolution < MINIMUM_H3_RESOLUTION ||
        filters.resolution > MAXIMUM_H3_RESOLUTION
    ) {

        throw new Error(
            'Invalid H3 resolution.'
        )
    }

    return {
        windowStart: start.toISOString(),
        windowEnd: end.toISOString(),
        resolution: filters.resolution
    }
}