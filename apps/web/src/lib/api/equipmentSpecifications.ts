import { apiClient } from './apiClient'

// ============================================================
// Equipment specification contracts
// ============================================================

export interface EquipmentSpecifications {
    lengthMm: number | null
    widthMm: number | null
    heightMm: number | null
    weightSpecificationsPresent: boolean
    emptyWeightGrams: number | null
    grossWeightRatingGrams: number | null
    ratedPayloadCapacityGrams: number | null
}

export type EquipmentSpecificationsInput =
    EquipmentSpecifications

// ============================================================
// Equipment specifications URL
// ============================================================

function specificationsUrl(
    equipmentId: string
): string {

    return `/api/equipment/${encodeURIComponent(equipmentId)}/specifications`
}

// ============================================================
// Retrieve equipment specifications
// ============================================================

export function getEquipmentSpecifications(
    equipmentId: string
): Promise<EquipmentSpecifications | null> {

    return apiClient.getNullable<EquipmentSpecifications>(
        specificationsUrl(equipmentId),
        {
            fallbackMessage: 'Failed to retrieve equipment specifications'
        }
    )
}

// ============================================================
// Save equipment specifications
// ============================================================

export function saveEquipmentSpecifications(
    equipmentId: string,
    specifications: EquipmentSpecificationsInput
): Promise<EquipmentSpecifications> {

    return apiClient.put<EquipmentSpecifications>(
        specificationsUrl(equipmentId),
        specifications,
        {
            fallbackMessage: 'Failed to save equipment specifications'
        }
    )
}