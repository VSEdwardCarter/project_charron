<script lang="ts">
    import { onMount } from 'svelte'

    import {
        type Movement,
        type MovementStatus,
        getMovement,
        dispatchMovement,
        startMovement,
        completeMovement,
        cancelMovement
    } from '../../lib/api/movements'

    import {
        type DispatchAuthorizationContext,
        type MovementDispatchAuthorization,
        getDispatchAuthorizationContext,
        getDispatchAuthorizationHistory
    } from '../../lib/api/movementDispatchAuthorizations'

    import {
        ApiError,
        isExecutionOutcomeUncertain,
        getOperationalErrorMessage
    } from '../../lib/api/apiError'

    type ExecutionAction =
        | 'dispatch'
        | 'start'
        | 'complete'
        | 'cancel'

    interface Props {
        movement: Movement
        onMovementUpdated: (updated: Movement) => void
    }

    let {
        movement,
        onMovementUpdated
    }: Props = $props()

    // ========================================================
    // Component state
    // ========================================================

    let context =
        $state<DispatchAuthorizationContext | null>(null)

    let history =
        $state<MovementDispatchAuthorization[]>([])

    let selectedAuthorizationId = $state('')

    let selectedAction =
        $state<ExecutionAction | null>(null)

    let confirmed = $state(false)

    let loading = $state(true)

    let submitting = $state(false)

    let error = $state('')

    let errorCode = $state<string | null>(null)

    let retryable = $state(false)

    let success = $state('')

    let lastRefreshedAt = $state<string | null>(null)

    let loadedMovementId = $state<string | null>(null)

    let loadedStatus = $state<MovementStatus | null>(null)

    let requestGeneration = 0

    let disposed = false

    // ========================================================
    // Action definitions
    // ========================================================

    const actionLabels: Record<ExecutionAction, string> = {
        dispatch: 'Execute Dispatch',
        start: 'Start Movement',
        complete: 'Complete Movement',
        cancel: 'Cancel Movement'
    }

    const actionDescriptions: Record<ExecutionAction, string> = {
        dispatch:
            'Execute the selected dispatch authorization and release the movement.',

        start:
            'Record that the dispatched movement has begun transportation.',

        complete:
            'Record that transportation has been completed.',

        cancel:
            'Cancel the planned movement. This action cannot be undone through this panel.'
    }

    const targetStatuses: Record<ExecutionAction, MovementStatus> = {
        dispatch: 'DISPATCHED',
        start: 'IN_TRANSIT',
        complete: 'COMPLETED',
        cancel: 'CANCELLED'
    }

    function actionsForStatus(
        status: MovementStatus
    ): ExecutionAction[] {

        switch (status) {

            case 'PLANNED':
                return ['dispatch', 'cancel']

            case 'DISPATCHED':
                return ['start']

            case 'IN_TRANSIT':
                return ['complete']

            default:
                return []
        }
    }

    // ========================================================
    // Derived operational state
    // ========================================================

    let availableActions = $derived(
        actionsForStatus(movement.status)
    )

    let currentAuthorizations = $derived.by(() => {

        if (
            !context ||
            !context.manifestId ||
            !Number.isSafeInteger(
                context.operationalRevision
            ) ||
            context.operationalRevision < 0
        ) {
            return []
        }

        const currentContext = context

        return history
            .filter(record =>

                record.movementId === movement.id &&

                record.manifestId ===
                currentContext.manifestId &&

                record.operationalRevision ===
                currentContext.operationalRevision
            )
            .sort((left, right) =>

                Date.parse(right.authorizedAt) -
                Date.parse(left.authorizedAt)
            )
    })

    let selectedAuthorization = $derived(
        currentAuthorizations.find(
            record => record.id === selectedAuthorizationId
        ) ?? null
    )

    let blockingFindings = $derived(
        context?.assessment.findings.filter(
            finding => finding.severity === 'BLOCKER'
        ) ?? []
    )

    let advisoryFindings = $derived(
        context?.assessment.findings.filter(
            finding => finding.severity !== 'BLOCKER'
        ) ?? []
    )

    let contextLoaded = $derived(
        loadedMovementId === movement.id &&
        loadedStatus === movement.status &&
        !loading
    )

    let dispatchReady = $derived(
        movement.status === 'PLANNED' &&
        contextLoaded &&
        context !== null &&
        context.movementId === movement.id &&
        context.manifestId !== null &&
        context.eligibleForAuthorization &&
        blockingFindings.length === 0 &&
        currentAuthorizations.length > 0
    )

    let canExecute = $derived(

        !loading &&
        !submitting &&
        contextLoaded &&
        confirmed &&
        selectedAction !== null &&
        availableActions.includes(selectedAction) &&

        (
            selectedAction !== 'dispatch' ||
            (
                dispatchReady &&
                selectedAuthorization !== null
            )
        )
    )

    // ========================================================
    // Formatting
    // ========================================================

    function formatDate(value: string): string {

        return new Date(value).toLocaleString()
    }

    function formatStatus(
        status: MovementStatus
    ): string {

        return status.replaceAll('_', ' ')
    }

    // ========================================================
    // Error handling
    // ========================================================

    function clearError(): void {

        error = ''
        errorCode = null
        retryable = false
    }

    function captureError(
        failure: unknown
    ): void {

        error = getOperationalErrorMessage(
            failure,
            'An unexpected operational error occurred'
        )

        errorCode =
            failure instanceof ApiError
                ? failure.code
                : null

        retryable =
            failure instanceof ApiError &&
            failure.retryable
    }

    // ========================================================
    // Confirmation management
    // ========================================================

    function resetConfirmation(): void {

        confirmed = false
        selectedAction = null
        selectedAuthorizationId = ''
    }

    function selectAction(
        action: ExecutionAction
    ): void {

        if (
            loading ||
            submitting ||
            !contextLoaded ||
            !availableActions.includes(action)
        ) {
            return
        }

        if (
            action === 'dispatch' &&
            !dispatchReady
        ) {
            return
        }

        selectedAction = action
        selectedAuthorizationId = ''
        confirmed = false
        success = ''
    }

    function cancelSelection(): void {

        if (submitting) {
            return
        }

        resetConfirmation()
    }

    // ========================================================
    // Context consistency
    // ========================================================

    function contextSignature(
        value: DispatchAuthorizationContext
    ): string {

        return JSON.stringify({

            movementId:
            value.movementId,

            manifestId:
            value.manifestId,

            operationalRevision:
            value.operationalRevision,

            eligibleForAuthorization:
            value.eligibleForAuthorization,

            findings:
                value.assessment.findings
                    .map(finding => JSON.stringify([
                        finding.code,
                        finding.severity,
                        finding.description
                    ]))
                    .sort()
        })
    }

    function requestIsCurrent(
        generation: number,
        movementId: string
    ): boolean {

        return !disposed &&
            generation === requestGeneration &&
            movement.id === movementId
    }

    // ========================================================
    // Refresh authoritative movement and execution context
    // ========================================================

    async function refresh(
        preserveMessages: boolean = false
    ): Promise<void> {

        const movementId = movement.id

        const generation = ++requestGeneration

        loading = true

        context = null
        history = []

        loadedMovementId = null
        loadedStatus = null

        lastRefreshedAt = null

        resetConfirmation()

        if (!preserveMessages) {

            clearError()

            success = ''
        }

        try {

            const firstMovement =
                await getMovement(movementId)

            if (!requestIsCurrent(
                generation,
                movementId
            )) {
                return
            }

            // Non-planned movements do not need a
            // dispatch authorization review context.

            if (firstMovement.status !== 'PLANNED') {

                onMovementUpdated(firstMovement)

                loadedMovementId = movementId
                loadedStatus = firstMovement.status

                lastRefreshedAt =
                    new Date().toISOString()

                return
            }

            // Read the context on both sides of the
            // authorization history request.

            const firstContext =
                await getDispatchAuthorizationContext(
                    movementId
                )

            const authorizationHistory =
                await getDispatchAuthorizationHistory(
                    movementId
                )

            const secondContext =
                await getDispatchAuthorizationContext(
                    movementId
                )

            const latestMovement =
                await getMovement(movementId)

            if (!requestIsCurrent(
                generation,
                movementId
            )) {
                return
            }

            onMovementUpdated(latestMovement)

            if (latestMovement.status !== 'PLANNED') {

                loadedMovementId = movementId
                loadedStatus = latestMovement.status

                lastRefreshedAt =
                    new Date().toISOString()

                return
            }

            if (
                firstContext.movementId !== movementId ||
                secondContext.movementId !== movementId ||
                secondContext.assessment.movementId !== movementId ||
                firstMovement.updatedAt !== latestMovement.updatedAt ||
                contextSignature(firstContext) !==
                contextSignature(secondContext)
            ) {

                throw new Error(
                    'Operational data changed while loading execution context. ' +
                    'Refresh and review the movement again.'
                )
            }

            if (
                !Number.isSafeInteger(
                    secondContext.operationalRevision
                ) ||
                secondContext.operationalRevision < 0
            ) {

                throw new Error(
                    'The operational revision cannot be represented safely.'
                )
            }

            context = secondContext

            history = authorizationHistory.filter(
                record => record.movementId === movementId
            )

            loadedMovementId = movementId
            loadedStatus = latestMovement.status

            lastRefreshedAt =
                new Date().toISOString()

        } catch (failure) {

            if (!requestIsCurrent(
                generation,
                movementId
            )) {
                return
            }

            if (preserveMessages && error) {

                const message = failure instanceof Error
                    ? failure.message
                    : 'Unknown refresh failure'

                error +=
                    ` Unable to refresh execution context: ${message}`

            } else {

                captureError(failure)
            }

        } finally {

            if (requestIsCurrent(
                generation,
                movementId
            )) {

                loading = false
            }
        }
    }

    // ========================================================
    // Execute selected lifecycle action
    // ========================================================

    async function execute(): Promise<void> {

        if (!canExecute || selectedAction === null) {

            return
        }

        const movementId = movement.id

        const action = selectedAction

        // Capture the exact authorization reviewed by
        // the operator before the asynchronous request.

        const authorization = selectedAuthorization

        const reviewedContext = context

        submitting = true

        confirmed = false

        clearError()

        success = ''

        try {

            let updated: Movement

            switch (action) {

                case 'dispatch':

                    if (
                        authorization === null ||
                        reviewedContext === null
                    ) {

                        throw new Error(
                            'A current dispatch authorization must be selected'
                        )
                    }

                    updated = await dispatchMovement(
                        movementId,
                        {
                            expectedAuthorizationId:
                            authorization.id,

                            expectedOperationalRevision:
                            reviewedContext.operationalRevision
                        }
                    )

                    break

                case 'start':

                    updated = await startMovement(
                        movementId
                    )

                    break

                case 'complete':

                    updated = await completeMovement(
                        movementId
                    )

                    break

                case 'cancel':

                    updated = await cancelMovement(
                        movementId
                    )

                    break
            }

            if (
                updated.id !== movementId ||
                updated.status !== targetStatuses[action]
            ) {

                throw new Error(
                    'The server returned an unexpected movement state. ' +
                    'Refresh before attempting another action.'
                )
            }

            // Propagate successful execution to the
            // workspace and parent movement state.

            if (
                disposed ||
                movement.id !== movementId
            ) {
                return
            }

            onMovementUpdated(updated)

            success =
                `Movement status changed to ${formatStatus(updated.status)}.`

            resetConfirmation()

            await refresh(true)

        } catch (failure) {

            if (
                disposed ||
                movement.id !== movementId
            ) {
                return
            }

            captureError(failure)

            if (isExecutionOutcomeUncertain(failure)) {

                error +=
                    ' The execution outcome may be uncertain. ' +
                    'Review the refreshed movement status before ' +
                    'attempting another action.'
            }

            resetConfirmation()

            // Refresh authoritative state, but never automatically
            // retry an operational mutation.

            await refresh(true)

        } finally {

            if (!disposed) {

                submitting = false
            }
        }
    }

    // ========================================================
    // Component lifecycle
    // ========================================================

    onMount(() => {

        void refresh()

        return () => {

            disposed = true

            requestGeneration++
        }
    })
