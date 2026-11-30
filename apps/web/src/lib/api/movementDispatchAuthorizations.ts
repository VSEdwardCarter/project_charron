import { apiClient } from './apiClient'

import {
    ApiError,
    type ApiErrorDetails
} from './apiError'

import type { DispatchAssessment } from './dispatchAssessment'

// ============================================================
// Authorization contracts
// ============================================================

export interface MovementDispatchAuthorization {
    id: string
    movementId: string
    manifestId: string
    authorizedBy: string
    operationalRevision: number
    authorizedAt: string
    remarks: string | null
}

export interface DispatchAuthorizationRequest {
    expectedManifestId: string
    authorizedBy: string
    expectedOperationalRevision: number
    remarks: string | null
}

export interface DispatchAuthorizationContext {
    movementId: string
    manifestId: string | null
    operationalRevision: number
    eligibleForAuthorization: boolean
    assessment: DispatchAssessment
}

// ============================================================
// Specialized authorization error
// ============================================================

export class DispatchAuthorizationApiError extends ApiError {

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

        this.name = 'DispatchAuthorizationApiError'
    }
}

function authorizationErrorFactory(
    details: ApiErrorDetails
): DispatchAuthorizationApiError {

    return new DispatchAuthorizationApiError(
        details.message,
        details.status,
        details.code,
        details.retryable,
        details.movementId
    )
}

// ============================================================
// Authorization URL helper
// ============================================================

function authorizationUrl(
    movementId: string
): string {

    return `/api/movements/${encodeURIComponent(movementId)}/dispatch-authorization`
}

// ============================================================
// Retrieve authorization review context
// ============================================================

export function getDispatchAuthorizationContext(
    movementId: string
): Promise<DispatchAuthorizationContext> {

    return apiClient.get<DispatchAuthorizationContext>(
        `${authorizationUrl(movementId)}/context`,
        {
            fallbackMessage:
                'Unable to retrieve dispatch authorization context',

            errorFactory:
            authorizationErrorFactory
        }
    )
}

// ============================================================
// Retrieve historical authorizations
// ============================================================

export function getDispatchAuthorizationHistory(
    movementId: string
): Promise<MovementDispatchAuthorization[]> {

    return apiClient.get<MovementDispatchAuthorization[]>(
        `${authorizationUrl(movementId)}/history`,
        {
            fallbackMessage:
                'Unable to retrieve dispatch authorization history',

            errorFactory:
            authorizationErrorFactory
        }
    )
}

// ============================================================
// Record dispatch authorization
// ============================================================

export function authorizeMovementDispatch(
    movementId: string,
    request: DispatchAuthorizationRequest
): Promise<MovementDispatchAuthorization> {

    return apiClient.post<MovementDispatchAuthorization>(
        authorizationUrl(movementId),
        request,
        {
            fallbackMessage:
                'Unable to authorize movement dispatch',

            errorFactory:
            authorizationErrorFactory
        }
    )
}