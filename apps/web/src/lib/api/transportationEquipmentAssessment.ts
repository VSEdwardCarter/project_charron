import { apiClient } from './apiClient'

import type {
    GeographicCompatibilityPolicy
} from './geographicCompatibilityPolicy'

import type {
    ShipmentGeographicSequence,
    ShipmentGeographicSnapshot
} from './shipmentGeographicDiscovery'

import type {
    TransportationSequenceAssessment,
    TransportationStopReference,
    TransportationTravelPolicy
} from './transportationOpportunityAssessment'

// ============================================================
// Assessment outcomes
// ============================================================

export type EquipmentModeledCapacityStatus =
    | 'SATISFIES_MODELED_CONSTRAINTS'
    | 'EXCEEDS_MODELED_CONSTRAINTS'
    | 'INDETERMINATE'

export type EquipmentPayloadStatus =
    | 'FEASIBLE'
    | 'EXCEEDS_CAPACITY'
    | 'INDETERMINATE'

export type EquipmentSpatialStatus =
    | 'FITS'
    | 'DOES_NOT_FIT'
    | 'INDETERMINATE'

export type EquipmentCapacityBasis =
    'BASELINE_EQUIPMENT'

export type TransportationCargoScope =
    | 'PLANNED_SHIPMENTS_ONLY'
    | 'ADDITIONAL_CARGO_UNCONFIRMED'

export type EquipmentSpatialReason =
    | 'EMPTY_PLANNED_LOAD'
    | 'VALIDATED_ARRANGEMENT'
    | 'CARGO_SPACE_UNKNOWN'
    | 'CARGO_COMPOSITION_UNKNOWN'
    | 'CARGO_DIMENSIONS_UNKNOWN'
    | 'INDIVIDUAL_CARGO_EXCEEDS_SPACE'
    | 'KNOWN_CARGO_VOLUME_EXCEEDS_SPACE'
    | 'MODELED_UNIT_LIMIT'
    | 'COMPUTATION_LIMIT'
    | 'ARRANGEMENT_NOT_FOUND'
    | 'ARRANGEMENT_NOT_VALIDATED'
    | 'NUMERIC_LIMIT'

// ============================================================
// Loading transition evidence
// ============================================================

export type EquipmentLoadingTransitionStatus =
    | 'NO_RETAINED_CARGO'
    | 'RETAINED_POSITIONS_UNCHANGED'
    | 'RETAINED_POSITIONS_CHANGED'
    | 'INDETERMINATE'

export type EquipmentReconfigurationAssumption =
    | 'REQUIRED'
    | 'NOT_REQUIRED'
    | 'UNDETERMINED'

export type EquipmentCargoOrientation =
    | 'ORIGINAL'
    | 'ROTATED_90'

export type TransportationStopOperation =
    | 'PICKUP'
    | 'DELIVERY'

// ============================================================
// Exact canonical measurements
//
// Integer measurements are transmitted as decimal strings.
//
// Do not convert them directly to Number when performing
// exact comparisons or arithmetic.
// ============================================================

export type CanonicalIntegerMeasurement = string

// ============================================================
// Equipment and cargo space
// ============================================================

export interface EquipmentAssessmentCargoSpace {

    cargoSpaceId: string

    cargoSpaceName: string

    type: 'ENCLOSED' | 'OPEN_DECK' | null

    usableLengthMm: CanonicalIntegerMeasurement | null

    usableWidthMm: CanonicalIntegerMeasurement | null

    usableHeightMm: CanonicalIntegerMeasurement | null
}

export interface AssessmentEquipment {

    equipmentId: string

    equipmentName: string

    capacityBasis: EquipmentCapacityBasis

    availablePayloadGrams: CanonicalIntegerMeasurement | null

    cargoSpace: EquipmentAssessmentCargoSpace
}

// ============================================================
// Sequence-level payload evidence
// ============================================================

export interface EquipmentPayloadSummary {

    status: EquipmentPayloadStatus

    peakKnownWeightGrams: CanonicalIntegerMeasurement

    peakTotalWeightGrams: CanonicalIntegerMeasurement | null

    minimumRemainingPayloadGrams:
        CanonicalIntegerMeasurement | null

    overloadedStops: TransportationStopReference[]
}

// ============================================================
// Shipment cargo composition
// ============================================================

export interface AssessmentCargoLine {

    shipmentId: string

    shipmentCargoId: string

    cargoId: string

    quantity: number
}

// ============================================================
// Cargo state payload evidence
// ============================================================

export interface AssessmentPayloadState {

    status: EquipmentPayloadStatus

    knownWeightGrams: CanonicalIntegerMeasurement

    totalWeightGrams: CanonicalIntegerMeasurement | null

    remainingPayloadGrams:
        CanonicalIntegerMeasurement | null

    completeWeightInformation: boolean

    cargoLinesWithoutWeight: string[]
}

// ============================================================
// Validated modeled placement
// ============================================================

export interface AssessmentCargoPlacement {

    shipmentCargoId: string

    cargoId: string

    cargoSpaceId: string

    unitIndex: number

    xMm: CanonicalIntegerMeasurement

    yMm: CanonicalIntegerMeasurement

    zMm: CanonicalIntegerMeasurement