</script>

<section class="space-y-5">

    <!-- Execution panel heading -->

    <div class="flex flex-wrap items-start
                justify-between gap-4">

        <div>

            <h3 class="text-lg font-semibold text-white">
                Dispatch &amp; Execution
            </h3>

            <p class="mt-1 text-sm text-content-secondary">
                Review operational readiness and execute
                movement lifecycle transitions.
            </p>

        </div>

        <button
                type="button"
                onclick={() => refresh()}
                disabled={loading || submitting}
                class="rounded-lg border border-border-strong
                   px-3 py-2 text-sm text-content-secondary
                   hover:bg-surface-elevated
                   disabled:cursor-not-allowed
                   disabled:opacity-50"
        >
            Refresh Execution Context
        </button>

    </div>

    <!-- Current movement state -->

    <div class="rounded-xl border border-border-default
                bg-surface-panel p-5">

        <div class="flex flex-wrap items-center
                    justify-between gap-3">

            <div>

                <p class="text-xs text-content-secondary">
                    Current Movement
                </p>

                <p class="mt-1 font-medium text-white">
                    {movement.reference}
                </p>

                <p class="mt-1 text-sm text-content-secondary">
                    {movement.origin}
                    →
                    {movement.destination}
                </p>

            </div>

            <span class="rounded-lg border border-border-strong
                         bg-surface-base px-3 py-2
                         text-sm font-medium text-content-primary">

                {formatStatus(movement.status)}

            </span>

        </div>

        {#if lastRefreshedAt}

            <p class="mt-4 text-xs text-content-muted">
                Last refreshed:
                {formatDate(lastRefreshedAt)}
            </p>

        {/if}

    </div>

    <!-- Operation messages -->

    {#if success}

        <div
                role="status"
                class="rounded-lg border border-emerald-800
                   bg-emerald-950/40 p-4
                   text-sm text-emerald-300"
        >

            {success}

        </div>

    {/if}

    {#if error}

        <div
                role="alert"
                class="space-y-2 rounded-lg border
                   border-red-900 bg-red-950/40 p-4"
        >

            <p class="text-sm font-medium text-red-300">

                {error}

            </p>

            {#if errorCode}

                <p class="font-mono text-xs text-red-400">

                    {errorCode}

                </p>

            {/if}

            {#if retryable}

                <p class="text-sm text-content-secondary">

                    Another operational transaction may be
                    in progress. Refresh and review the
                    movement before attempting execution again.

                </p>

            {:else}

                <p class="text-sm text-content-secondary">

                    Review the current operational state
                    before attempting another action.

                </p>

            {/if}

        </div>

    {/if}

    {#if loading}

        <div
                role="status"
                class="rounded-xl border border-border-default
                   bg-surface-panel p-5 text-sm text-content-secondary"
        >

            Loading current execution context...

        </div>

    {:else if !contextLoaded}

        <div class="rounded-xl border border-amber-900
                    bg-amber-950/30 p-5
                    text-sm text-amber-300">

            Execution controls are unavailable until the
            movement context is successfully refreshed.

        </div>

    {:else}

        <!-- Dispatch readiness -->

        {#if movement.status === 'PLANNED' && context}

            <div class="space-y-4 rounded-xl
                        border border-border-default
                        bg-surface-panel p-5">

                <div class="flex flex-wrap items-center
                            justify-between gap-3">

                    <h4 class="font-semibold text-white">

                        Dispatch Readiness

                    </h4>

                    {#if dispatchReady}

                        <span class="rounded-md
                                     bg-emerald-950
                                     px-2.5 py-1
                                     text-xs text-emerald-300">

                            Ready for Dispatch

                        </span>

                    {:else}

                        <span class="rounded-md
                                     bg-amber-950
                                     px-2.5 py-1
                                     text-xs text-amber-300">

                            Dispatch Unavailable

                        </span>

                    {/if}

                </div>

                <dl class="grid gap-4 md:grid-cols-2">

                    <div>

                        <dt class="text-xs text-content-secondary">

                            Current Manifest

                        </dt>

                        <dd class="mt-1 break-all
                                   font-mono text-sm
                                   text-content-primary">

                            {context.manifestId ?? 'Not issued'}

                        </dd>

                    </div>

                    <div>

                        <dt class="text-xs text-content-secondary">

                            Operational Revision

                        </dt>

                        <dd class="mt-1 text-sm text-white">

                            {context.operationalRevision}

                        </dd>

                    </div>

                    <div>

                        <dt class="text-xs text-content-secondary">

                            Blocking Findings

                        </dt>

                        <dd class="mt-1 text-sm text-white">

                            {blockingFindings.length}

                        </dd>

                    </div>

                    <div>

                        <dt class="text-xs text-content-secondary">

                            Current Authorization Records

                        </dt>

                        <dd class="mt-1 text-sm text-white">

                            {currentAuthorizations.length}

                        </dd>

                    </div>

                </dl>

                {#if blockingFindings.length > 0}

                    <div class="space-y-2">

                        <h5 class="text-sm font-medium
                                   text-red-300">

                            Blocking Requirements

                        </h5>

                        {#each blockingFindings as finding}

                            <div class="rounded-lg
                                        border border-red-900
                                        bg-red-950/30 p-3">

                                <p class="text-sm text-red-300">

                                    {finding.description}

                                </p>

                                <p class="mt-1 font-mono
                                          text-xs text-red-400">

                                    {finding.code}

                                </p>

                            </div>

                        {/each}

                    </div>

                {/if}

                {#if advisoryFindings.length > 0}

                    <div class="space-y-2">

                        <h5 class="text-sm font-medium
                                   text-content-secondary">

                            Operational Advisories

                        </h5>

                        {#each advisoryFindings as finding}

                            <div class="rounded-lg
                                        border border-border-default
                                        bg-surface-base p-3">

                                <p class="text-sm text-content-secondary">

                                    {finding.description}

                                </p>

                                <p class="mt-1 text-xs
                                          text-content-muted">

                                    {finding.severity}
                                    ·
                                    {finding.code}

                                </p>

                            </div>

                        {/each}

                    </div>

                {/if}

                {#if currentAuthorizations.length === 0}

                    <p class="rounded-lg border
                              border-amber-900
                              bg-amber-950/30 p-3
                              text-sm text-amber-300">

                        No authorization matches the
                        current issued manifest and
                        operational revision. Complete
                        the outstanding requirements
                        and obtain dispatch authorization.

                    </p>

                {/if}

            </div>

        {/if}

        <!-- Available lifecycle actions -->

        <div class="space-y-4 rounded-xl
                    border border-border-default
                    bg-surface-panel p-5">

            <h4 class="font-semibold text-white">

                Available Actions

            </h4>

            {#if availableActions.length === 0}

                <p class="text-sm text-content-secondary">

                    This movement is in a terminal status.
                    No further lifecycle transitions are
                    available through this panel.

                </p>

            {:else}

                <div class="flex flex-wrap gap-3">

                    {#each availableActions as action (action)}

                        <button
                                type="button"
                                onclick={() => selectAction(action)}
                                disabled={
                                submitting ||
                                (
                                    action === 'dispatch' &&
                                    !dispatchReady
                                )
                            }
                                class="rounded-lg border
                                   px-4 py-2 text-sm
                                   font-medium transition-colors
                                   disabled:cursor-not-allowed
                                   disabled:opacity-40
                                   {action === 'cancel'
                                       ? 'border-red-800 text-red-300 hover:bg-red-950'
                                       : 'border-action-primary text-action-accent hover:bg-action-muted'}
                                   {selectedAction === action
                                       ? 'ring-2 ring-action-accent'
                                       : ''}"
                        >

                            {actionLabels[action]}

                        </button>

                    {/each}

                </div>

            {/if}

            <!-- Explicit execution confirmation -->

            {#if selectedAction}

                <div class="space-y-4 rounded-lg
                            border border-border-strong
                            bg-surface-base p-4">

                    <div>

                        <h5 class="font-medium text-white">

                            Confirm {actionLabels[selectedAction]}

                        </h5>

                        <p class="mt-2 text-sm text-content-secondary">

                            {actionDescriptions[selectedAction]}

                        </p>

                    </div>

                    <!-- Explicit authorization selection -->

                    {#if selectedAction === 'dispatch'}

                        <div class="space-y-2">

                            <label
                                    for="execution-authorization"
                                    class="block text-sm
                                       font-medium text-content-secondary"
                            >

                                Dispatch Authorization

                            </label>

                            <select
                                    id="execution-authorization"
                                    bind:value={selectedAuthorizationId}
                                    onchange={() => confirmed = false}
                                    disabled={submitting}
                                    class="w-full rounded-lg
                                       border border-border-strong
                                       bg-surface-panel px-3 py-2
                                       text-sm text-white"
                            >

                                <option value="">

                                    Select an authorization

                                </option>

                                {#each currentAuthorizations as authorization (authorization.id)}

                                    <option value={authorization.id}>

                                        {formatDate(authorization.authorizedAt)}
                                        · Revision
                                        {authorization.operationalRevision}
                                        · {authorization.id.slice(0, 8)}

                                    </option>

                                {/each}

                            </select>

                        </div>

                        {#if selectedAuthorization}

                            <dl class="grid gap-4
                                       rounded-lg border
                                       border-border-default
                                       bg-surface-panel p-4
                                       md:grid-cols-2">

                                <div>

                                    <dt class="text-xs
                                               text-content-secondary">

                                        Authorization ID

                                    </dt>

                                    <dd class="mt-1 break-all
                                               font-mono text-xs
                                               text-white">

                                        {selectedAuthorization.id}

                                    </dd>

                                </div>

                                <div>

                                    <dt class="text-xs
                                               text-content-secondary">

                                        Authorized By

                                    </dt>

                                    <dd class="mt-1 break-all
                                               font-mono text-xs
                                               text-white">

                                        {selectedAuthorization.authorizedBy}

                                    </dd>

                                </div>

                                <div>

                                    <dt class="text-xs
                                               text-content-secondary">

                                        Authorized At

                                    </dt>

                                    <dd class="mt-1 text-sm
                                               text-white">

                                        {formatDate(
                                            selectedAuthorization.authorizedAt
                                        )}

                                    </dd>

                                </div>

                                <div>

                                    <dt class="text-xs
                                               text-content-secondary">

                                        Authorized Revision

                                    </dt>

                                    <dd class="mt-1 text-sm
                                               text-white">

                                        {selectedAuthorization.operationalRevision}

                                    </dd>

                                </div>

                                {#if selectedAuthorization.remarks}

                                    <div class="md:col-span-2">

                                        <dt class="text-xs
                                                   text-content-secondary">

                                            Authorization Remarks

                                        </dt>

                                        <dd class="mt-1 whitespace-pre-wrap
                                                   text-sm text-content-secondary">

                                            {selectedAuthorization.remarks}

                                        </dd>

                                    </div>

                                {/if}

                            </dl>

                        {/if}

                    {/if}

                    <!-- Operator confirmation -->

                    <label class="flex items-start
                                  gap-3 text-sm
                                  text-content-secondary">

                        <input
                                type="checkbox"
                                bind:checked={confirmed}
                                disabled={
                                submitting ||
                                (
                                    selectedAction === 'dispatch' &&
                                    (
                                        !dispatchReady ||
                                        selectedAuthorization === null
                                    )
                                )
                            }
                                class="mt-0.5 h-4 w-4
                                   rounded border-slate-600
                                   accent-action-primary"
                        />

                        <span>

                            {#if selectedAction === 'dispatch'}

                                I have reviewed the selected
                                authorization and operational
                                context and confirm execution
                                of this dispatch.

                            {:else}

                                I confirm this movement should
                                transition to
                                {formatStatus(
                                    targetStatuses[selectedAction]
                                )}.

                            {/if}

                        </span>

                    </label>

                    <!-- Execute or dismiss -->

                    <div class="flex flex-wrap gap-3">

                        <button
                                type="button"
                                onclick={execute}
                                disabled={!canExecute}
                                class="rounded-lg px-4 py-2
                                   text-sm font-medium
                                   text-white
                                   disabled:cursor-not-allowed
                                   disabled:opacity-40
                                   {selectedAction === 'cancel'
                                       ? 'bg-red-700 hover:bg-red-600'
                                       : 'bg-action-primary text-action-text hover:bg-action-accent'}"
                        >

                            {submitting
                                ? 'Executing...'
                                : `Confirm ${actionLabels[selectedAction]}`}

                        </button>

                        <button
                                type="button"
                                onclick={cancelSelection}
                                disabled={submitting}
                                class="rounded-lg border
                                   border-border-strong
                                   px-4 py-2 text-sm
                                   text-content-secondary
                                   hover:bg-surface-elevated
                                   disabled:opacity-40"
                        >

                            Dismiss

                        </button>

                    </div>

                </div>

            {/if}

        </div>

    {/if}

</section>