// ============================================================
// Shared API error contract
// ============================================================

export class ApiError extends Error {

    constructor(
        message: string,
        public readonly status: number,
        public readonly code: string | null = null,
        public readonly retryable: boolean = false,
        public readonly movementId: string | null = null
    ) {

        super(message)

        this.name = 'ApiError'
    }

    get isConflict(): boolean {

        return this.status === 409
    }

    get isOperationalContention(): boolean {

        return this.status === 409 &&
            (
                this.code === 'OPERATIONAL_RESOURCE_BUSY' ||
                this.code === 'OPERATIONAL_TRANSACTION_CONFLICT'
            )
    }

    get isNotFound(): boolean {

        return this.status === 404
    }

    get isBadRequest(): boolean {

        return this.status === 400
    }

    get isServerError(): boolean {

        return this.status >= 500
    }
}

// ============================================================
// Normalized API error information
// ============================================================

export interface ApiErrorDetails {

    message: string
    status: number
    code: string | null
    retryable: boolean
    movementId: string | null
}

// ============================================================
// Extract nonempty string values
// ============================================================

function nonEmptyString(
    value: unknown
): string | null {

    if (
        typeof value !== 'string' ||
        value.trim().length === 0
    ) {

        return null
    }

    return value
}

// ============================================================
// Parse API error response
// ============================================================

export async function readApiError(
    response: Response,
    fallbackMessage: string = 'API request failed'
): Promise<ApiErrorDetails> {

    let message =
        `${fallbackMessage}: HTTP ${response.status}`

    let code: string | null = null

    let retryable = false

    let movementId: string | null = null

    try {

        const body: unknown = await response.json()

        if (
            typeof body === 'object' &&
            body !== null &&
            !Array.isArray(body)
        ) {

            const problem =
                body as Record<string, unknown>

            message =
                nonEmptyString(problem.detail) ??
                nonEmptyString(problem.message) ??
                nonEmptyString(problem.error) ??
                nonEmptyString(problem.title) ??
                message

            code =
                nonEmptyString(problem.code)

            retryable =
                problem.retryable === true

            movementId =
                nonEmptyString(problem.movementId)
        }

    } catch {

        // Preserve the HTTP status and fallback message
        // when the server response is empty, malformed,
        // or is not JSON.
    }

    return {
        message,
        status: response.status,
        code,
        retryable,
        movementId
    }
}

// ============================================================
// Construct shared API error
// ============================================================

export async function createApiError(
    response: Response,
    fallbackMessage: string = 'API request failed'
): Promise<ApiError> {

    const details = await readApiError(
        response,
        fallbackMessage
    )

    return new ApiError(
        details.message,
        details.status,
        details.code,
        details.retryable,
        details.movementId
    )
}

// ============================================================
// Identify operational resource contention
// ============================================================

export function isOperationalContention(
    failure: unknown
): boolean {

    return failure instanceof ApiError &&
        failure.isOperationalContention
}

// ============================================================
// Determine whether an execution outcome may be uncertain
// ============================================================

export function isExecutionOutcomeUncertain(
    failure: unknown
): boolean {

    if (failure instanceof ApiError) {

        return (
            failure.isServerError ||
            failure.status === 408 ||
            (
                failure.status >= 200 &&
                failure.status < 300
            )
        )
    }

    // Network failures, interrupted requests, and response
    // parsing failures may occur after a server commits
    // an operational transaction.

    return true
}

// ============================================================
// Operator-facing error messages
// ============================================================

export function getOperationalErrorMessage(
    failure: unknown,
    fallbackMessage: string =
    'An unexpected operational error occurred'
): string {

    if (failure instanceof ApiError) {

        switch (failure.code) {

            case 'OPERATIONAL_RESOURCE_BUSY':

                return (
                    'An operational resource is currently ' +
                    'being modified. Refresh the affected ' +
                    'records and review your changes before ' +
                    'trying again.'
                )

            case 'OPERATIONAL_TRANSACTION_CONFLICT':

                return (
                    'Another operational transaction ' +
                    'conflicted with this request. Refresh ' +
                    'the current state before trying again.'
                )

            default:

                return failure.message
        }
    }

    if (failure instanceof Error) {

        return failure.message
    }

    return fallbackMessage
}