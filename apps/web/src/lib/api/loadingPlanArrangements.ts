import { apiClient } from './apiClient'

import {
    ApiError,
    type ApiErrorDetails
} from './apiError'

import type {
    LoadingPreviewRequest,
    LoadingPreviewResponse,
    LoadingPreviewStatus,
    LoadingPayloadFeasibility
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

function isRecord(
    value: unknown
): value is Record<string, unknown> {

    return typeof value === 'object' &&
        value !== null &&
        !Array.isArray(value)
}

function isNonNegativeInteger(
    value: unknown
): value is number {

    return typeof value === 'number' &&
        Number.isSafeInteger(value) &&
        value >= 0
}

function isDecimalWeight(
    value: unknown
): value is string {

    return typeof value === 'string' &&
        /^(0|[1-9]\d*)$/.test(value)
}

function isNullablePayloadWeight(
    value: unknown
): boolean {

    return value === null ||
        isNonNegativeInteger(value)
}

function isPayloadFeasibility(
    value: unknown
): value is LoadingPayloadFeasibility {

    if (!isRecord(value)) {
        return false
    }

    if (
        typeof value.status !== 'string' ||
        !['FEASIBLE', 'EXCEEDS_CAPACITY', 'INDETERMINATE']
            .includes(value.status) ||
        !isDecimalWeight(value.knownWeightGrams) ||
        (
            value.totalWeightGrams !== null &&
            !isDecimalWeight(value.totalWeightGrams)
        ) ||
        !isNonNegativeInteger(value.unknownWeightLines) ||
        !isNullablePayloadWeight(value.availablePayloadGrams) ||
        !isNullablePayloadWeight(value.remainingPayloadGrams) ||
        typeof value.reason !== 'string' ||
        value.capacityBasis !== 'BASELINE_EQUIPMENT'
    ) {
        return false
    }

    if (value.unknownWeightLines === 0) {

        if (
            value.totalWeightGrams !==
            value.knownWeightGrams
        ) {
            return false
        }

    } else if (value.totalWeightGrams !== null) {

        return false
    }

    if (value.status === 'FEASIBLE') {

        if (
            value.unknownWeightLines !== 0 ||
            value.totalWeightGrams === null ||
            value.availablePayloadGrams === null ||
            value.remainingPayloadGrams === null
        ) {
            return false
        }
    }

    return true
}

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
        !Array.isArray(preview.placements) ||
        !('spatialStatus' in preview) ||
        typeof preview.spatialStatus !== 'string' ||
        ![
            'VALID',
            'INVALID',
            'INDETERMINATE',
            'NOT_PLACED',
            'NOT_EVALUATED'
        ].includes(preview.spatialStatus) ||
        !('payloadFeasibility' in preview) ||
        !isPayloadFeasibility(preview.payloadFeasibility)
    ) {

        throw new Error(
            'Saved arrangement has an invalid preview format'
        )
    }

    const payload = preview.payloadFeasibility

    if (preview.status !== arrangement.status) {

        throw new Error(
            'Saved arrangement status is inconsistent'
        )
    }

    if (
        preview.status === 'VALID' &&
        (
            preview.spatialStatus !== 'VALID' ||
            payload.status !== 'FEASIBLE'
        )
    ) {

        throw new Error(
            'Valid arrangement has inconsistent feasibility results'
        )
    }

    if (
        payload.status === 'EXCEEDS_CAPACITY' &&
        (
            preview.status !== 'INVALID' ||
            preview.spatialStatus !== 'NOT_EVALUATED'
        )
    ) {

        throw new Error(
            'Overloaded arrangement has inconsistent feasibility results'
        )
    }

    if (
        preview.spatialStatus === 'VALID' &&
        payload.status === 'INDETERMINATE' &&
        preview.status !== 'INDETERMINATE'
    ) {

        throw new Error(
            'Arrangement has unresolved payload feasibility'
        )
    }

    if (
        preview.spatialStatus !== 'VALID' &&
        preview.placements.length !== 0
    ) {

        throw new Error(
            'Arrangement contains unvalidated cargo placements'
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