import { apiClient } from './apiClient'

// ============================================================
// Shipment lifecycle
// ============================================================

export type ShipmentStatus =
    | 'PENDING'
    | 'CANCELLED'

// ============================================================
// Shipment cargo contracts
// ============================================================

export interface ShipmentCargoRequest {

    cargoId: string
    quantity: number
}

export interface ShipmentCargoLine
    extends ShipmentCargoRequest {

    id: string
}

// ============================================================
// Shipment demand contracts
// ============================================================

export interface ShipmentDemandData {

    reference: string

    originLocationId: string
    destinationLocationId: string

    availableForPickupAt: string
    deliveryWindowStart: string
    deliveryWindowEnd: string

    cargo: ShipmentCargoRequest[]
}

// ============================================================
// Persisted shipment
// ============================================================

export interface Shipment
    extends Omit<ShipmentDemandData, 'cargo'> {

    id: string

    status: ShipmentStatus

    demandRevision: number

    cargo: ShipmentCargoLine[]

    createdAt: string
    updatedAt: string
}

// ============================================================
// Revision-controlled commands
// ============================================================

export interface ShipmentModificationData {

    expectedDemandRevision: number

    demand: ShipmentDemandData
}

export interface ShipmentCancellationData {

    expectedDemandRevision: number
}

// ============================================================
// Shipment pagination
// ============================================================

export const MAX_SHIPMENT_PAGE_SIZE = 100

export interface ShipmentPageOptions {

    status?: ShipmentStatus

    reference?: string

    limit?: number
    offset?: number

    signal?: AbortSignal
}

// ============================================================
// Shipment retrieval
// ============================================================

export function getShipments(
    options: ShipmentPageOptions = {}
): Promise<Shipment[]> {

    const query = new URLSearchParams({

        limit: String(options.limit ?? 50),

        offset: String(options.offset ?? 0)
    })

    if (options.status !== undefined) {

        query.set(
            'status',
            options.status
        )
    }

    if (options.reference?.trim()) {

        query.set(
            'reference',
            options.reference.trim()
        )
    }

    return apiClient.get<Shipment[]>(
        `/api/shipments?${query.toString()}`,
        {
            signal: options.signal,

            fallbackMessage:
                'Unable to retrieve shipments'
        }
    )
}

export function getShipment(
    shipmentId: string,
    signal?: AbortSignal
): Promise<Shipment> {

    return apiClient.get<Shipment>(
        `/api/shipments/${encodeURIComponent(shipmentId)}`,
        {
            signal,

            fallbackMessage:
                'Unable to retrieve shipment'
        }
    )
}

// ============================================================
// Shipment registration
// ============================================================

export function registerShipment(
    data: ShipmentDemandData
): Promise<Shipment> {

    return apiClient.post<Shipment>(
        '/api/shipments',
        data,
        {
            fallbackMessage:
                'Unable to register shipment'
        }
    )
}

// ============================================================
// Shipment modification
// ============================================================

export function modifyShipment(
    shipmentId: string,
    data: ShipmentModificationData
): Promise<Shipment> {

    return apiClient.put<Shipment>(
        `/api/shipments/${encodeURIComponent(shipmentId)}`,
        data,
        {
            fallbackMessage:
                'Unable to modify shipment'
        }
    )
}

// ============================================================
// Shipment cancellation
// ============================================================

export function cancelShipment(
    shipmentId: string,
    data: ShipmentCancellationData
): Promise<Shipment> {

    return apiClient.post<Shipment>(
        `/api/shipments/${encodeURIComponent(shipmentId)}/cancel`,
        data,
        {
            fallbackMessage:
                'Unable to cancel shipment'
        }
    )
}