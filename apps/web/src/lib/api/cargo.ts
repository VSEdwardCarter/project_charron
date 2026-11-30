import { apiClient } from './apiClient'

// ============================================================
// Cargo contracts
// ============================================================

export interface Cargo {
    id: string
    name: string
    reference: string | null
    description: string | null
    weightGrams: number | null
    lengthMm: number | null
    widthMm: number | null
    heightMm: number | null
}

export interface CargoRegistrationData {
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