import { apiClient } from './apiClient'

// ============================================================
// Equipment cargo space contracts
// ============================================================

export type CargoSpaceType =
    | 'ENCLOSED'
    | 'OPEN_DECK'

export interface EquipmentCargoSpace {
    id: string
    equipmentId: string
    name: string
    type: CargoSpaceType
    usableLengthMm: number
    usableWidthMm: number
    usableHeightMm: number | null
}

export interface CreateEquipmentCargoSpaceInput {
    name: string
    type: CargoSpaceType
    usableLengthMm: number
    usableWidthMm: number
    usableHeightMm: number | null
}

export const cargoSpaceTypeLabels: Record<CargoSpaceType, string> = {
    ENCLOSED: 'Enclosed Cargo Space',
    OPEN_DECK: 'Open Deck',
}

// ============================================================
// Cargo space URL
// ============================================================

function cargoSpacesUrl(
    equipmentId: string
): string {

    return `/api/equipment/${encodeURIComponent(equipmentId)}/cargo-spaces`
}

// ============================================================
// Retrieve equipment cargo spaces
// ============================================================

export function getEquipmentCargoSpaces(
    equipmentId: string,
    signal?: AbortSignal
): Promise<EquipmentCargoSpace[]> {

    return apiClient.get<EquipmentCargoSpace[]>(
        cargoSpacesUrl(equipmentId),
        {
            signal,
            fallbackMessage: 'Failed to retrieve cargo spaces'
        }
    )
}

// ============================================================
// Create equipment cargo space
// ============================================================

export function createEquipmentCargoSpace(
    equipmentId: string,
    data: CreateEquipmentCargoSpaceInput
): Promise<EquipmentCargoSpace> {

    return apiClient.post<EquipmentCargoSpace>(
        cargoSpacesUrl(equipmentId),
        data,
        {
            fallbackMessage: 'Failed to create cargo space'
        }
    )
}