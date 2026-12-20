import { ApiError } from '../api/apiError'

export interface OrganizationAccess {
    id: string
    name: string
    role: 'OWNER' | 'ADMIN' | 'OPERATOR' | 'VIEWER'
    permissions: string[]
}

export interface Session {
    userId: string
    email: string
    displayName: string
    canCreateOrganization: boolean
    organizations: OrganizationAccess[]
}

export interface AuthenticationProviders {
    nativeAuthentication: boolean
    google: boolean
    registrationEnabled: boolean
}

export interface IndividualRegistrationRequest {
    firstName: string
    lastName: string
    email: string
    username: string
    password: string
    passwordConfirmation: string
}

export interface IndividualRegistrationResponse {
    userId: string
}

interface CsrfToken {
    token: string
    headerName: string
    parameterName: string
}

export interface SandboxWorkspace {
    sessionId: string
    status: 'ACTIVE'
    createdAt: string
    activatedAt: string
    expiresAt: string
}

export type OperationalContext =
    | {
        mode: 'ORGANIZATION'
        organizationId: string
        csrf: CsrfToken
    }
    | {
        mode: 'SANDBOX'
        workspace: SandboxWorkspace
        csrf: CsrfToken
    }

let context: OperationalContext | null = null
export const SESSION_EXPIRED = 'charron:session-expired'
const ORGANIZATION_KEY = 'charron.activeOrganization'

function isRedirect(response: Response): boolean {
    return response.type === 'opaqueredirect' ||
        (response.status >= 300 && response.status < 400)
}

async function authRequest(path: string, init: RequestInit = {}): Promise<Response> {
    return fetch(path, {
        ...init,
        credentials: 'same-origin',
        cache: 'no-store',
        redirect: 'manual',
    })
}

export async function getSession(): Promise<Session | null> {
    const response = await authRequest('/api/auth/session', {
        headers: { Accept: 'application/json' },
    })
    if (response.status === 401 || isRedirect(response)) return null
    if (!response.ok) throw new Error('Unable to retrieve your session.')
    return await response.json() as Session
}

export async function getProviders(): Promise<AuthenticationProviders> {
    const response = await authRequest('/api/auth/providers')
    if (!response.ok) throw new Error('Authentication is unavailable.')
    return await response.json() as AuthenticationProviders
}

export async function getCsrf(): Promise<CsrfToken> {
    const response = await authRequest('/api/auth/csrf')
    if (!response.ok) throw new Error('Unable to initialize request protection.')
    return await response.json() as CsrfToken
}

export async function login(
    identifier: string,
    password: string
): Promise<void> {

    const csrf = await getCsrf()

    const response = await authRequest('/login', {
        method: 'POST',

        headers: {
            [csrf.headerName]: csrf.token
        },

        body: new URLSearchParams({
            username: identifier.trim(),
            password
        })
    })


    if (!response.ok || isRedirect(response)) {

        throw new Error(
            'Sign-in unsuccessful. Check your credentials and try again later.'
        )
    }

    if (!await getSession()) {

        throw new Error(
            'Sign-in could not be confirmed.'
        )
    }
}

export async function registerIndividual(
    registration: IndividualRegistrationRequest
): Promise<IndividualRegistrationResponse> {

    const csrf = await getCsrf()

    const response = await authRequest('/api/auth/register', {

        method: 'POST',

        headers: {
            Accept: 'application/json',
            'Content-Type': 'application/json',
            [csrf.headerName]: csrf.token
        },

        body: JSON.stringify(registration)
    })

    if (isRedirect(response)) {

        throw new Error(
            'Account registration is currently unavailable.'
        )
    }

    switch (response.status) {

        case 201: {

            const result =
                await response.json() as IndividualRegistrationResponse

            if (!result.userId) {

                throw new Error(
                    'Account creation could not be confirmed. ' +
                    'Try signing in before submitting another request.'
                )
            }

            return result
        }

        case 400:
            throw new Error(
                'Check your registration information and try again.'
            )

        case 401:
        case 404:
            throw new Error(
                'Account registration is currently unavailable.'
            )

        case 403:
            throw new Error(
                'Registration is unavailable or request protection failed. ' +
                'Refresh the page and try again.'
            )

        case 409:
            throw new Error(
                'Unable to register with the supplied account information.'
            )

        case 429:
            throw new Error(
                'Too many registration requests. Please try again later.'
            )

        default:
            throw new Error(
                'Account creation could not be confirmed. ' +
                'Try signing in before submitting another request.'
            )
    }
}

export async function logout(): Promise<void> {
    clearOperationalContext()
    const csrf = await getCsrf()
    const response = await authRequest('/logout', {
        method: 'POST',
        headers: { [csrf.headerName]: csrf.token },
    })
    if (!response.ok && !isRedirect(response)) {
        throw new Error('Sign-out was not confirmed. Please retry.')
    }
    if (await getSession()) throw new Error('Sign-out was not confirmed. Please retry.')
    sessionStorage.removeItem(ORGANIZATION_KEY)
}

export function selectedOrganization(session: Session): OrganizationAccess | null {
    const previous = sessionStorage.getItem(ORGANIZATION_KEY)
    return session.organizations.find(org => org.id === previous) ??
        (session.organizations.length === 1 ? session.organizations[0]! : null)
}

export function chooseOrganization(session: Session, organizationId: string): void {
    if (!session.organizations.some(org => org.id === organizationId)) {
        throw new Error('Organization is not available.')
    }
    clearOperationalContext()
    sessionStorage.setItem(ORGANIZATION_KEY, organizationId)
    window.location.reload()
}

