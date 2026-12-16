import { apiClient } from './apiClient'

// ============================================================
// Cargo contracts
// ============================================================

export type CargoPackagingType =
    | 'UNKNOWN'
    | 'UNPACKAGED'
    | 'PALLETIZED'
    | 'CRATED'
    | 'CARTON'
    | 'CONTAINERIZED'
    | 'DRUM'
    | 'BAGGED'
    | 'OTHER'

export type CargoOrientationPolicy =
    | 'UNKNOWN'
    | 'FIXED_UPRIGHT'
    | 'ROTATABLE_UPRIGHT'

export interface CargoHandlingCharacteristics {
    packagingType: CargoPackagingType
    packagingEnclosed: boolean | null
    packagingPalletized: boolean | null
    stackable: boolean | null
    maxSupportedWeightGrams: number | null
    floorPlacementRequired: boolean | null
    orientationPolicy: CargoOrientationPolicy
}

export interface Cargo extends CargoHandlingCharacteristics {
    id: string
    name: string
    reference: string | null
    description: string | null
    weightGrams: number | null
    lengthMm: number | null
    widthMm: number | null
    heightMm: number | null
}

export interface CargoRegistrationData
    extends CargoHandlingCharacteristics {
    name: string
    reference: string | null
    description: string | null
    weightGrams: number | null
    lengthMm: number | null
    widthMm: number | null
    heightMm: number | null
}

// ============================================================
// Cargo operations
// ============================================================

export function getCargo(): Promise<Cargo[]> {

    return apiClient.get<Cargo[]>(
        '/api/cargo',
        {
            fallbackMessage: 'Unable to retrieve cargo'
        }
    )
}

export function registerCargo(
    data: CargoRegistrationData
): Promise<Cargo> {

    return apiClient.post<Cargo>(
        '/api/cargo',
        data,
        {
            fallbackMessage: 'Unable to register cargo'
        }
    )
}