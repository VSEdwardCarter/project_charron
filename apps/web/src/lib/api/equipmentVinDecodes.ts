import type { DecodedVehicle } from './vehicleVin'
import { apiClient } from './apiClient'

// ============================================================
// VIN decode snapshot contracts
// ============================================================

export interface VinDecodeAttribute {
    code: string | null
    variable: string | null
    value: string | null
    groupname: string | null
    [key: string]: unknown
}

export interface VinDecodeSnapshot {
    decodedVehicle: DecodedVehicle
    rawResponse: VinDecodeAttribute[]
}

// ============================================================
// Retrieve latest equipment VIN decode
// ============================================================

export function getLatestVinDecode(
    equipmentId: string
): Promise<VinDecodeSnapshot | null> {

    return apiClient.getNullable<VinDecodeSnapshot>(
        `/api/equipment/${encodeURIComponent(equipmentId)}/vin-decodes/latest`,
        {
            fallbackMessage: 'Failed to retrieve VIN information'
        }
    )
}