import { apiClient } from './apiClient'

// ============================================================
// Decoded vehicle contract
// ============================================================

export interface DecodedVehicle {
    vin: string
    errorCode: string | null
    errorText: string | null
    manufacturer: string | null
    make: string | null
    model: string | null
    modelYear: number | null
    trim: string | null
    vehicleType: string | null
    bodyClass: string | null
    engineManufacturer: string | null
    engineModel: string | null
    engineConfiguration: string | null
    engineCylinders: number | null
    displacementLiters: number | null
    engineHorsepower: number | null
    fuelType: string | null
    transmission: string | null
    driveType: string | null
    gvwrClass: string | null
}

// ============================================================
// Decode vehicle identification number
// ============================================================

export function decodeVehicleVin(
    vin: string
): Promise<DecodedVehicle> {

    return apiClient.get<DecodedVehicle>(
        `/api/vehicles/decode/${encodeURIComponent(vin)}`,
        {
            fallbackMessage: 'VIN decoding failed'
        }
    )
}