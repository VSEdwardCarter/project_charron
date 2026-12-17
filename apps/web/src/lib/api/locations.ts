import { apiClient } from './apiClient'

// ============================================================
// Operational location classifications
// ============================================================

export type LocationType =
    | 'WAREHOUSE'
    | 'DISTRIBUTION_CENTER'
    | 'RETAIL'
    | 'MANUFACTURING'
    | 'TERMINAL'
    | 'PORT'
    | 'RAIL_TERMINAL'
    | 'AGRICULTURAL'
    | 'CONSTRUCTION_SITE'
    | 'CUSTOMER_SITE'
    | 'STAGING_AREA'
    | 'OTHER'

export type CoordinateSource =
    | 'USER_PROVIDED'
    | 'GEOCODED'
    | 'GPS'
    | 'REFERENCE'
    | 'SYNTHETIC'

// ============================================================
// Operational location contracts
// ============================================================

export interface OperationalLocationRegistrationData {

    name: string
    locationType: LocationType

    streetAddress: string | null
    streetAddressLine2: string | null

    city: string | null
    stateProvince: string | null
    postalCode: string | null
    countryCode: string

    latitude: number
    longitude: number
}

export interface OperationalLocation
    extends OperationalLocationRegistrationData {

    id: string

    geographicReferenceId: string | null

    coordinateSource: CoordinateSource

    createdAt: string
    updatedAt: string
}

export const MAX_LOCATION_PAGE_SIZE = 100

// ============================================================
// Operational location retrieval
// ============================================================

export function getLocations(
    limit: number = 50,
    offset: number = 0,
    signal?: AbortSignal
): Promise<OperationalLocation[]> {

    const query = new URLSearchParams({
        limit: String(limit),
        offset: String(offset)
    })

    return apiClient.get<OperationalLocation[]>(
        `/api/locations?${query.toString()}`,
        {
            signal,
            fallbackMessage:
                'Unable to retrieve operational locations'
        }
    )
}

export function getLocation(
    locationId: string,
    signal?: AbortSignal
): Promise<OperationalLocation> {

    return apiClient.get<OperationalLocation>(
        `/api/locations/${encodeURIComponent(locationId)}`,
        {
            signal,
            fallbackMessage:
                'Unable to retrieve operational location'
        }
    )
}

// ============================================================
// Operational location registration
// ============================================================

export function registerLocation(
    data: OperationalLocationRegistrationData
): Promise<OperationalLocation> {

    return apiClient.post<OperationalLocation>(
        '/api/locations',
        data,
        {
            fallbackMessage:
                'Unable to register operational location'
        }
    )
}