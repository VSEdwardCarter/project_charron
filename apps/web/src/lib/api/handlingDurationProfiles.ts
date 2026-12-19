import { apiClient } from './apiClient'

// ============================================================
// Handling duration range
// All durations are expressed in whole seconds.
// Zero is a valid configured duration.
// Null represents an unconfigured duration range.
// ============================================================

export interface HandlingDurationRange {

    minimumSeconds: number

    maximumSeconds: number
}

// ============================================================
// Handling duration configuration
// ============================================================

export interface HandlingDurationConfiguration {

    locationProcessing: HandlingDurationRange | null

    unloading: HandlingDurationRange | null

    loadReconfiguration: HandlingDurationRange | null

    loading: HandlingDurationRange | null
}

export type HandlingDurationActivity =
    keyof HandlingDurationConfiguration

// ============================================================
// Handling duration profile snapshot
// ============================================================

export interface HandlingDurationProfile
    extends HandlingDurationConfiguration {

    profileId: string | null

    locationId: string | null

    profileRevision: number

    persisted: boolean

    configured: boolean
}

// ============================================================
// Effective handling profile
// ============================================================

export interface EffectiveHandlingDuration
    extends HandlingDurationRange {

    source:
        | 'ORGANIZATION_PROVIDED'
        | 'CHARRON_ESTIMATED'
        | 'HISTORICALLY_DERIVED'

    resolutionLevel:
        | 'LOCATION_SPECIFIC'
        | 'ORGANIZATION_DEFAULT'
        | 'FALLBACK'

    basisReference: string
}

export type EffectiveHandlingDurationProfile =
    Record<HandlingDurationActivity, EffectiveHandlingDuration>
    & {
        locationId: string | null
    }

// ============================================================
// Full profile replacement request
// ============================================================

export interface HandlingDurationProfileRequest
    extends HandlingDurationConfiguration {

    expectedProfileRevision: number
}

// ============================================================
// Workspace-relative endpoint construction
// ============================================================

const PROFILE_PATH = '/handling-duration-profile'

function profilePath(
    locationId: string | null
): string {

    if (locationId === null) {

        return `/api${PROFILE_PATH}`
    }

    return `/api/locations/${encodeURIComponent(locationId)}${PROFILE_PATH}`
}

// ============================================================
// Profile retrieval
// ============================================================

export function getHandlingDurationProfile(

    locationId: string | null = null,

    signal?: AbortSignal

): Promise<HandlingDurationProfile> {

    return apiClient.get<HandlingDurationProfile>(

        profilePath(locationId),

        {
            signal,

            fallbackMessage:
                'Unable to retrieve handling duration profile'
        }
    )
}

// ============================================================
// Effective profile retrieval
// ============================================================

export function getEffectiveHandlingDurationProfile(

    locationId: string | null = null,

    signal?: AbortSignal

): Promise<EffectiveHandlingDurationProfile> {

    return apiClient.get<EffectiveHandlingDurationProfile>(

        `${profilePath(locationId)}?view=effective`,

        {
            signal,

            fallbackMessage:
                'Unable to retrieve effective handling durations'
        }
    )
}

// ============================================================
// Profile replacement
// ============================================================

export function saveHandlingDurationProfile(

    request: HandlingDurationProfileRequest,

    locationId: string | null = null

): Promise<HandlingDurationProfile> {

    return apiClient.put<HandlingDurationProfile>(

        profilePath(locationId),

        request,

        {
            fallbackMessage:
                'Unable to save handling duration profile'
        }
    )
}