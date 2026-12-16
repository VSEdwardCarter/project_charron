import type { CargoPlacement3D } from '../models/cargoPlacement'
import { apiClient } from './apiClient'
import type { CargoHandlingCharacteristics } from './cargo'

// ============================================================
// Loading preview contracts
// ============================================================

export interface LoadingPreviewCargoItem
    extends CargoHandlingCharacteristics {
    cargoId: string
    name: string
    quantity: number
    lengthMm: number
    widthMm: number
    heightMm: number
    weightGrams: number | null
}

export interface LoadingPreviewRequest {
    cargoSpaceId: string
    cargo: LoadingPreviewCargoItem[]
}

export interface LoadingPreviewPlacement extends CargoPlacement3D {
    loadCargoLineId: string
}

export type LoadingPreviewStatus =
    | 'VALID'
    | 'INVALID'
    | 'INDETERMINATE'
    | 'NOT_PLACED'

export type LoadingSpatialStatus =
    | LoadingPreviewStatus
    | 'NOT_EVALUATED'

export type LoadingPayloadStatus =
    | 'FEASIBLE'
    | 'EXCEEDS_CAPACITY'
    | 'INDETERMINATE'

export type LoadingPayloadCapacityBasis =
    | 'BASELINE_EQUIPMENT'

export interface LoadingPayloadFeasibility {
    status: LoadingPayloadStatus
    knownWeightGrams: string
    totalWeightGrams: string | null
    unknownWeightLines: number
    availablePayloadGrams: number | null
    remainingPayloadGrams: number | null
    reason: string
    capacityBasis: LoadingPayloadCapacityBasis
}

export interface LoadingPreviewResponse {
    cargoSpaceId: string
    status: LoadingPreviewStatus
    reason: string
    placements: LoadingPreviewPlacement[]
    spatialStatus: LoadingSpatialStatus
    payloadFeasibility: LoadingPayloadFeasibility | null
}

// ============================================================
// Generate loading preview
// ============================================================

export function generateLoadingPreview(
    request: LoadingPreviewRequest
): Promise<LoadingPreviewResponse> {

    return apiClient.post<LoadingPreviewResponse>(
        '/api/loading/preview',
        request,
        {
            fallbackMessage: 'Loading preview request failed'
        }
    )
}