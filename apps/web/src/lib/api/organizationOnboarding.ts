import { apiClient } from './apiClient'

// ============================================================
// Organization onboarding contracts
// ============================================================

export interface OrganizationRegistrationData {
    registrationType: string
    registrationValue: string
}

export interface OrganizationOnboardingData {
    organizationName: string
    legalName: string
    dbaName: string | null
    businessStructure: string | null
    countryCode: string
    streetAddress: string | null
    streetAddressLine2: string | null
    city: string | null
    stateProvince: string | null
    postalCode: string | null
    businessPhone: string | null
    businessEmail: string | null
    website: string | null
    registrations: OrganizationRegistrationData[]
}

export interface OrganizationOnboardingResponse {
    organizationId: string
}

// ============================================================
// Organization onboarding operations
// ============================================================

export function createOrganization(
    data: OrganizationOnboardingData
): Promise<OrganizationOnboardingResponse> {

    return apiClient.post<OrganizationOnboardingResponse>(
        '/api/business/onboarding',
        data,
        {
            fallbackMessage: 'Unable to create organization'
        }
    )
}