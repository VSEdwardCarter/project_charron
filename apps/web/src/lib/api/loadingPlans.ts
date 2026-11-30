import { apiClient } from './apiClient'

// ============================================================
// Loading plan contracts
// ============================================================

export interface LoadingPlan {
    id: string
    movementId: string
    equipmentId: string
    cargoSpaceId: string
    createdAt: string
    updatedAt: string
}

export interface CreateLoadingPlanRequest {
    equipmentId: string
    cargoSpaceId: string
}

// ============================================================
// Loading plan URL helper
// ============================================================

function movementLoadingPlansUrl(
    movementId: string
): string {

    return `/api/movements/${encodeURIComponent(movementId)}/loading-plans`
}

// ============================================================
// Create loading plan
// ============================================================

export function createLoadingPlan(
    movementId: string,
    request: CreateLoadingPlanRequest
): Promise<LoadingPlan> {

    return apiClient.post<LoadingPlan>(
        movementLoadingPlansUrl(movementId),
        request,
        {
            fallbackMessage: 'Unable to create loading plan'
        }
    )
}

// ============================================================
// Retrieve movement loading plans
// ============================================================

export function getMovementLoadingPlans(
    movementId: string
): Promise<LoadingPlan[]> {

    return apiClient.get<LoadingPlan[]>(
        movementLoadingPlansUrl(movementId),
        {
            fallbackMessage: 'Unable to retrieve movement loading plans'
        }
    )
}

// ============================================================
// Retrieve individual loading plan
// ============================================================

export function getLoadingPlan(
    planId: string
): Promise<LoadingPlan> {

    return apiClient.get<LoadingPlan>(
        `/api/loading-plans/${encodeURIComponent(planId)}`,
        {
            fallbackMessage: 'Unable to retrieve loading plan'
        }
    )
}