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
    organizations: OrganizationAccess[]
}

export interface AuthenticationProviders {
    nativeAuthentication: boolean
    google: boolean
}

interface CsrfToken {
    token: string
    headerName: string
    parameterName: string
}

interface OperationalContext {
    organizationId: string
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

export async function login(email: string, password: string): Promise<void> {
    const csrf = await getCsrf()
    const response = await authRequest('/login', {
        method: 'POST',
        headers: { [csrf.headerName]: csrf.token },
        body: new URLSearchParams({ username: email.trim(), password }),
    })
    if (!response.ok || isRedirect(response)) {
        throw new Error('Sign-in unsuccessful. Check your credentials and try again later.')
    }
    if (!await getSession()) throw new Error('Sign-in could not be confirmed.')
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
    context = { organizationId, csrf }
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