import { apiClient } from './apiClient'

import {
    ApiError,
    type ApiErrorDetails
} from './apiError'

import type {
    LoadingPreviewRequest,
    LoadingPreviewResponse,
    LoadingPreviewStatus
} from './loadingPreview'

// ============================================================
// Loading plan arrangement contracts
// ============================================================

export interface LoadingPlanArrangement {
    loadingPlanId: string
    formatVersion: number
    requestSnapshot: string
    previewSnapshot: string
    status: LoadingPreviewStatus
    generatedAt: string
    savedAt: string
    updatedAt: string
}

// ============================================================
// Specialized arrangement error
// ============================================================

export class ArrangementApiError extends ApiError {

    constructor(
        message: string,
        status: number,
        code: string | null = null,
        retryable: boolean = false,
        movementId: string | null = null
    ) {

        super(
            message,
            status,
            code,
            retryable,
            movementId
        )

        this.name = 'ArrangementApiError'
    }
}

function arrangementErrorFactory(
    details: ApiErrorDetails
): ArrangementApiError {

    return new ArrangementApiError(
        details.message,
        details.status,
        details.code,
        details.retryable,
        details.movementId
    )
}

// ============================================================
// Arrangement URL helper
// ============================================================

function arrangementUrl(
    planId: string
): string {

    return `/api/loading-plans/${encodeURIComponent(planId)}/arrangement`
}

// ============================================================
// Generate and save loading arrangement
// ============================================================

export function generateAndSaveArrangement(
    planId: string
): Promise<LoadingPlanArrangement> {

    return apiClient.post<LoadingPlanArrangement>(
        `${arrangementUrl(planId)}/generate`,
        undefined,
        {
            fallbackMessage: 'Unable to generate loading arrangement',
            errorFactory: arrangementErrorFactory
        }
    )
}

// ============================================================
// Retrieve saved arrangement
// ============================================================

export function getSavedArrangement(
    planId: string
): Promise<LoadingPlanArrangement> {

    return apiClient.get<LoadingPlanArrangement>(
        arrangementUrl(planId),
        {
            fallbackMessage: 'Unable to retrieve saved arrangement',
            errorFactory: arrangementErrorFactory
        }
    )
}

// ============================================================
// Retrieve current arrangement
// ============================================================

export function getCurrentArrangement(
    planId: string
): Promise<LoadingPlanArrangement> {

    return apiClient.get<LoadingPlanArrangement>(
        `${arrangementUrl(planId)}/current`,
        {
            fallbackMessage: 'Unable to retrieve current arrangement',
            errorFactory: arrangementErrorFactory
        }
    )
}

// ============================================================
// Parse and validate saved preview snapshot
// ============================================================

export function parseArrangementPreview(
    arrangement: LoadingPlanArrangement
): LoadingPreviewResponse {

    if (arrangement.formatVersion !== 1) {

        throw new Error(
            `Unsupported arrangement format: ${arrangement.formatVersion}`
        )
    }

    const preview: unknown = JSON.parse(
        arrangement.previewSnapshot
    )

    if (
        typeof preview !== 'object' ||
        preview === null ||
        !('cargoSpaceId' in preview) ||
        typeof preview.cargoSpaceId !== 'string' ||
        !('status' in preview) ||
        !['VALID', 'INVALID', 'INDETERMINATE', 'NOT_PLACED']
            .includes(String(preview.status)) ||
        !('reason' in preview) ||
        typeof preview.reason !== 'string' ||
        !('placements' in preview) ||
        !Array.isArray(preview.placements)
    ) {

        throw new Error(
            'Saved arrangement has an invalid preview format'
        )
    }

    return preview as LoadingPreviewResponse
}

// ============================================================
// Parse and validate saved request snapshot
// ============================================================

export function parseArrangementRequest(
    arrangement: LoadingPlanArrangement
): LoadingPreviewRequest {

    const request: unknown = JSON.parse(
        arrangement.requestSnapshot
    )

    if (
        typeof request !== 'object' ||
        request === null ||
        !('cargoSpaceId' in request) ||
        typeof request.cargoSpaceId !== 'string' ||
        !('cargo' in request) ||
        !Array.isArray(request.cargo)
    ) {

        throw new Error(
            'Saved arrangement has an invalid request format'
        )
    }

    return request as LoadingPreviewRequest
}