import { apiClient } from './apiClient'

// ============================================================
// Movement equipment contracts
// ============================================================

export type MovementEquipmentRole =
    | 'POWER_UNIT'
    | 'CARGO_CARRIER'
    | 'SUPPORT'

export interface MovementEquipmentAssignment {
    id: string
    movementId: string
    equipmentId: string
    role: MovementEquipmentRole
    assignedAt: string
}

export interface MovementEquipmentAssignmentRequest {
    equipmentId: string
    role: MovementEquipmentRole
}

// ============================================================
// Movement equipment URL
// ============================================================

function movementEquipmentUrl(
    movementId: string
): string {

    return `/api/movements/${encodeURIComponent(movementId)}/equipment`
}

// ============================================================
// Retrieve movement equipment assignments
// ============================================================

export function getMovementEquipment(
    movementId: string
): Promise<MovementEquipmentAssignment[]> {

    return apiClient.get<MovementEquipmentAssignment[]>(
        movementEquipmentUrl(movementId),
        {
            fallbackMessage: 'Unable to retrieve movement equipment'
        }
    )
}

// ============================================================
// Assign equipment to a movement
// ============================================================

export function assignMovementEquipment(
    movementId: string,
    request: MovementEquipmentAssignmentRequest
): Promise<MovementEquipmentAssignment> {

    return apiClient.post<MovementEquipmentAssignment>(
        movementEquipmentUrl(movementId),
        request,
        {
            fallbackMessage: 'Unable to assign equipment'
        }
    )
}