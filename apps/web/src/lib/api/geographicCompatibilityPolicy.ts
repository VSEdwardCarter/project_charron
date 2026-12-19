import { apiClient } from './apiClient'

// ============================================================
// Geographic compatibility criteria
// All distances are expressed in meters.
// Relative distance increases are expressed as fractions.
// Null represents an unconfigured criterion.
// ============================================================

export interface GeographicCompatibilityCriteria {

    maximumAdditionalDistanceMeters: number | null

    maximumRelativeDistanceIncreaseFraction: number | null

    minimumConsolidationDistanceReductionMeters: number | null

    maximumEmptyTransferDistanceMeters: number | null
}

// ============================================================
// Organization policy snapshot
// ============================================================

export interface GeographicCompatibilityPolicy
    extends GeographicCompatibilityCriteria {

    policyRevision: number

    persisted: boolean

    configured: boolean

    resolutionLevel:
        | 'SYSTEM_DEFAULT'
        | 'ORGANIZATION_DEFAULT'

    basisReference: string

    effectiveCriteria: GeographicCompatibilityCriteria
}

// ============================================================
// Full policy replacement request
// ============================================================

export interface GeographicCompatibilityPolicyRequest
    extends GeographicCompatibilityCriteria {

    expectedPolicyRevision: number
}

// ============================================================
// API operations
// ============================================================

const POLICY_PATH = '/api/geographic-compatibility-policy'

export function getGeographicCompatibilityPolicy(
    signal?: AbortSignal
): Promise<GeographicCompatibilityPolicy> {

    return apiClient.get<GeographicCompatibilityPolicy>(

        POLICY_PATH,

        {
            signal,

            fallbackMessage:
                'Unable to retrieve geographic compatibility policy'
        }
    )
}

export function saveGeographicCompatibilityPolicy(
    request: GeographicCompatibilityPolicyRequest
): Promise<GeographicCompatibilityPolicy> {

    return apiClient.put<GeographicCompatibilityPolicy>(

        POLICY_PATH,

        request,

        {
            fallbackMessage:
                'Unable to save geographic compatibility policy'
        }
    )
}