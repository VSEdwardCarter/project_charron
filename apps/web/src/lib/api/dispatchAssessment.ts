import { apiClient } from './apiClient'

// ============================================================
// Dispatch assessment contracts
// ============================================================

export type DispatchFindingSeverity =
    | 'INFO'
    | 'WARNING'
    | 'BLOCKER'

export interface DispatchFinding {
    code: string
    severity: DispatchFindingSeverity
    description: string
}

export interface DispatchAssessment {
    movementId: string
    findings: DispatchFinding[]
}

// ============================================================
// Retrieve dispatch readiness assessment
// ============================================================

export function getDispatchAssessment(
    movementId: string
): Promise<DispatchAssessment> {

    return apiClient.get<DispatchAssessment>(
        `/api/movements/${encodeURIComponent(movementId)}/dispatch-assessment`,
        {
            fallbackMessage: 'Unable to assess movement'
        }
    )
}