import { apiClient } from './apiClient'

import {
    GEOGRAPHIC_DISCOVERY_DEFAULT_PAGE_SIZE,

    type GeographicTransportationPattern,
    type GeographicCompatibilityStatus,
    type GeographicDiscoveryStatusCounts,

    type ShipmentGeographicSequence,
    type ShipmentGeographicSnapshot,
    type ShipmentGeographicRelationship,
    type ShipmentGeographicSequenceEvaluation,

    type ShipmentGeographicDiscoveryQuery,
    type ShipmentGeographicDiscoveryResult

} from './shipmentGeographicDiscovery'

import type {
    GeographicCompatibilityPolicy
} from './geographicCompatibilityPolicy'

// ============================================================
// Temporal assessment contracts
// ============================================================

export type TransportationTemporalStatus =
    | 'ROBUSTLY_FEASIBLE'
    | 'CONDITIONALLY_FEASIBLE'
    | 'INFEASIBLE'
    | 'UNEVALUABLE'

export type TransportationScheduleStatus =
    | 'SATISFIES_WINDOWS'
    | 'VIOLATES_WINDOWS'

export type TransportationStopReference =
    | 'FIRST_PICKUP'
    | 'SECOND_PICKUP'
    | 'FIRST_DELIVERY'
    | 'SECOND_DELIVERY'

// ============================================================
// Canonical duration ranges
// ============================================================

export interface TransportationDurationRange {

    minimumSeconds: number

    maximumSeconds: number
}

// ============================================================
// Handling estimation contracts
// ============================================================

export type TransportationHandlingActivity =
    | 'LOCATION_PROCESSING'
    | 'UNLOADING'
    | 'LOAD_RECONFIGURATION'
    | 'LOADING'

export type TransportationHandlingSource =
    | 'ORGANIZATION_PROVIDED'
    | 'CHARRON_ESTIMATED'
    | 'HISTORICALLY_DERIVED'

export type TransportationHandlingResolutionLevel =
    | 'LOCATION_SPECIFIC'
    | 'ORGANIZATION_DEFAULT'
    | 'FALLBACK'

export interface TransportationHandlingEstimate {

    activity: TransportationHandlingActivity

    duration: TransportationDurationRange

    source: TransportationHandlingSource

    resolutionLevel: TransportationHandlingResolutionLevel

    basisReference: string
}

export interface TransportationStop {

    stopReference: TransportationStopReference

    shipmentId: string

    locationId: string

    requiredActivities: TransportationHandlingActivity[]

    undeterminedActivities: TransportationHandlingActivity[]

    knownHandlingDuration: TransportationDurationRange

    handlingActivities: TransportationHandlingEstimate[]
}

// ============================================================
// Travel estimation contracts
// ============================================================

export type TransportationTravelSource =
    | 'OPERATOR_PROVIDED'
    | 'GEOGRAPHIC_APPROXIMATION'
    | 'ROUTING_ESTIMATE'
    | 'HISTORICAL_ESTIMATE'

export interface TransportationTravelEstimate {

    duration: TransportationDurationRange

    source: TransportationTravelSource

    basisReference: string
}

export interface TransportationTransfer {

    departureStopReference: TransportationStopReference

    arrivalStopReference: TransportationStopReference

    estimate: TransportationTravelEstimate | null
}

export interface TransportationTravelPolicy {

    policyRevision: number

    persisted: boolean

    basisReference: string
}

// ============================================================
// Schedule estimation contracts
// ============================================================

export interface TransportationScheduleStop {

    stopReference: TransportationStopReference

    arrivalAt: string

    serviceStartAt: string

    serviceCompletionAt: string

    waitingSeconds: number

    handlingSeconds: number

    latenessSeconds: number

    satisfiesServiceWindow: boolean
}

export interface TransportationScheduleScenario {

    initialArrivalAt: string

    finalCompletionAt: string

    status: TransportationScheduleStatus

    violatedStopCount: number

    elapsedSeconds: number

    travelSeconds: number

    handlingSeconds: number

    waitingSeconds: number

    stops: TransportationScheduleStop[]
}

export interface TransportationSchedule {

    elapsedDuration: TransportationDurationRange

    maximumLateness: TransportationDurationRange

    minimumDurationScenario: TransportationScheduleScenario

    maximumDurationScenario: TransportationScheduleScenario
}

