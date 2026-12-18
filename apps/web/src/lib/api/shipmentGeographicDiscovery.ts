import { apiClient } from './apiClient'

import type {
    GeographicCompatibilityPolicy
} from './geographicCompatibilityPolicy'

// ============================================================
// Transportation patterns
// ============================================================

export type GeographicTransportationPattern =
    | 'CONSOLIDATED'
    | 'SEQUENTIAL'

// ============================================================
// Transportation sequences
//
// FIRST represents the reference shipment.
// SECOND represents the candidate shipment.
// ============================================================

export type ShipmentGeographicSequence =
    | 'FIRST_PICKUP_SECOND_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY'
    | 'FIRST_PICKUP_SECOND_PICKUP_SECOND_DELIVERY_FIRST_DELIVERY'
    | 'SECOND_PICKUP_FIRST_PICKUP_FIRST_DELIVERY_SECOND_DELIVERY'
    | 'SECOND_PICKUP_FIRST_PICKUP_SECOND_DELIVERY_FIRST_DELIVERY'
    | 'FIRST_PICKUP_FIRST_DELIVERY_SECOND_PICKUP_SECOND_DELIVERY'
    | 'SECOND_PICKUP_SECOND_DELIVERY_FIRST_PICKUP_FIRST_DELIVERY'

// ============================================================
// Geographic compatibility evaluation
// ============================================================

export type GeographicCompatibilityStatus =
    | 'SATISFIES_POLICY'
    | 'VIOLATES_POLICY'
    | 'UNEVALUABLE'
    | 'UNCONFIGURED'

export type GeographicCompatibilityCriterion =
    | 'MAXIMUM_ADDITIONAL_DISTANCE'
    | 'MAXIMUM_RELATIVE_DISTANCE_INCREASE'
    | 'MINIMUM_CONSOLIDATION_DISTANCE_REDUCTION'
    | 'MAXIMUM_EMPTY_TRANSFER_DISTANCE'

export type GeographicCriterionStatus =
    | 'SATISFIED'
    | 'VIOLATED'
    | 'UNCONFIGURED'
    | 'NOT_APPLICABLE'
    | 'UNEVALUABLE'

export interface GeographicCriterionEvaluation {

    criterion: GeographicCompatibilityCriterion

    status: GeographicCriterionStatus

    configuredValue: number | null

    actualValue: number | null
}

// ============================================================
// Shipment geographic snapshots
// ============================================================

export interface ShipmentGeographicEndpoint {

    locationId: string

    latitude: number

    longitude: number

    locationUpdatedAt: string
}

export interface ShipmentGeographicSnapshot {

    shipmentId: string

    reference: string

    demandRevision: number

    origin: ShipmentGeographicEndpoint

    destination: ShipmentGeographicEndpoint

    availableForPickupAt: string

    deliveryWindowStart: string

    deliveryWindowEnd: string
}

// ============================================================
// Geographic relationships
// ============================================================

export interface ShipmentGeographicRelationship {

    firstShipmentDistanceMeters: number

    secondShipmentDistanceMeters: number

    originSeparationMeters: number

    destinationSeparationMeters: number

    firstOriginToSecondDestinationMeters: number

    firstDestinationToSecondOriginMeters: number
}

// ============================================================
// Transportation sequence assessments
// ============================================================

export interface ShipmentGeographicSequenceEvaluation {

    sequence: ShipmentGeographicSequence

    pattern: GeographicTransportationPattern

    status: GeographicCompatibilityStatus

    estimatedIndependentDistanceMeters: number

    estimatedSequenceDistanceMeters: number

    estimatedEmptyTransferDistanceMeters: number

    estimatedDistanceReductionMeters: number

    estimatedDistanceReductionFraction: number | null

    criteria: GeographicCriterionEvaluation[]
}

// ============================================================
// Candidate opportunities
// ============================================================

export interface ShipmentGeographicCandidate {

    shipment: ShipmentGeographicSnapshot

    relationship: ShipmentGeographicRelationship

    representativeSequence: ShipmentGeographicSequence

    status: GeographicCompatibilityStatus

    sequences: ShipmentGeographicSequenceEvaluation[]
}

// ============================================================
// Complete candidate population statistics
// ============================================================

export interface GeographicDiscoveryStatusCounts {

    satisfiesPolicy: number

    violatesPolicy: number

    unevaluable: number

    unconfigured: number
}

// ============================================================
// Discovery query and response
// ============================================================

export const GEOGRAPHIC_DISCOVERY_DEFAULT_PAGE_SIZE = 25

export const GEOGRAPHIC_DISCOVERY_MAX_PAGE_SIZE = 100

export interface ShipmentGeographicDiscoveryQuery {

    windowStart: string

    windowEnd: string

    pattern: GeographicTransportationPattern

    limit?: number

    offset?: number
}

export interface ShipmentGeographicDiscoveryResult {

    referenceShipment: ShipmentGeographicSnapshot

    policy: GeographicCompatibilityPolicy

    windowStart: string

    windowEnd: string

    pattern: GeographicTransportationPattern

    totalCandidates: number

    statusCounts: GeographicDiscoveryStatusCounts

    limit: number

    offset: number

    candidates: ShipmentGeographicCandidate[]
}

// ============================================================
// API operations
// ============================================================

export function discoverShipmentGeography(

    shipmentId: string,

    query: ShipmentGeographicDiscoveryQuery,

    signal?: AbortSignal

): Promise<ShipmentGeographicDiscoveryResult> {

    const parameters = new URLSearchParams({

        windowStart: query.windowStart,

        windowEnd: query.windowEnd,

        pattern: query.pattern,

        limit: String(
            query.limit ??
            GEOGRAPHIC_DISCOVERY_DEFAULT_PAGE_SIZE
        ),

        offset: String(query.offset ?? 0)
    })

    const path =
        `/api/shipments/${encodeURIComponent(shipmentId)}` +
        `/geographic-discovery?${parameters.toString()}`

    return apiClient.get<ShipmentGeographicDiscoveryResult>(

        path,

        {
            signal,

            fallbackMessage:
                'Unable to discover geographic shipment opportunities'
        }
    )
}