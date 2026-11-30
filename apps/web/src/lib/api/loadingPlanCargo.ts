import { apiClient } from './apiClient'

// ============================================================
// Loading plan cargo contracts
// ============================================================

export interface LoadingPlanCargo {
    id: string
    loadingPlanId: string
    cargoId: string
    quantity: number
    createdAt: string
    updatedAt: string
}

export interface AddLoadingPlanCargoRequest {
    cargoId: string
    quantity: number
}

export interface UpdateLoadingPlanCargoRequest {
    quantity: number
}

// ============================================================
// Loading plan cargo URL helpers
// ============================================================

function loadingPlanCargoUrl(
    planId: string
): string {

    return `/api/loading-plans/${encodeURIComponent(planId)}/cargo`
}

function cargoLineUrl(
    planId: string,
    cargoLineId: string
): string {

    return `${loadingPlanCargoUrl(planId)}/${encodeURIComponent(cargoLineId)}`
}

// ============================================================
// Add cargo to loading plan
// ============================================================

export function addLoadingPlanCargo(
    planId: string,
    request: AddLoadingPlanCargoRequest
): Promise<LoadingPlanCargo> {

    return apiClient.post<LoadingPlanCargo>(
        loadingPlanCargoUrl(planId),
        request,
        {
            fallbackMessage: 'Unable to add cargo to loading plan'
        }
    )
}

// ============================================================
// Retrieve loading plan cargo
// ============================================================

export function getLoadingPlanCargo(
    planId: string
): Promise<LoadingPlanCargo[]> {

    return apiClient.get<LoadingPlanCargo[]>(
        loadingPlanCargoUrl(planId),
        {
            fallbackMessage: 'Unable to retrieve loading plan cargo'
        }
    )
}

// ============================================================
// Update loading plan cargo quantity
// ============================================================

export function updateLoadingPlanCargoQuantity(
    planId: string,
    cargoLineId: string,
    quantity: number
): Promise<LoadingPlanCargo> {

    return apiClient.put<LoadingPlanCargo>(
        cargoLineUrl(planId, cargoLineId),
        { quantity },
        {
            fallbackMessage: 'Unable to update loading plan cargo quantity'
        }
    )
}

// ============================================================
// Remove cargo from loading plan
// ============================================================

export function removeLoadingPlanCargo(
    planId: string,
    cargoLineId: string
): Promise<void> {

    return apiClient.deleteVoid(
        cargoLineUrl(planId, cargoLineId),
        {
            fallbackMessage: 'Unable to remove cargo from loading plan'
        }
    )
}