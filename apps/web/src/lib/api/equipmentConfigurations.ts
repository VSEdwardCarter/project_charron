import { apiClient } from './apiClient'

// ============================================================
// Equipment configuration contracts
// ============================================================

export interface EquipmentConfiguration {
    id: string
    equipmentId: string
    name: string
    active: boolean
    weightAdjustmentGrams: number | null
}

export interface EquipmentConfigurationInput {
    name: string
    active: boolean
}

// ============================================================
// Equipment capability contracts
// ============================================================

export const EQUIPMENT_CAPABILITIES = [
    'PROPULSION',
    'TOWING',
    'CARGO_TRANSPORT',
    'ENCLOSED_CARGO',
    'TEMPERATURE_CONTROL',
    'MATERIAL_HANDLING',
    'LIFTING',
] as const

export type EquipmentCapability =
    (typeof EQUIPMENT_CAPABILITIES)[number]

// ============================================================
// Equipment operating weight contracts
// ============================================================

export interface EquipmentOperatingWeights {
    equipmentId: string
    configurationId: string
    effectiveEmptyWeightGrams: number
    availablePayloadGrams: number
}

// ============================================================
// Configuration URL helpers
// ============================================================

function configurationsUrl(
    equipmentId: string
): string {

    return `/api/equipment/${encodeURIComponent(equipmentId)}/configurations`
}

function configurationUrl(
    equipmentId: string,
    configurationId: string
): string {

    return `${configurationsUrl(equipmentId)}/${encodeURIComponent(configurationId)}`
}

// ============================================================
// Retrieve equipment configurations
// ============================================================

export function getEquipmentConfigurations(
    equipmentId: string
): Promise<EquipmentConfiguration[]> {

    return apiClient.get<EquipmentConfiguration[]>(
        configurationsUrl(equipmentId),
        {
            fallbackMessage: 'Failed to retrieve configurations'
        }
    )
}

// ============================================================
// Create equipment configuration
// ============================================================

export function createEquipmentConfiguration(
    equipmentId: string,
    data: EquipmentConfigurationInput
): Promise<EquipmentConfiguration> {

    return apiClient.post<EquipmentConfiguration>(
        configurationsUrl(equipmentId),
        data,
        {
            fallbackMessage: 'Failed to create configuration'
        }
    )
}

// ============================================================
// Update equipment configuration
// ============================================================

export function updateEquipmentConfiguration(
    equipmentId: string,
    configurationId: string,
    data: EquipmentConfigurationInput
): Promise<EquipmentConfiguration> {

    return apiClient.put<EquipmentConfiguration>(
        configurationUrl(equipmentId, configurationId),
        data,
        {
            fallbackMessage: 'Failed to update configuration'
        }
    )
}

// ============================================================
// Retrieve configuration capabilities
// ============================================================

export function getConfigurationCapabilities(
    equipmentId: string,
    configurationId: string
): Promise<EquipmentCapability[]> {

    return apiClient.get<EquipmentCapability[]>(
        `${configurationUrl(equipmentId, configurationId)}/capabilities`,
        {
            fallbackMessage: 'Failed to retrieve configuration capabilities'
        }
    )
}

// ============================================================
// Add configuration capability
// ============================================================

export function addConfigurationCapability(
    equipmentId: string,
    configurationId: string,
    capability: EquipmentCapability
): Promise<void> {

    return apiClient.postVoid(
        `${configurationUrl(equipmentId, configurationId)}/capabilities`,
        { capability },
        {
            fallbackMessage: 'Failed to add configuration capability'
        }
    )
}

// ============================================================
// Remove configuration capability
// ============================================================

export function removeConfigurationCapability(
    equipmentId: string,
    configurationId: string,
    capability: EquipmentCapability
): Promise<void> {

    return apiClient.deleteVoid(
        `${configurationUrl(equipmentId, configurationId)}/capabilities/${encodeURIComponent(capability)}`,
        {
            fallbackMessage: 'Failed to remove configuration capability'
        }
    )
}

// ============================================================
// Update configuration weight adjustment
// ============================================================

export function updateConfigurationWeightAdjustment(
    equipmentId: string,
    configurationId: string,
    grams: number | null
): Promise<EquipmentConfiguration> {

    return apiClient.put<EquipmentConfiguration>(
        `${configurationUrl(equipmentId, configurationId)}/weight-adjustment`,
        { grams },
        {
            fallbackMessage: 'Failed to update configuration weight adjustment'
        }
    )
}

// ============================================================
// Retrieve configuration operating weights
// ============================================================

export function getConfigurationOperatingWeights(
    equipmentId: string,
    configurationId: string
): Promise<EquipmentOperatingWeights> {

    return apiClient.get<EquipmentOperatingWeights>(
        `${configurationUrl(equipmentId, configurationId)}/operating-weights`,
        {
            fallbackMessage: 'Unable to calculate operating weights'
        }
    )
}