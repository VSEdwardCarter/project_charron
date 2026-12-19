import { apiClient } from './apiClient'

// ============================================================
// Canonical travel estimation parameters
// ============================================================

export interface TravelEstimationParameters {

    minimumEffectiveSpeedMetersPerSecond: number

    maximumEffectiveSpeedMetersPerSecond: number

    minimumRoadDistanceMultiplier: number

    maximumRoadDistanceMultiplier: number
}

export interface TravelEstimationPolicy {

    policyRevision: number

    persisted: boolean

    configured: boolean

    parameters: TravelEstimationParameters | null

    effectiveParameters: TravelEstimationParameters

    resolutionLevel:
        | 'ORGANIZATION_DEFAULT'
        | 'SYSTEM_DEFAULT'

    basisReference: string
}

export interface TravelEstimationPolicyRequest {

    expectedPolicyRevision: number

    parameters: TravelEstimationParameters | null
}

const POLICY_PATH = '/api/travel-estimation-policy'

// ============================================================
// Retrieve configured and effective policy
// ============================================================

export function getTravelEstimationPolicy(

    signal?: AbortSignal

): Promise<TravelEstimationPolicy> {

    return apiClient.get<TravelEstimationPolicy>(

        POLICY_PATH,

        {
            signal,

            fallbackMessage:
                'Unable to retrieve travel estimation policy'
        }
    )
}

// ============================================================
// Replace or clear organization policy
// ============================================================

export function saveTravelEstimationPolicy(

    request: TravelEstimationPolicyRequest

): Promise<TravelEstimationPolicy> {

    return apiClient.put<TravelEstimationPolicy>(

        POLICY_PATH,

        request,

        {
            fallbackMessage:
                'Unable to save travel estimation policy'
        }
    )
}