    orientation: EquipmentCargoOrientation
}

// ============================================================
// Cargo state spatial evidence
// ============================================================

export interface AssessmentSpatialState {

    status: EquipmentSpatialStatus

    reason: EquipmentSpatialReason

    explanation: string

    knownCargoVolumeCubicMm:
        CanonicalIntegerMeasurement

    availableVolumeCubicMm:
        CanonicalIntegerMeasurement | null

    completeCargoDimensions: boolean

    cargoLinesWithoutDimensions: string[]

    placements: AssessmentCargoPlacement[]
}

// ============================================================
// Combined cargo state
// ============================================================

export interface EquipmentAssessmentCargoState {

    shipmentsAboard: string[]

    shipmentsWithoutCargoComposition: string[]

    completeCargoComposition: boolean

    knownCargoQuantity: CanonicalIntegerMeasurement

    cargoLines: AssessmentCargoLine[]

    payload: AssessmentPayloadState

    spatial: AssessmentSpatialState
}

// ============================================================
// Retained cargo line evidence
// ============================================================

export interface AssessmentRetainedCargoLine {

    shipmentId: string

    shipmentCargoId: string

    cargoId: string

    quantity: number

    unchangedPositions: number

    changedPositions: number
}

// ============================================================
// Loading transition assessment
// ============================================================

export interface EquipmentLoadingTransition {

    status: EquipmentLoadingTransitionStatus

    retainedShipmentIds: string[]

    changedRetainedPositions: number | null

    unchangedRetainedPositions: number | null

    reconfigurationAssumption:
        EquipmentReconfigurationAssumption

    retainedLines: AssessmentRetainedCargoLine[]
}

// ============================================================
// Operational stop assessment
// ============================================================

export interface EquipmentAssessmentStop {

    stopReference: TransportationStopReference

    action: TransportationStopReference

    operation: TransportationStopOperation

    shipmentId: string

    locationId: string

    cargoAfter: EquipmentAssessmentCargoState

    transition: EquipmentLoadingTransition
}

// ============================================================
// Equipment assessment request
// ============================================================

export interface TransportationEquipmentAssessmentQuery {

    expectedReferenceDemandRevision: number

    candidateShipmentId: string

    expectedCandidateDemandRevision: number

    sequence: ShipmentGeographicSequence

    initialArrivalAt: string

    equipmentId: string

    cargoSpaceId: string
}

// ============================================================
// Integrated transportation equipment assessment
// ============================================================

export interface TransportationEquipmentAssessmentResult {

    referenceShipment: ShipmentGeographicSnapshot

    candidateShipment: ShipmentGeographicSnapshot

    sequence: ShipmentGeographicSequence

    initialArrivalAt: string

    scenarioBasisReference: string

    cargoScope: TransportationCargoScope

    equipment: AssessmentEquipment

    geographicPolicy: GeographicCompatibilityPolicy

    travelPolicy: TransportationTravelPolicy

    organizationHandlingProfileRevision: number

    locationHandlingProfileRevisions: Record<string, number>

    modeledCapacityStatus: EquipmentModeledCapacityStatus

    payload: EquipmentPayloadSummary

    spatialStatus: EquipmentSpatialStatus

    preliminaryAssessment: TransportationSequenceAssessment

    equipmentAssessment: TransportationSequenceAssessment

    initialCargoState: EquipmentAssessmentCargoState

    stops: EquipmentAssessmentStop[]
}

// ============================================================
// API operation
// ============================================================

export function assessTransportationEquipment(

    referenceShipmentId: string,

    query: TransportationEquipmentAssessmentQuery,

    signal?: AbortSignal

): Promise<TransportationEquipmentAssessmentResult> {

    validateDemandRevision(
        query.expectedReferenceDemandRevision
    )

    validateDemandRevision(
        query.expectedCandidateDemandRevision
    )

    if (referenceShipmentId === query.candidateShipmentId) {

        throw new Error(
            'Equipment assessment requires distinct shipments.'
        )
    }

    const parameters = new URLSearchParams({

        expectedReferenceDemandRevision:
            String(query.expectedReferenceDemandRevision),

        candidateShipmentId:
        query.candidateShipmentId,

        expectedCandidateDemandRevision:
            String(query.expectedCandidateDemandRevision),

        sequence:
        query.sequence,

        initialArrivalAt:
        query.initialArrivalAt,

        equipmentId:
        query.equipmentId,

        cargoSpaceId:
        query.cargoSpaceId
    })

    const path =
        `/api/shipments/${encodeURIComponent(referenceShipmentId)}` +
        '/transportation-opportunities/equipment-assessment' +
        `?${parameters.toString()}`

    return apiClient.get<TransportationEquipmentAssessmentResult>(

        path,

        {

            signal,

            fallbackMessage:
                'Unable to assess transportation equipment'
        }
    )
}

// ============================================================
// Revision validation
//
// The existing shipment API represents revisions numerically.
// Refuse to submit an imprecise JavaScript integer.
// ============================================================

function validateDemandRevision(revision: number): void {

    if (!Number.isSafeInteger(revision) || revision < 0) {

        throw new Error(

            'The shipment demand revision is invalid. ' +
            'Refresh the transportation opportunity.'
        )
    }
}