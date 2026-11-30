import { apiClient } from './apiClient'

import {
    ApiError,
    type ApiErrorDetails
} from './apiError'

// ============================================================
// Quality verification contracts
// ============================================================

export interface QualityVerificationChecks {
    equipmentAssignmentVerified: boolean
    equipmentInspectionCompleted: boolean
    cargoReconciliationVerified: boolean
    loadingArrangementVerified: boolean
    cargoSecurementVerified: boolean
    documentationVerified: boolean
}

export interface MovementQualityVerification
    extends QualityVerificationChecks {

    id: string
    manifestId: string
    reviewerId: string
    verifiedAt: string
    remarks: string | null
}

export interface QualityVerificationRequest
    extends QualityVerificationChecks {

    reviewerId: string
    expectedOperationalRevision: number
    remarks: string | null
}

export type VerificationStatus =
    | 'NOT_ELIGIBLE'
    | 'VERIFICATION_REQUIRED'
    | 'REVERIFICATION_REQUIRED'
    | 'VERIFIED'

export interface VerificationStatusResponse {
    status: VerificationStatus
}

export interface QualityVerificationContext {
    movementId: string
    manifestId: string
    operationalRevision: number
    status: VerificationStatus
}

// ============================================================
// Specialized quality verification error
// ============================================================

export class QualityVerificationApiError extends ApiError {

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

        this.name = 'QualityVerificationApiError'
    }
}

function qualityVerificationErrorFactory(
    details: ApiErrorDetails
): QualityVerificationApiError {

    return new QualityVerificationApiError(
        details.message,
        details.status,
        details.code,
        details.retryable,
        details.movementId
    )
}

// ============================================================
// Quality verification URL helper
// ============================================================

function verificationUrl(
    movementId: string,
    manifestId: string
): string {

    return `/api/movements/${encodeURIComponent(movementId)}` +
        `/manifests/${encodeURIComponent(manifestId)}` +
        `/quality-verifications`
}

// ============================================================
// Retrieve quality verification history
// ============================================================

export function getQualityVerifications(
    movementId: string,
    manifestId: string
): Promise<MovementQualityVerification[]> {

    return apiClient.get<MovementQualityVerification[]>(
        verificationUrl(movementId, manifestId),
        {
            fallbackMessage:
                'Unable to retrieve quality verifications',

            errorFactory:
            qualityVerificationErrorFactory
        }
    )
}

// ============================================================
// Complete physical quality verification
// ============================================================

export function completeQualityVerification(
    movementId: string,
    manifestId: string,
    request: QualityVerificationRequest
): Promise<MovementQualityVerification> {

    return apiClient.post<MovementQualityVerification>(
        verificationUrl(movementId, manifestId),
        request,
        {
            fallbackMessage:
                'Unable to complete quality verification',

            errorFactory:
            qualityVerificationErrorFactory
        }
    )
}

// ============================================================
// Retrieve quality verification status
// ============================================================

export function getQualityVerificationStatus(
    movementId: string,
    manifestId: string
): Promise<VerificationStatusResponse> {

    return apiClient.get<VerificationStatusResponse>(
        `${verificationUrl(movementId, manifestId)}/status`,
        {
            fallbackMessage:
                'Unable to retrieve quality verification status',

            errorFactory:
            qualityVerificationErrorFactory
        }
    )
}

// ============================================================
// Retrieve revision-bound verification context
// ============================================================

export function getQualityVerificationContext(
    movementId: string,
    manifestId: string
): Promise<QualityVerificationContext> {

    return apiClient.get<QualityVerificationContext>(
        `${verificationUrl(movementId, manifestId)}/context`,
        {
            fallbackMessage:
                'Unable to retrieve quality verification context',

            errorFactory:
            qualityVerificationErrorFactory
        }
    )
}