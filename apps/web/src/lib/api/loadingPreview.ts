import type { CargoPlacement3D } from '../models/cargoPlacement'
import { apiClient } from './apiClient'

// ============================================================
// Loading preview contracts
// ============================================================

export interface LoadingPreviewCargoItem {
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

export interface LoadingPreviewResponse {
    cargoSpaceId: string
    status: LoadingPreviewStatus
    reason: string
    placements: LoadingPreviewPlacement[]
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