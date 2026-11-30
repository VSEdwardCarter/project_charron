import { apiClient } from './apiClient'

// ============================================================
// Equipment modification contracts
// ============================================================

export type EquipmentModificationType =
    | 'INSTALLATION'
    | 'REMOVAL'
    | 'REPLACEMENT'
    | 'ALTERATION'

export interface EquipmentModification {
    id: string
    equipmentId: string
    configurationId: string | null
    type: EquipmentModificationType
    description: string
    effectiveAt: string
    recordedAt: string
    removedAt: string | null
}

export interface RecordEquipmentModification {
    type: EquipmentModificationType
    description: string
    effectiveAt: string
}

// ============================================================
// Equipment modification URL
// ============================================================

function modificationsUrl(
    equipmentId: string
): string {

    return `/api/equipment/${encodeURIComponent(equipmentId)}/modifications`
}

// ============================================================
// Retrieve equipment modification history
// ============================================================

export function getEquipmentModifications(
    equipmentId: string
): Promise<EquipmentModification[]> {

    return apiClient.get<EquipmentModification[]>(
        modificationsUrl(equipmentId),
        {
            fallbackMessage: 'Failed to retrieve modifications'
        }
    )
}

// ============================================================
// Record equipment modification
// ============================================================

export function recordEquipmentModification(
    equipmentId: string,
    data: RecordEquipmentModification
): Promise<void> {

    return apiClient.postVoid(
        modificationsUrl(equipmentId),
        data,
        {
            fallbackMessage: 'Failed to record modification'
        }
    )
}

// ============================================================
// Remove equipment modification
// ============================================================

export function removeEquipmentModification(
    equipmentId: string,
    modificationId: string,
    effectiveAt: string
): Promise<void> {

    return apiClient.postVoid(
        `${modificationsUrl(equipmentId)}/${encodeURIComponent(modificationId)}/remove`,
        { effectiveAt },
        {
            fallbackMessage: 'Failed to remove modification'
        }
    )
}