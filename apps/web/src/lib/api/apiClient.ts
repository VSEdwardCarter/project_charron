import {
    operationalContext,
    operationalBasePath,
    checkOperationalResponse,
    checkAuthenticatedResponse,
    getCsrf
} from '../auth/session'
import {
    ApiError,
    readApiError,
    type ApiErrorDetails
} from './apiError'

// ============================================================
// HTTP client contracts
// ============================================================

export type HttpMethod =
    | 'GET'
    | 'POST'
    | 'PUT'
    | 'PATCH'
    | 'DELETE'

export type ApiErrorFactory =
    (details: ApiErrorDetails) => ApiError

export interface ApiRequestOptions {

    headers?: HeadersInit

    signal?: AbortSignal

    cache?: RequestCache

    fallbackMessage?: string

    errorFactory?: ApiErrorFactory
}

type ResponseMode =
    | 'json'
    | 'nullable-json'
    | 'void'

// ============================================================
// Shared HTTP client
// ============================================================

export class ApiClient {

    constructor(
        private readonly baseUrl: string = ''
    ) {}

    // ========================================================
    // Centralized header construction
    // ========================================================

    private buildHeaders(
        options: ApiRequestOptions,
        hasBody: boolean
    ): Headers {

        const headers = new Headers(options.headers)

        if (!headers.has('Accept')) {

            headers.set(
                'Accept',
                'application/json, application/problem+json'
            )
        }

        if (
            hasBody &&
            !headers.has('Content-Type')
        ) {

            headers.set(
                'Content-Type',
                'application/json'
            )
        }

        return headers
    }

    // ========================================================
    // Centralized error construction
    // ========================================================

    private async buildError(
        response: Response,
        options: ApiRequestOptions
    ): Promise<ApiError> {

        const details = await readApiError(
            response,
            options.fallbackMessage
        )

        if (options.errorFactory) {

            return options.errorFactory(details)
        }

        return new ApiError(
            details.message,
            details.status,
            details.code,
            details.retryable,
            details.movementId
        )
    }

    // ========================================================
    // Centralized HTTP execution
    // ========================================================

    private async request<T>(
        method: HttpMethod,
        path: string,
        responseMode: ResponseMode,
        body?: unknown,
        options: ApiRequestOptions = {}
    ): Promise<T> {

        const businessRequest =
            (method === 'GET' &&
                /^\/api\/business\/directory\/(availability|registration|search)(?:\?|$)/.test(path))
            ||
            (method === 'POST' &&
                path === '/api/business/onboarding')

        const syntheticPopulationRequest =
            method === 'POST' &&
            path === '/api/synthetic-data'

        const spatialDemandRequest =
            method === 'GET' &&
            /^\/api\/spatial-demand(?:\?|$)/.test(path)

        const freightIntelligenceRequest =
            method === 'GET' &&
            /^\/api\/intelligence\/freight\/(publication|seasonal|directional|market-pressure|gateways)$/.test(path)

        const fuelIntelligenceRequest =
            method === 'GET' &&
            /^\/api\/intelligence\/fuel\/(publication|geographies|observations|forecasts|states)$/.test(path)

        const transportManagementRequest =
            /^\/api\/(locations|shipments|geographic-compatibility-policy|handling-duration-profile|travel-estimation-policy|commercial)(?:\/|$|\?)/.test(path)

        const operationalRequest =
            syntheticPopulationRequest ||
            spatialDemandRequest ||
            freightIntelligenceRequest ||
            fuelIntelligenceRequest ||
            transportManagementRequest ||
            /^\/api\/(equipment|cargo|movements|loading-plans|loading|vehicles)(?:\/|$|\?)/.test(path)

        if (!businessRequest && !operationalRequest) {

            throw new ApiError(
                'Unsupported API path',
                400,
                'INVALID_API_PATH'
            )
        }

        const context = businessRequest
            ? null
            : operationalContext()

        if (
            syntheticPopulationRequest &&
            context?.mode !== 'SANDBOX'
        ) {

            throw new ApiError(
                'Demonstration data is available only in sandbox workspaces.',
                403,
                'SANDBOX_REQUIRED'
            )
        }

        if (
            (spatialDemandRequest ||
                freightIntelligenceRequest ||
                fuelIntelligenceRequest ||
                transportManagementRequest) &&
            !context
        ) {

            throw new ApiError(
                'An operational workspace is required.',
                403,
                'OPERATIONAL_CONTEXT_REQUIRED'
            )
        }

        const operationalPath =
            (spatialDemandRequest ||
                freightIntelligenceRequest ||
                fuelIntelligenceRequest) &&
            context?.mode !== 'SANDBOX'
                ? `/operations${path.slice(4)}`
                : path.slice(4)

        const scopedPath = context
            ? `${operationalBasePath(context)}${operationalPath}`
            : path

        const hasBody = body !== undefined

        const request: RequestInit = {

            method,

            headers: this.buildHeaders(
                options,
                hasBody
            ),

            signal: options.signal,

            credentials: 'same-origin',
            redirect: 'manual'
        }

        if (method !== 'GET') {

            const csrf = context
                ? context.csrf
                : await getCsrf()

            ;(request.headers as Headers).set(
                csrf.headerName,
                csrf.token
            )
        }

        if (method === 'GET') {

            request.cache =
                options.cache ?? 'no-store'
        }

        if (hasBody) {

            request.body =
                JSON.stringify(body)
        }

        const response = await fetch(
            `${this.baseUrl}${scopedPath}`,
            request
        )

        if (context) {

            checkOperationalResponse(response, context)

        } else {

            checkAuthenticatedResponse(response)
        }

        if (!response.ok) {

            throw await this.buildError(
                response,
                options
            )
        }

        // Successful operations that do not return data.

        if (responseMode === 'void') {

            return undefined as T
        }

        // Endpoints that legitimately return no content.

        if (
            responseMode === 'nullable-json' &&
            response.status === 204
        ) {

            return null as T
        }

        // A JSON response was expected but not returned.

        if (response.status === 204) {

            throw new ApiError(
                'The server returned no content when JSON was expected',
                response.status,
                'UNEXPECTED_EMPTY_RESPONSE'
            )
        }

        const result = (await response.json()) as T
        if (context) {

            checkOperationalResponse(response, context)

        } else {

            checkAuthenticatedResponse(response)
        }
        return result
    }

