import { apiClient } from './apiClient'

import {
    ApiError,
    type ApiErrorDetails
} from './apiError'

import type {
    MovementEquipmentRole
} from './movementEquipment'

export type {
    MovementEquipmentRole
} from './movementEquipment'

// ============================================================
// Manifest snapshot contracts
// ============================================================

export interface ManifestEquipmentEntry {
    equipmentId: string
    name: string
    role: MovementEquipmentRole
    vin: string | null
}

export interface ManifestCargoEntry {
    loadingPlanId: string
    cargoId: string
    name: string
    quantity: number
    lengthMm: number | null
    widthMm: number | null
    heightMm: number | null
    unitWeightGrams: number | null
}

export interface ManifestLoadingEntry {
    loadingPlanId: string
    equipmentId: string
    cargoSpaceId: string
    arrangementStatus: string
    arrangementSnapshot: string
}

export interface MovementManifest {
    id: string
    movementId: string
    version: number
    movementReference: string
    origin: string
    destination: string
    plannedDeparture: string
    plannedArrival: string
    equipment: ManifestEquipmentEntry[]
    cargo: ManifestCargoEntry[]
    loadingPlans: ManifestLoadingEntry[]
    generatedAt: string
}

// ============================================================
// Manifest lifecycle contracts
// ============================================================

export type ManifestStatus =
    | 'DRAFT'
    | 'REVIEWED'
    | 'ISSUED'
    | 'SUPERSEDED'

export type ManifestFreshnessStatus =
    | 'CURRENT'
    | 'STALE'
    | 'UNVERIFIABLE'

export type ManifestChangeType =
    | 'MOVEMENT_REFERENCE'
    | 'ORIGIN'
    | 'DESTINATION'
    | 'PLANNED_DEPARTURE'
    | 'PLANNED_ARRIVAL'
    | 'EQUIPMENT'
    | 'CARGO'
    | 'LOADING_PLANS'

export interface ManifestLifecycleEvent {
    id: string
    manifestId: string
    previousStatus: ManifestStatus
    newStatus: ManifestStatus
    actorId: string
    recordedAt: string
    remarks: string | null
}

export interface ManifestLifecycle {
    manifestId: string
    status: ManifestStatus
    generatedAt: string
    lastTransitionAt: string
    events: ManifestLifecycleEvent[]
}

export interface ManifestFreshnessAssessment {
    manifestId: string
    status: ManifestFreshnessStatus
    changes: ManifestChangeType[]
    assessedAt: string
    reason: string | null
}

export interface ManifestTransitionRequest {
    actorId: string
    remarks: string | null
}

// ============================================================
// Specialized manifest error
// ============================================================

export class ManifestApiError extends ApiError {

    constructor(
        message: string,
        status: number,
        code: string | null = null,
        retryable: boolean = false,
        movementId: string | null = null
    ) {

        super(
            message,
            status,
            code,
            retryable,
            movementId
        )

        this.name = 'ManifestApiError'
    }
}

function manifestErrorFactory(
    details: ApiErrorDetails
): ManifestApiError {

    return new ManifestApiError(
        details.message,
        details.status,
        details.code,
        details.retryable,
        details.movementId
    )
}

// ============================================================
// Manifest URL helpers
// ============================================================

function manifestUrl(
    movementId: string
): string {

    return `/api/movements/${encodeURIComponent(movementId)}/manifests`
}

function manifestVersionUrl(
    movementId: string,
    manifestId: string
): string {

    return `${manifestUrl(movementId)}/${encodeURIComponent(manifestId)}`
}

// ============================================================
// Generate movement manifest
// ============================================================

export function generateManifest(
    movementId: string
): Promise<MovementManifest> {

    return apiClient.post<MovementManifest>(
        manifestUrl(movementId),
        undefined,
        {
            fallbackMessage: 'Unable to generate manifest',
            errorFactory: manifestErrorFactory
        }
    )
}

// ============================================================
// Retrieve manifest history
// ============================================================

export function getManifests(
    movementId: string
): Promise<MovementManifest[]> {

    return apiClient.get<MovementManifest[]>(
        manifestUrl(movementId),
        {
            fallbackMessage: 'Unable to retrieve manifests',
            errorFactory: manifestErrorFactory
        }
    )
}

// ============================================================
// Retrieve individual manifest version
// ============================================================

export function getManifest(
    movementId: string,
    manifestId: string
): Promise<MovementManifest> {

    return apiClient.get<MovementManifest>(
        manifestVersionUrl(movementId, manifestId),
        {
            fallbackMessage: 'Unable to retrieve manifest',
            errorFactory: manifestErrorFactory
        }
    )
}

// ============================================================
// Retrieve manifest lifecycle
// ============================================================

export function getManifestLifecycle(
    movementId: string,
    manifestId: string
): Promise<ManifestLifecycle> {

    return apiClient.get<ManifestLifecycle>(
        `${manifestVersionUrl(movementId, manifestId)}/lifecycle`,
        {
            fallbackMessage: 'Unable to retrieve manifest lifecycle',
            errorFactory: manifestErrorFactory
        }
    )
}

// ============================================================
// Assess manifest freshness
// ============================================================

export function getManifestFreshness(
    movementId: string,
    manifestId: string
): Promise<ManifestFreshnessAssessment> {

    return apiClient.get<ManifestFreshnessAssessment>(
        `${manifestVersionUrl(movementId, manifestId)}/freshness`,
        {
            fallbackMessage: 'Unable to assess manifest freshness',
            errorFactory: manifestErrorFactory
        }
    )
}

// ============================================================
// Review manifest
// ============================================================

export function reviewManifest(
    movementId: string,
    manifestId: string,
    request: ManifestTransitionRequest
): Promise<ManifestLifecycle> {

    return apiClient.post<ManifestLifecycle>(
        `${manifestVersionUrl(movementId, manifestId)}/review`,
        request,
        {
            fallbackMessage: 'Unable to review manifest',
            errorFactory: manifestErrorFactory
        }
    )
}

// ============================================================
// Issue manifest
// ============================================================

export function issueManifest(
    movementId: string,
    manifestId: string,
    request: ManifestTransitionRequest
): Promise<ManifestLifecycle> {

    return apiClient.post<ManifestLifecycle>(
        `${manifestVersionUrl(movementId, manifestId)}/issue`,
        request,
        {
            fallbackMessage: 'Unable to issue manifest',
            errorFactory: manifestErrorFactory
        }
    )
}