export async function initializeOperationalContext(organizationId: string): Promise<void> {
    const csrf = await getCsrf()
    context = {
        mode: 'ORGANIZATION',
        organizationId,
        csrf
    }
}

// ============================================================
// Sandbox workspace lifecycle
// ============================================================

const SANDBOX_PATH = '/api/sandbox/workspaces'

function validateSandboxWorkspace(
    workspace: SandboxWorkspace
): SandboxWorkspace {

    if (
        typeof workspace?.sessionId !== 'string' ||
        !/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i
            .test(workspace.sessionId) ||
        workspace.status !== 'ACTIVE' ||
        !Number.isFinite(Date.parse(workspace.expiresAt)) ||
        Date.parse(workspace.expiresAt) <= Date.now()
    ) {
        throw new ApiError(
            'The demonstration workspace is not active.',
            409,
            'SANDBOX_NOT_ACTIVE'
        )
    }

    return workspace
}

export async function createSandboxWorkspace():
    Promise<SandboxWorkspace> {

    const csrf = await getCsrf()

    const response = await authRequest(SANDBOX_PATH, {
        method: 'POST',
        headers: {
            Accept: 'application/json',
            [csrf.headerName]: csrf.token
        }
    })

    checkAuthenticatedResponse(response)

    if (response.status === 409) {
        throw new ApiError(
            'A previous demonstration workspace is still active or ' +
            'being recovered. Exit it if it is open elsewhere, ' +
            'or retry after cleanup completes.',
            409,
            'SANDBOX_RESERVATION_CONFLICT'
        )
    }

    if (!response.ok) {
        throw new ApiError(
            'Unable to open the demonstration workspace.',
            response.status,
            'SANDBOX_CREATION_FAILED'
        )
    }

    return validateSandboxWorkspace(
        await response.json() as SandboxWorkspace
    )
}

export async function resolveSandboxWorkspace(
    sessionId: string
): Promise<SandboxWorkspace> {

    const response = await authRequest(
        `${SANDBOX_PATH}/${encodeURIComponent(sessionId)}`,
        {
            headers: { Accept: 'application/json' }
        }
    )

    checkAuthenticatedResponse(response)

    if (!response.ok) {
        throw new ApiError(
            'The demonstration workspace is unavailable.',
            response.status,
            'SANDBOX_UNAVAILABLE'
        )
    }

    const workspace = validateSandboxWorkspace(
        await response.json() as SandboxWorkspace
    )

    if (workspace.sessionId !== sessionId) {
        throw new ApiError(
            'The demonstration workspace could not be confirmed.',
            403,
            'SANDBOX_IDENTITY_MISMATCH'
        )
    }

    return workspace
}

export async function initializeSandboxContext(
    sessionId: string
): Promise<SandboxWorkspace> {

    const workspace = await resolveSandboxWorkspace(sessionId)
    const csrf = await getCsrf()

    context = {
        mode: 'SANDBOX',
        workspace,
        csrf
    }

    return workspace
}

export type SandboxTerminationOutcome =
    'COMPLETED' | 'PENDING'

export async function terminateSandboxWorkspace(
    sessionId: string
): Promise<SandboxTerminationOutcome> {

    // Stop further operational requests before termination.

    clearOperationalContext()

    const csrf = await getCsrf()

    const response = await authRequest(
        `${SANDBOX_PATH}/${encodeURIComponent(sessionId)}`,
        {
            method: 'DELETE',
            headers: {
                [csrf.headerName]: csrf.token
            }
        }
    )

    checkAuthenticatedResponse(response)

    if (response.status === 204) {
        return 'COMPLETED'
    }

    if (response.status === 202) {
        return 'PENDING'
    }

    throw new ApiError(
        'Workspace termination could not be confirmed. Please retry.',
        response.status,
        'SANDBOX_TERMINATION_FAILED'
    )
}

// ============================================================
// Operational request context
// ============================================================

export function operationalBasePath(
    current: OperationalContext
): string {

    switch (current.mode) {

        case 'ORGANIZATION':
            return '/api/organizations/' +
                encodeURIComponent(current.organizationId)

        case 'SANDBOX':
            return '/api/sandbox/workspaces/' +
                encodeURIComponent(current.workspace.sessionId) +
                '/operations'

        default:
            throw new ApiError(
                'Invalid operational context.',
                403,
                'INVALID_OPERATIONAL_CONTEXT'
            )
    }
}

export function clearOperationalContext(): void {
    context = null
}

export function operationalContext(): OperationalContext {
    if (!context) throw new ApiError('Select an organization to continue.', 403, 'ORGANIZATION_REQUIRED')
    return context
}

export function checkOperationalResponse(response: Response, expected: OperationalContext): void {
    if (context !== expected) {
        throw new ApiError('The operational session has changed.', 401, 'SESSION_CHANGED')
    }
    if (response.status === 401 || isRedirect(response)) {
        clearOperationalContext()
        window.dispatchEvent(new Event(SESSION_EXPIRED))
        throw new ApiError('Your session has expired. Sign in again.', 401, 'SESSION_EXPIRED')
    }
}

export function checkAuthenticatedResponse(response: Response): void {

    if (response.status === 401 || isRedirect(response)) {

        clearOperationalContext()

        window.dispatchEvent(
            new Event(SESSION_EXPIRED)
        )

        throw new ApiError(
            'Your session has expired. Sign in again.',
            401,
            'SESSION_EXPIRED'
        )
    }
}