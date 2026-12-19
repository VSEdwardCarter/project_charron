import type { Equipment } from '../models/equipment'
import { apiClient } from './apiClient'

// ============================================================
// Equipment registration contract
// ============================================================

export interface EquipmentRegistrationData {
    name: string
    category: Equipment['category']
    vin: string | null
}

// ============================================================
// Equipment operations
// ============================================================

export function getEquipment(
    signal?: AbortSignal
): Promise<Equipment[]> {

    return apiClient.get<Equipment[]>(
        '/api/equipment',
        {
            signal,
            fallbackMessage: 'Failed to retrieve equipment'
        }
    )
}

export function registerEquipment(
    data: EquipmentRegistrationData
): Promise<Equipment> {

    return apiClient.post<Equipment>(
        '/api/equipment',
        data,
        {
            fallbackMessage: 'Failed to register equipment'
        }
    )
}