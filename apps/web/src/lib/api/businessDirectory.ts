import { apiClient } from './apiClient'

// ============================================================
// Business directory contracts
// ============================================================

export interface BusinessReference {
    source: string
    registrationType: string
    registrationValue: string
    legalName: string | null
    dbaName: string | null
    businessStructure: string | null
    registrationStatus: string | null
    countryCode: string | null
    streetAddress: string | null
    city: string | null
    stateProvince: string | null
    postalCode: string | null
}

export interface BusinessDirectoryAvailability {
    available: boolean
}

// ============================================================
// Business directory operations
// ============================================================

export function getBusinessDirectoryAvailability():
    Promise<BusinessDirectoryAvailability> {

    return apiClient.get<BusinessDirectoryAvailability>(
        '/api/business/directory/availability',
        {
            fallbackMessage: 'Unable to retrieve business directory availability'
        }
    )
}

export function findBusinessByRegistration(
    registrationType: string,
    registrationValue: string
): Promise<BusinessReference> {

    const parameters = new URLSearchParams({
        registrationType: registrationType.trim(),
        registrationValue: registrationValue.trim()
    })

    return apiClient.get<BusinessReference>(
        `/api/business/directory/registration?${parameters}`,
        {
            fallbackMessage: 'Unable to locate business registration'
        }
    )
}

export function searchBusinessesByName(
    businessName: string,
    countryCode?: string,
    stateProvince?: string
): Promise<BusinessReference[]> {

    const parameters = new URLSearchParams({
        businessName: businessName.trim()
    })

    if (countryCode?.trim()) {

        parameters.set(
            'countryCode',
            countryCode.trim().toUpperCase()
        )
    }

    if (stateProvince?.trim()) {

        parameters.set(
            'stateProvince',
            stateProvince.trim().toUpperCase()
        )
    }

    return apiClient.get<BusinessReference[]>(
        `/api/business/directory/search?${parameters}`,
        {
            fallbackMessage: 'Unable to search business directory'
        }
    )
}