    // ========================================================
    // GET
    // ========================================================

    get<T>(
        path: string,
        options: ApiRequestOptions = {}
    ): Promise<T> {

        return this.request<T>(
            'GET',
            path,
            'json',
            undefined,
            options
        )
    }

    // ========================================================
    // GET with legitimate 204 response
    // ========================================================

    getNullable<T>(
        path: string,
        options: ApiRequestOptions = {}
    ): Promise<T | null> {

        return this.request<T | null>(
            'GET',
            path,
            'nullable-json',
            undefined,
            options
        )
    }

    // ========================================================
    // POST
    // ========================================================

    post<T>(
        path: string,
        body?: unknown,
        options: ApiRequestOptions = {}
    ): Promise<T> {

        return this.request<T>(
            'POST',
            path,
            'json',
            body,
            options
        )
    }

    // ========================================================
    // POST without response content
    // ========================================================

    postVoid(
        path: string,
        body?: unknown,
        options: ApiRequestOptions = {}
    ): Promise<void> {

        return this.request<void>(
            'POST',
            path,
            'void',
            body,
            options
        )
    }

    // ========================================================
    // PUT
    // ========================================================

    put<T>(
        path: string,
        body?: unknown,
        options: ApiRequestOptions = {}
    ): Promise<T> {

        return this.request<T>(
            'PUT',
            path,
            'json',
            body,
            options
        )
    }

    // ========================================================
    // PUT without response content
    // ========================================================

    putVoid(
        path: string,
        body?: unknown,
        options: ApiRequestOptions = {}
    ): Promise<void> {

        return this.request<void>(
            'PUT',
            path,
            'void',
            body,
            options
        )
    }

    // ========================================================
    // PATCH
    // ========================================================

    patch<T>(
        path: string,
        body?: unknown,
        options: ApiRequestOptions = {}
    ): Promise<T> {

        return this.request<T>(
            'PATCH',
            path,
            'json',
            body,
            options
        )
    }

    // ========================================================
    // DELETE
    // ========================================================

    delete<T>(
        path: string,
        options: ApiRequestOptions = {}
    ): Promise<T> {

        return this.request<T>(
            'DELETE',
            path,
            'json',
            undefined,
            options
        )
    }

    // ========================================================
    // DELETE without response content
    // ========================================================

    deleteVoid(
        path: string,
        options: ApiRequestOptions = {}
    ): Promise<void> {

        return this.request<void>(
            'DELETE',
            path,
            'void',
            undefined,
            options
        )
    }
}

// ============================================================
// Shared application client instance
// ============================================================

export const apiClient = new ApiClient()
