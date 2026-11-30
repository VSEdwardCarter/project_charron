import { apiClient } from './apiClient'

// ============================================================
// Equipment capability contracts
// ============================================================

export const equipmentCapabilityLabels = {
    PROPULSION: 'Propulsion',
    TOWING: 'Towing',
    CARGO_TRANSPORT: 'Cargo Transport',
    ENCLOSED_CARGO: 'Enclosed Cargo',
    TEMPERATURE_CONTROL: 'Temperature Control',
    MATERIAL_HANDLING: 'Material Handling',
    LIFTING: 'Lifting',
} as const

export type EquipmentCapability =
    keyof typeof equipmentCapabilityLabels

// ============================================================
// Equipment capability URL
// ============================================================

function capabilitiesUrl(
    equipmentId: string
): string {

    return `/api/equipment/${encodeURIComponent(equipmentId)}/capabilities`
}

// ============================================================
// Retrieve equipment capabilities
// ============================================================

export function getEquipmentCapabilities(
    equipmentId: string
): Promise<EquipmentCapability[]> {

    return apiClient.get<EquipmentCapability[]>(
        capabilitiesUrl(equipmentId),
        {
            fallbackMessage: 'Failed to retrieve capabilities'
        }
    )
}

// ============================================================
// Assign equipment capability
// ============================================================

export function addEquipmentCapability(
    equipmentId: string,
    capability: EquipmentCapability
): Promise<void> {

    return apiClient.postVoid(
        capabilitiesUrl(equipmentId),
        { capability },
        {
            fallbackMessage: 'Failed to assign capability'
        }
    )
}

// ============================================================
// Remove equipment capability
// ============================================================

export function removeEquipmentCapability(
    equipmentId: string,
    capability: EquipmentCapability
): Promise<void> {

    return apiClient.deleteVoid(
        `${capabilitiesUrl(equipmentId)}/${encodeURIComponent(capability)}`,
        {
            fallbackMessage: 'Failed to remove capability'
        }
    )
}