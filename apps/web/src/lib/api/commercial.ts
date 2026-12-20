import { apiClient } from './apiClient'

import type {
    Shipment,
    ShipmentDemandData,
    ShipmentCargoLine
} from './shipments'

import type {
    LocationType,
    CoordinateSource
} from './locations'

import type {
    CargoPackagingType,
    CargoOrientationPolicy
} from './cargo'

// ============================================================
// Commercial classifications
// ============================================================

export type CommercialSourceType =
    | 'RATE_CONFIRMATION'
    | 'DIRECT_AGREEMENT'
    | 'CONTRACT'
    | 'MANUAL'
    | 'OTHER'

export type CommercialAgreementStatus =
    | 'DRAFT'
    | 'OFFERED'
    | 'AGREED'
    | 'VOIDED'

export type CompensationDirection =
    | 'RECEIVABLE'
    | 'PAYABLE'
    | 'UNDETERMINED'

export type CommercialPartyRole =
    | 'BROKER'
    | 'CUSTOMER'
    | 'CARRIER'
    | 'SHIPPER'
    | 'CONSIGNEE'
    | 'BILL_TO'
    | 'SUBCONTRACTOR'
    | 'OTHER'

export type CompensationComponentType =
    | 'LINEHAUL'
    | 'FUEL_SURCHARGE'
    | 'ACCESSORIAL'
    | 'ADJUSTMENT'
    | 'OTHER'

// ============================================================
// Commercial party identity
// ============================================================

export interface CommercialPartyIdentity {

    companyName: string

    countryCode: string | null

    mcNumber: string | null
    dotNumber: string | null

    contactName: string | null
    contactEmail: string | null
    contactPhone: string | null

    billingAddress: string | null
}

// ============================================================
// Reusable commercial counterparties
// ============================================================

export interface CommercialCounterpartyData {

    reference: string | null

    identity: CommercialPartyIdentity

    taxIdentifier: string | null
}

export interface CommercialCounterparty
    extends CommercialCounterpartyData {

    id: string
    organizationId: string

    createdAt: string
    updatedAt: string
}

export interface CommercialCounterpartyModificationData {

    expectedUpdatedAt: string

    counterparty: CommercialCounterpartyData
}

// ============================================================
// Commercial terms
//
// Monetary amounts are decimal strings, not floating-point
// JavaScript numbers.
// ============================================================

export interface CommercialTermsData {

    sourceType: CommercialSourceType

    status: CommercialAgreementStatus

    compensationDirection: CompensationDirection

    confirmationReference: string | null

    purchaseOrderReference: string | null

    confirmationDate: string | null

    currencyCode: string | null

    agreedTotalAmount: string | null

    paymentTerms: string | null

    detentionTerms: string | null

    layoverTerms: string | null

    cancellationTerms: string | null

    commercialNotes: string | null
}

// ============================================================
// Agreement party and compensation contracts
// ============================================================

export interface CommercialPartyData {

    role: CommercialPartyRole

    counterpartyId: string | null

    identity: CommercialPartyIdentity
}

export interface CommercialPartySnapshot
    extends CommercialPartyData {

    id: string

    ordinal: number
}

export interface CommercialCompensationData {

    componentType: CompensationComponentType

    description: string | null

    currencyCode: string

    amount: string
}

export interface CommercialCompensation
    extends CommercialCompensationData {

    id: string

    ordinal: number
}

// ============================================================
// Commercial agreement commands
// ============================================================

export interface CommercialAgreementData {

    terms: CommercialTermsData

    parties: CommercialPartyData[]

    compensation: CommercialCompensationData[]
}

export interface CommercialShipmentCreationData {

    demand: ShipmentDemandData

    agreement: CommercialAgreementData
}

export interface CommercialAgreementRevisionData {

    expectedDemandRevision: number

    expectedAgreementRevision: number

    agreement: CommercialAgreementData
}

// ============================================================
// Historical shipment snapshots
//
// These reflect the nested domain representation returned
// by the commercial backend rather than the flattened
// operational location and cargo API representations.
// ============================================================

export interface CommercialLocationSnapshot {

    id: string

    organizationId: string

    geographicReferenceId: string | null

    name: string

    locationType: LocationType

    streetAddress: string | null

    streetAddressLine2: string | null

    city: string | null

    stateProvince: string | null

    postalCode: string | null

    countryCode: string

    coordinates: {
        latitude: number
        longitude: number
    }

    coordinateSource: CoordinateSource

    createdAt: string

    updatedAt: string
}

export interface CommercialWeightSnapshot {

    grams: number
}

export interface CommercialDimensionsSnapshot {

    lengthMm: number

    widthMm: number

    heightMm: number
}

export interface CommercialCargoSnapshot {

    line: ShipmentCargoLine

    name: string

    reference: string | null

    description: string | null

    measurements: {

        weight: CommercialWeightSnapshot | null

        dimensions: CommercialDimensionsSnapshot | null

    } | null

    packaging: {

        type: CargoPackagingType

        enclosed: boolean | null

        palletized: boolean | null
    }

    handlingConstraints: {

        stackable: boolean | null

        maxSupportedWeight:
            CommercialWeightSnapshot | null

        floorPlacementRequired: boolean | null

        orientationPolicy: CargoOrientationPolicy
    }
}

export interface CommercialShipmentSnapshot {

    schemaVersion: number

    shipment: Shipment & {
        organizationId: string
    }

