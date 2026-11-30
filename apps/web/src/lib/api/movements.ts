import { apiClient } from './apiClient'

import {
    ApiError,
    type ApiErrorDetails
} from './apiError'

// ============================================================
// Movement contracts
// ============================================================

export type MovementStatus =
    | 'PLANNED'
    | 'DISPATCHED'
    | 'IN_TRANSIT'
    | 'COMPLETED'
    | 'CANCELLED'

export interface Movement {
    id: string
    reference: string
    origin: string
    destination: string
    plannedDeparture: string
    plannedArrival: string
    status: MovementStatus
    createdAt: string
    updatedAt: string
}

export interface MovementCreationRequest {
    reference: string
    origin: string
    destination: string
    plannedDeparture: string
    plannedArrival: string
}

export interface DispatchExecutionRequest {
    expectedAuthorizationId: string
    expectedOperationalRevision: number
}

export type MovementTransitionAction =
    | 'start'
    | 'complete'
    | 'cancel'

// ============================================================
// Specialized movement error
// ============================================================

export class MovementApiError extends ApiError {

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

        this.name = 'MovementApiError'
    }
}

function movementErrorFactory(
    details: ApiErrorDetails
): MovementApiError {

    return new MovementApiError(
        details.message,
        details.status,
        details.code,
        details.retryable,
        details.movementId
    )
}

// ============================================================
// Movement URL helper
// ============================================================

function movementUrl(
    movementId: string
): string {

    return `/api/movements/${encodeURIComponent(movementId)}`
}

// ============================================================
// Retrieve movements
// ============================================================

export function getMovements(): Promise<Movement[]> {

    return apiClient.get<Movement[]>(
        '/api/movements',
        {
            fallbackMessage: 'Unable to retrieve movements',
            errorFactory: movementErrorFactory
        }
    )
}

// ============================================================
// Retrieve individual movement
// ============================================================

export function getMovement(
    id: string
): Promise<Movement> {

    return apiClient.get<Movement>(
        movementUrl(id),
        {
            fallbackMessage: 'Unable to retrieve movement',
            errorFactory: movementErrorFactory
        }
    )
}

// ============================================================
// Create movement
// ============================================================

export function createMovement(
    request: MovementCreationRequest
): Promise<Movement> {

    return apiClient.post<Movement>(
        '/api/movements',
        request,
        {
            fallbackMessage: 'Unable to create movement',
            errorFactory: movementErrorFactory
        }
    )
}

// ============================================================
// Execute explicitly authorized dispatch
// ============================================================

export async function dispatchMovement(
    id: string,
    request: DispatchExecutionRequest
): Promise<Movement> {

    if (!id.trim()) {

        throw new Error(
            'Movement ID is required'
        )
    }

    if (!request.expectedAuthorizationId.trim()) {

        throw new Error(
            'Expected dispatch authorization ID is required'
        )
    }

    if (
        !Number.isSafeInteger(
            request.expectedOperationalRevision
        ) ||
        request.expectedOperationalRevision < 0
    ) {

        throw new Error(
            'Expected operational revision must be a nonnegative safe integer'
        )
    }

    return apiClient.post<Movement>(
        `${movementUrl(id)}/dispatch`,
        {
            expectedAuthorizationId:
            request.expectedAuthorizationId,

            expectedOperationalRevision:
            request.expectedOperationalRevision
        },
        {
            fallbackMessage: 'Unable to dispatch movement',
            errorFactory: movementErrorFactory
        }
    )
}

// ============================================================
// Non-dispatch lifecycle transitions
// ============================================================

function transitionMovement(
    id: string,
    action: MovementTransitionAction
): Promise<Movement> {

    return apiClient.post<Movement>(
        `${movementUrl(id)}/${action}`,
        undefined,
        {
            fallbackMessage: `Unable to ${action} movement`,
            errorFactory: movementErrorFactory
        }
    )
}

// ============================================================
// Start dispatched movement
// ============================================================

export function startMovement(
    id: string
): Promise<Movement> {

    return transitionMovement(
        id,
        'start'
    )
}

// ============================================================
// Complete in-transit movement
// ============================================================

export function completeMovement(
    id: string
): Promise<Movement> {

    return transitionMovement(
        id,
        'complete'
    )
}

// ============================================================
// Cancel movement
// ============================================================

export function cancelMovement(
    id: string
): Promise<Movement> {

    return transitionMovement(
        id,
        'cancel'
    )
}