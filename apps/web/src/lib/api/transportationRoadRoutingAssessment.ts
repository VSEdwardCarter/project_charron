import { apiClient } from './apiClient'

import type {

    TransportationEquipmentAssessmentQuery,

    TransportationEquipmentAssessmentResult

} from './transportationEquipmentAssessment'

import type {

    TransportationSequenceAssessment,

    TransportationStopReference

} from './transportationOpportunityAssessment'

// ============================================================
// Routing outcomes
// ============================================================

export type RoadRoutingTransferStatus =
    | 'SUCCESS'
    | 'FAILURE'
    | 'NOT_ROUTED'

export type RoadRoutingFailureReason =
    | 'INVALID_REQUEST'
    | 'REQUEST_LIMIT_EXCEEDED'
    | 'CAPACITY_EXCEEDED'
    | 'INCOMPLETE_VEHICLE_PROFILE'
    | 'UNSUPPORTED_REQUEST'
    | 'OUTSIDE_COVERAGE'
    | 'NO_ROUTE_FOUND'
    | 'PROVIDER_REJECTED_REQUEST'
    | 'PROVIDER_UNAVAILABLE'
    | 'PROVIDER_TIMEOUT'
    | 'INVALID_PROVIDER_RESPONSE'

export type RoadRoutingNotRoutedReason =
    | 'SAME_OPERATIONAL_LOCATION'
    | 'COINCIDENT_COORDINATES'
    | 'PAYLOAD_EXCEEDS_CAPACITY'
    | 'INCOMPLETE_VEHICLE_PROFILE'
    | 'GROSS_WEIGHT_OUT_OF_RANGE'

export type RoadRoutingLimitation =
    | 'INCOMPLETE_VEHICLE_CHARACTERISTICS'
    | 'PROVIDER_VEHICLE_DEFAULTS'
    | 'REGIONAL_GRAPH_COVERAGE'
    | 'INCOMPLETE_ADMINISTRATIVE_DATA'
    | 'NO_LIVE_TRAFFIC'
    | 'NO_ELEVATION_DATA'
    | 'PARTIAL_CONDITIONAL_RESTRICTIONS'

// ============================================================
// Operating vehicle profile
// ============================================================

export interface RoadRoutingVehicleProfileInput {

    grossOperatingWeightGrams: number | null

    overallLengthMillimeters: number | null

    overallWidthMillimeters: number | null

    overallHeightMillimeters: number | null

    axleCount: number | null
}

export interface RoadRoutingVehicleProfile {

    grossOperatingWeightGrams: string | null

    overallLengthMillimeters: number | null

    overallWidthMillimeters: number | null

    overallHeightMillimeters: number | null

    axleCount: number | null

    completeCharacteristics: boolean
}

export interface TransportationRoadRoutingAssessmentRequest
    extends TransportationEquipmentAssessmentQuery {

    baselineProfile: RoadRoutingVehicleProfileInput
}

// ============================================================
// Provider provenance
// ============================================================

export interface RoadRoutingProvenance {

    provider: string

    providerVersion: string | null

    datasetReference: string | null

    calculatedAt: string
}

// ============================================================
// GeoJSON road geometry
//
// GeoJSON positions are longitude, latitude.
// ============================================================

export type RoadGeoJsonPosition = [
    longitude: number,
    latitude: number
]

export interface RoadGeoJsonLineString {

    type: 'LineString'

    coordinates: RoadGeoJsonPosition[]
}

export interface RoadGeoJsonProperties {

    departureAction: TransportationStopReference

    arrivalAction: TransportationStopReference

    grossOperatingWeightGrams: string | null

    distanceMeters: number

    travelDurationSeconds: number
}

export interface RoadGeoJsonFeature {

    type: 'Feature'

    geometry: RoadGeoJsonLineString

    properties: RoadGeoJsonProperties
}

// ============================================================
// Transfer-specific routing evidence
// ============================================================

export interface RoadRoutingTransfer {

    departureAction: TransportationStopReference

    arrivalAction: TransportationStopReference

    departureLocationId: string

    arrivalLocationId: string

    plannedShipmentsAboard: string[]

    status: RoadRoutingTransferStatus

    vehicleProfile: RoadRoutingVehicleProfile | null

    distanceMeters: number | null

    travelDurationSeconds: number | null

    feature: RoadGeoJsonFeature | null

    provenance: RoadRoutingProvenance | null

    limitations: RoadRoutingLimitation[]

    failureReason: RoadRoutingFailureReason | null

    notRoutedReason: RoadRoutingNotRoutedReason | null
}

export interface ShipmentSequenceRoadRoutingAssessment {

    baselineProfile: RoadRoutingVehicleProfile

    transfers: RoadRoutingTransfer[]
}

// ============================================================
// Combined road-based transportation assessment
// ============================================================

export interface TransportationRoadRoutingAssessmentResult {

    equipmentAssessment: TransportationEquipmentAssessmentResult

    roadRoutingAssessment: ShipmentSequenceRoadRoutingAssessment

    roadTemporalAssessment: TransportationSequenceAssessment
}

// ============================================================
// API operation
// ============================================================

export function assessTransportationRoadRouting(

    referenceShipmentId: string,

    request: TransportationRoadRoutingAssessmentRequest,

    signal?: AbortSignal

): Promise<TransportationRoadRoutingAssessmentResult> {

    validateDemandRevision(
        request.expectedReferenceDemandRevision
    )

    validateDemandRevision(
        request.expectedCandidateDemandRevision
    )

    if (referenceShipmentId === request.candidateShipmentId) {

        throw new Error(
            'Road routing requires distinct shipments.'
        )
    }

    validateProfile(request.baselineProfile)

    const path =

        `/api/shipments/${encodeURIComponent(referenceShipmentId)}`

        + '/transportation-opportunities/equipment-assessment'

        + '/road-routing'

    return apiClient.post<TransportationRoadRoutingAssessmentResult>(

        path,

        request,

        {

            signal,

            fallbackMessage:
                'Unable to calculate transportation road routes'
        }
    )
}

// ============================================================
// Canonical numeric validation
// ============================================================

function validateDemandRevision(revision: number): void {

    if (!Number.isSafeInteger(revision) || revision < 0) {

        throw new Error(

            'The shipment demand revision is invalid. ' +

            'Refresh the transportation opportunity.'
        )
    }
}

function validatePositiveInteger(

    value: number | null,

    name: string

): void {

    if (value === null) {

        return
    }

    if (!Number.isSafeInteger(value) || value <= 0) {

        throw new Error(
            `${name} must be a positive, safely representable integer.`
        )
    }
}

function validateProfile(
    profile: RoadRoutingVehicleProfileInput
): void {

    validatePositiveInteger(

        profile.grossOperatingWeightGrams,

        'Baseline operating weight'
    )

    validatePositiveInteger(

        profile.overallLengthMillimeters,

        'Overall length'
    )

    validatePositiveInteger(

        profile.overallWidthMillimeters,

        'Overall width'
    )

    validatePositiveInteger(

        profile.overallHeightMillimeters,

        'Overall height'
    )

    validatePositiveInteger(

        profile.axleCount,

        'Axle count'
    )

    if (

        profile.axleCount !== null &&

        profile.axleCount > 2147483647

    ) {

        throw new Error(
            'Axle count exceeds the supported integer range.'
        )
    }
}