    origin: CommercialLocationSnapshot

    destination: CommercialLocationSnapshot

    cargo: CommercialCargoSnapshot[]
}

// ============================================================
// Persisted commercial agreement
// ============================================================

export interface ShipmentCommercialAgreement {

    id: string

    organizationId: string

    shipmentId: string

    agreementRevision: number

    shipmentDemandRevision: number

    shipmentSnapshot: CommercialShipmentSnapshot

    terms: CommercialTermsData

    parties: CommercialPartySnapshot[]

    compensation: CommercialCompensation[]

    recordedByUserId: string

    recordedAt: string
}

// ============================================================
// Pagination
// ============================================================

export const MAX_COMMERCIAL_PAGE_SIZE = 100

export interface CommercialPageOptions {

    limit?: number

    offset?: number

    signal?: AbortSignal
}

const COMMERCIAL_PATH = '/api/commercial'

function pageQuery(
    options: CommercialPageOptions
): string {

    return new URLSearchParams({

        limit: String(options.limit ?? 50),

        offset: String(options.offset ?? 0)

    }).toString()
}

function shipmentAgreementPath(
    shipmentId: string
): string {

    return `${COMMERCIAL_PATH}/shipments/` +
        `${encodeURIComponent(shipmentId)}/agreements`
}

function counterpartyPath(
    counterpartyId: string
): string {

    return `${COMMERCIAL_PATH}/counterparties/` +
        encodeURIComponent(counterpartyId)
}

// ============================================================
// Atomic shipment and agreement registration
// ============================================================

export function registerCommercialShipment(

    data: CommercialShipmentCreationData

): Promise<ShipmentCommercialAgreement> {

    return apiClient.post<ShipmentCommercialAgreement>(

        `${COMMERCIAL_PATH}/shipments`,

        data,

        {
            fallbackMessage:
                'Unable to register shipment and commercial agreement'
        }
    )
}

// ============================================================
// Commercial agreement revisions
// ============================================================

export function appendCommercialAgreement(

    shipmentId: string,

    data: CommercialAgreementRevisionData

): Promise<ShipmentCommercialAgreement> {

    return apiClient.post<ShipmentCommercialAgreement>(

        shipmentAgreementPath(shipmentId),

        data,

        {
            fallbackMessage:
                'Unable to record commercial agreement revision'
        }
    )
}

// ============================================================
// Latest commercial agreement
// ============================================================

export function getLatestCommercialAgreement(

    shipmentId: string,

    signal?: AbortSignal

): Promise<ShipmentCommercialAgreement> {

    return apiClient.get<ShipmentCommercialAgreement>(

        `${shipmentAgreementPath(shipmentId)}/latest`,

        {
            signal,

            fallbackMessage:
                'Unable to retrieve latest commercial agreement'
        }
    )
}

// ============================================================
// Commercial agreement history
// ============================================================

export function getCommercialAgreementHistory(

    shipmentId: string,

    options: CommercialPageOptions = {}

): Promise<ShipmentCommercialAgreement[]> {

    return apiClient.get<ShipmentCommercialAgreement[]>(

        `${shipmentAgreementPath(shipmentId)}?` +
        pageQuery(options),

        {
            signal: options.signal,

            fallbackMessage:
                'Unable to retrieve commercial agreement history'
        }
    )
}

// ============================================================
// Individual historical agreement
// ============================================================

export function getCommercialAgreement(

    agreementId: string,

    signal?: AbortSignal

): Promise<ShipmentCommercialAgreement> {

    return apiClient.get<ShipmentCommercialAgreement>(

        `${COMMERCIAL_PATH}/agreements/` +
        encodeURIComponent(agreementId),

        {
            signal,

            fallbackMessage:
                'Unable to retrieve commercial agreement'
        }
    )
}

// ============================================================
// Counterparty registration
// ============================================================

export function registerCommercialCounterparty(

    data: CommercialCounterpartyData

): Promise<CommercialCounterparty> {

    return apiClient.post<CommercialCounterparty>(

        `${COMMERCIAL_PATH}/counterparties`,

        data,

        {
            fallbackMessage:
                'Unable to register commercial counterparty'
        }
    )
}

// ============================================================
// Counterparty retrieval
// ============================================================

export function getCommercialCounterparties(

    options: CommercialPageOptions = {}

): Promise<CommercialCounterparty[]> {

    return apiClient.get<CommercialCounterparty[]>(

        `${COMMERCIAL_PATH}/counterparties?` +
        pageQuery(options),

        {
            signal: options.signal,

            fallbackMessage:
                'Unable to retrieve commercial counterparties'
        }
    )
}

export function getCommercialCounterparty(

    counterpartyId: string,

    signal?: AbortSignal

): Promise<CommercialCounterparty> {

    return apiClient.get<CommercialCounterparty>(

        counterpartyPath(counterpartyId),

        {
            signal,

            fallbackMessage:
                'Unable to retrieve commercial counterparty'
        }
    )
}

// ============================================================
// Counterparty modification
// ============================================================

export function modifyCommercialCounterparty(

    counterpartyId: string,

    data: CommercialCounterpartyModificationData

): Promise<CommercialCounterparty> {

    return apiClient.put<CommercialCounterparty>(

        counterpartyPath(counterpartyId),

        data,

        {
            fallbackMessage:
                'Unable to modify commercial counterparty'
        }
    )
}