// ============================================================
// Missing estimation information
// ============================================================

export interface MissingTransportationHandlingEstimate {

    stopReference: TransportationStopReference

    activity: TransportationHandlingActivity
}

export interface UndeterminedTransportationHandlingActivity {

    stopReference: TransportationStopReference

    activity: TransportationHandlingActivity
}

export interface MissingTransportationTransferEstimate {

    departureStopReference: TransportationStopReference

    arrivalStopReference: TransportationStopReference
}

// ============================================================
// Individual transportation sequence assessments
// ============================================================

export interface TransportationSequenceAssessment {

    sequence: ShipmentGeographicSequence

    geographicAssessment: ShipmentGeographicSequenceEvaluation

    temporalStatus: TransportationTemporalStatus

    schedule: TransportationSchedule | null

    stops: TransportationStop[]

    transfers: TransportationTransfer[]

    missingHandlingEstimates:
        MissingTransportationHandlingEstimate[]

    undeterminedHandlingActivities:
        UndeterminedTransportationHandlingActivity[]

    missingTransferEstimates:
        MissingTransportationTransferEstimate[]
}

// ============================================================
// Candidate transportation opportunities
// ============================================================

export interface TransportationOpportunityCandidate {

    shipment: ShipmentGeographicSnapshot

    relationship: ShipmentGeographicRelationship

    representativeGeographicSequence: ShipmentGeographicSequence

    representativeGeographicStatus: GeographicCompatibilityStatus

    sequences: TransportationSequenceAssessment[]
}

// ============================================================
// Assessment query and response
// ============================================================

export interface TransportationOpportunityQuery
    extends ShipmentGeographicDiscoveryQuery {

    initialArrivalAt: string
}

export interface TransportationOpportunityAssessmentResult {

    referenceShipment: ShipmentGeographicSnapshot

    geographicPolicy: GeographicCompatibilityPolicy

    windowStart: string

    windowEnd: string

    initialArrivalAt: string

    scenarioBasisReference: string

    travelPolicy: TransportationTravelPolicy

    organizationHandlingProfileRevision: number

    pattern: GeographicTransportationPattern

    totalCandidates: number

    geographicStatusCounts: GeographicDiscoveryStatusCounts

    limit: number

    offset: number

    candidates: TransportationOpportunityCandidate[]
}

// ============================================================
// API operations
// ============================================================

export function assessTransportationOpportunities(

    shipmentId: string,

    query: TransportationOpportunityQuery,

    signal?: AbortSignal

): Promise<TransportationOpportunityAssessmentResult> {

    const parameters = new URLSearchParams({

        windowStart: query.windowStart,

        windowEnd: query.windowEnd,

        initialArrivalAt: query.initialArrivalAt,

        pattern: query.pattern,

        limit: String(
            query.limit ??
            GEOGRAPHIC_DISCOVERY_DEFAULT_PAGE_SIZE
        ),

        offset: String(query.offset ?? 0)
    })

    const path =
        `/api/shipments/${encodeURIComponent(shipmentId)}` +
        `/transportation-opportunities?${parameters.toString()}`

    return apiClient.get<TransportationOpportunityAssessmentResult>(

        path,

        {
            signal,

            fallbackMessage:
                'Unable to assess transportation opportunities'
        }
    )
}

// ============================================================
// Geographic presentation projection
//
// Preserve the existing geographic discovery presentation
// contract without executing another discovery request.
// ============================================================

export function toGeographicDiscoveryResult(

    assessment: TransportationOpportunityAssessmentResult

): ShipmentGeographicDiscoveryResult {

    return {

        referenceShipment:
        assessment.referenceShipment,

        policy:
        assessment.geographicPolicy,

        windowStart:
        assessment.windowStart,

        windowEnd:
        assessment.windowEnd,

        pattern:
        assessment.pattern,

        totalCandidates:
        assessment.totalCandidates,

        statusCounts:
        assessment.geographicStatusCounts,

        limit:
        assessment.limit,

        offset:
        assessment.offset,

        candidates:
            assessment.candidates.map(candidate => ({

                shipment:
                candidate.shipment,

                relationship:
                candidate.relationship,

                representativeSequence:
                candidate.representativeGeographicSequence,

                status:
                candidate.representativeGeographicStatus,

                sequences:
                    candidate.sequences.map(
                        sequence => sequence.geographicAssessment
                    )
            }))
    }
}