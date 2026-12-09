<script lang="ts">
    import { untrack } from 'svelte'

    import {
        getDispatchAuthorizationContext,
        getDispatchAuthorizationHistory,
        authorizeMovementDispatch,
        type DispatchAuthorizationContext,
        type MovementDispatchAuthorization
    } from '../../lib/api/movementDispatchAuthorizations'

    import type {
        DispatchFinding
    } from '../../lib/api/dispatchAssessment'

    import {
        ApiError,
        isExecutionOutcomeUncertain,
        getOperationalErrorMessage
    } from '../../lib/api/apiError'

    let {
        movementId
    }: {
        movementId: string
    } = $props()



    // ========================================================
    // Workspace state
    // ========================================================

    let context =
        $state<DispatchAuthorizationContext | null>(null)

    let history =
        $state<MovementDispatchAuthorization[]>([])

    let approved = $state(false)
    let remarks = $state('')

    let loading = $state(true)
    let submitting = $state(false)

    let error = $state('')
    let errorCode = $state<string | null>(null)
    let success = $state('')

    let loadedMovementId =
        $state<string | null>(null)

    let lastRefreshedAt =
        $state<string | null>(null)

    // Non-reactive request generation counters.

    let refreshGeneration = 0
    let submissionGeneration = 0

    // ========================================================
    // Derived operational state
    // ========================================================

    let blockers = $derived(
        context?.assessment.findings.filter(
            finding => finding.severity === 'BLOCKER'
        ) ?? []
    )

    let warnings = $derived(
        context?.assessment.findings.filter(
            finding => finding.severity === 'WARNING'
        ) ?? []
    )

    let informational = $derived(
        context?.assessment.findings.filter(
            finding => finding.severity === 'INFO'
        ) ?? []
    )

    let matchingAuthorizations = $derived(
        history.filter(record =>
            context !== null &&
            context.manifestId !== null &&
            record.movementId === movementId &&
            record.manifestId === context.manifestId &&
            record.operationalRevision ===
            context.operationalRevision
        )
    )

    let currentAuthorization = $derived(
        context?.eligibleForAuthorization === true &&
        blockers.length === 0
            ? matchingAuthorizations[0] ?? null
            : null
    )

    let eligible = $derived(
        loadedMovementId === movementId &&
        context !== null &&
        context.movementId === movementId &&
        context.manifestId !== null &&
        context.eligibleForAuthorization &&
        blockers.length === 0 &&
        Number.isSafeInteger(context.operationalRevision) &&
        context.operationalRevision >= 0
    )

    let canSubmit = $derived(
        eligible &&
        currentAuthorization === null &&
        approved &&
        !loading &&
        !submitting
    )

    // ========================================================
    // Movement selection lifecycle
    // ========================================================

    $effect(() => {

        const selectedMovementId = movementId

        untrack(() => {

            submissionGeneration++

            submitting = false

            void refresh(selectedMovementId)
        })

        return () => {

            refreshGeneration++
            submissionGeneration++
        }
    })

    function isCurrentRefresh(
        generation: number,
        selectedMovementId: string
    ): boolean {

        return generation === refreshGeneration &&
            selectedMovementId === movementId
    }

    function isCurrentSubmission(
        generation: number,
        selectedMovementId: string
    ): boolean {

        return generation === submissionGeneration &&
            selectedMovementId === movementId
    }

    // ========================================================
    // Review context validation
    // ========================================================

    function validateContext(
        result: DispatchAuthorizationContext,
        selectedMovementId: string
    ): void {

        if (
            result.movementId !== selectedMovementId ||
            result.assessment.movementId !== selectedMovementId
        ) {

            throw new Error(
                'Authorization context does not match ' +
                'the selected movement.'
            )
        }

        if (
            !Number.isSafeInteger(
                result.operationalRevision
            ) ||
            result.operationalRevision < 0
        ) {

            throw new Error(
                'Invalid operational revision returned by the server.'
            )
        }
    }

    function findingsSignature(
        findings: DispatchFinding[]
    ): string {

        return JSON.stringify(
            findings.map(finding =>
                JSON.stringify([
                    finding.code,
                    finding.severity,
                    finding.description
                ])
            ).sort()
        )
    }

    function contextsMatch(
        first: DispatchAuthorizationContext,
        second: DispatchAuthorizationContext
    ): boolean {

        return first.movementId === second.movementId &&
            first.manifestId === second.manifestId &&
            first.operationalRevision ===
            second.operationalRevision &&
            first.eligibleForAuthorization ===
            second.eligibleForAuthorization &&
            findingsSignature(first.assessment.findings) ===
            findingsSignature(second.assessment.findings)
    }

    // ========================================================
    // Refresh authorization workspace
    // ========================================================

    async function refresh(
        selectedMovementId: string = movementId,
        preserveRemarks: boolean = false
    ): Promise<boolean> {

        const generation = ++refreshGeneration

        const retainedRemarks =
            preserveRemarks &&
            loadedMovementId === selectedMovementId
                ? remarks
                : ''

        loading = true

        error = ''
        errorCode = null
        success = ''

        context = null
        history = []
        loadedMovementId = null
        lastRefreshedAt = null

        // Approval never survives a refreshed context.

        approved = false
        remarks = retainedRemarks

        try {

            const initialContext =
                await getDispatchAuthorizationContext(
                    selectedMovementId
                )

            if (!isCurrentRefresh(
                generation,
                selectedMovementId
            )) {
                return false
            }

            validateContext(
                initialContext,
                selectedMovementId
            )

            const authorizationHistory =
                await getDispatchAuthorizationHistory(
                    selectedMovementId
                )

            if (!isCurrentRefresh(
                generation,
                selectedMovementId
            )) {
                return false
            }

            // Confirm that readiness and revision remained
            // stable while authorization history was loaded.

            const confirmedContext =
                await getDispatchAuthorizationContext(
                    selectedMovementId
                )

            if (!isCurrentRefresh(
                generation,
                selectedMovementId
            )) {
                return false
            }

            validateContext(
                confirmedContext,
                selectedMovementId
            )

            if (!contextsMatch(
                initialContext,
                confirmedContext
            )) {

                throw new Error(
                    'Authorization context changed while loading. ' +
                    'Refresh the workspace before beginning review.'
                )
            }

            if (authorizationHistory.some(record =>
                record.movementId !== selectedMovementId ||
                !Number.isSafeInteger(
                    record.operationalRevision
                ) ||
                record.operationalRevision < 0
            )) {

                throw new Error(
                    'Invalid authorization history returned by the server.'
                )
            }

            context = confirmedContext
            history = authorizationHistory

            loadedMovementId = selectedMovementId
            lastRefreshedAt = new Date().toISOString()

            return true

        } catch (err) {

            if (isCurrentRefresh(
                generation,
                selectedMovementId
            )) {

                error = getOperationalErrorMessage(
                    err,
                    'Unable to load dispatch authorization'
                )

                errorCode =
                    err instanceof ApiError
                        ? err.code
                        : null
            }

            return false

        } finally {

            if (isCurrentRefresh(
                generation,
                selectedMovementId
            )) {

                loading = false
            }
        }
    }

    // ========================================================
    // Conflict handling
    // ========================================================

    function conflictMessage(
        err: unknown
    ): string {

        if (isExecutionOutcomeUncertain(err)) {

            return (
                'The authorization submission outcome could not be ' +
                'confirmed. Review the authorization history after ' +
                'refreshing before attempting another submission.'
            )
        }

        if (err instanceof ApiError) {

            switch (err.code) {

                case 'OPERATIONAL_REVISION_CHANGED':

                    return 'Operational data changed during review. ' +
                        'Review the updated revision before authorizing.'

                case 'ISSUED_MANIFEST_CHANGED':

                    return 'The issued manifest changed during review. ' +
                        'Review the replacement manifest before authorizing.'

                case 'DISPATCH_READINESS_BLOCKED':

                    return 'Dispatch readiness requirements are not satisfied. ' +
                        'Resolve the outstanding blocking findings.'

                case 'MOVEMENT_NOT_PLANNED':

                    return 'This movement is no longer in PLANNED status. ' +
                        'Dispatch authorization is unavailable.'

                case 'MANIFEST_NOT_ISSUED':

                    return 'An issued manifest is required before ' +
                        'dispatch authorization.'

                case 'MANIFEST_ISSUANCE_CONFLICT':

                    return 'Multiple issued manifests were detected. ' +
                        'Resolve the manifest lifecycle conflict.'
            }
        }

        return getOperationalErrorMessage(
            err,
            'Unable to authorize movement dispatch'
        )
    }

    // ========================================================
    // Submit explicit human authorization
    // ========================================================

    async function submitAuthorization(): Promise<void> {

        if (
            !canSubmit ||
            context === null ||
            context.manifestId === null ||
            loadedMovementId !== movementId
        ) {
            return
        }

        const selectedMovementId = movementId

        // Capture the reviewed context. Never substitute
        // a newer revision or manifest during submission.

        const expectedManifestId =
            context.manifestId

        const expectedOperationalRevision =
            context.operationalRevision

        const submittedRemarks =
            remarks.trim() || null

        const generation = ++submissionGeneration

        submitting = true
        approved = false

        error = ''
        errorCode = null
        success = ''

        try {

            await authorizeMovementDispatch(
                selectedMovementId,
                {
                    expectedManifestId,
                    expectedOperationalRevision,
                    remarks: submittedRemarks
                }
            )

        } catch (err) {

            if (!isCurrentSubmission(
                generation,
                selectedMovementId
            )) {
                return
            }

            const message = conflictMessage(err)

            const submittedErrorCode =
                err instanceof ApiError
                    ? err.code
                    : null

            // Refresh context and history after rejection or
            // an uncertain submission outcome.
            //
            // Preserve remarks, but never preserve approval.

            const refreshed =
                await refresh(
                    selectedMovementId,
                    true
                )

            if (isCurrentSubmission(
                generation,
                selectedMovementId
            )) {

                errorCode = submittedErrorCode

                error = message +
                    (refreshed
                        ? ' Explicit approval is required for any new submission.'
                        : ' Workspace refresh failed. Refresh manually before continuing.')

                submitting = false
            }

            return
        }

        if (!isCurrentSubmission(
            generation,
            selectedMovementId
        )) {
            return
        }

        try {

            const refreshed =
                await refresh(selectedMovementId)

            if (!isCurrentSubmission(
                generation,
                selectedMovementId
            )) {
                return
            }

            success =
                'Dispatch authorization recorded successfully.'

            if (!refreshed) {

                error =
                    'Authorization was recorded, but the workspace ' +
                    'could not be refreshed. Refresh before continuing.'

            } else if (!currentAuthorization) {

                error =
                    'Authorization was recorded, but current operational ' +
                    'conditions no longer establish dispatch eligibility.'
            }

        } finally {

            if (isCurrentSubmission(
                generation,
                selectedMovementId
            )) {

                submitting = false
            }
        }
    }

    // ========================================================
    // Authorization status presentation
    // ========================================================

    function statusLabel(): string {

        if (
            context === null ||
            loadedMovementId !== movementId
        ) {
            return 'Unknown'
        }

        if (currentAuthorization !== null) {
            return 'Authorized at Last Refresh'
        }

        if (matchingAuthorizations.length > 0) {
            return 'Authorization Not Currently Usable'
        }

        if (history.length > 0) {
            return 'Reauthorization Required'
        }

        if (eligible) {
            return 'Authorization Required'
        }

        return 'Not Eligible'
    }

    function statusColor(): string {

        if (
            context === null ||
            loadedMovementId !== movementId
        ) {
            return 'text-content-secondary'
        }

        if (currentAuthorization !== null) {
            return 'text-emerald-400'
        }

        if (eligible) {
            return 'text-amber-400'
        }

        return 'text-red-400'
    }

    function recordStatus(
        record: MovementDispatchAuthorization
    ): string {

        if (context === null) {
            return 'Historical Record'
        }

        const matchesContext =
            record.movementId === context.movementId &&
            record.manifestId === context.manifestId &&
            record.operationalRevision ===
            context.operationalRevision

        if (!matchesContext) {
            return 'Historical — Outdated'
        }

        if (
            !context.eligibleForAuthorization ||
            blockers.length > 0
        ) {
            return 'Revision Matches — Not Currently Usable'
        }

        return 'Current at Last Refresh'
    }

    function recordStatusColor(
        record: MovementDispatchAuthorization
    ): string {

        return recordStatus(record) === 'Current at Last Refresh'
            ? 'text-emerald-400'
            : 'text-content-secondary'
    }

    function formatDate(value: string): string {

        return new Date(value).toLocaleString()
    }
</script>

<section class="space-y-5">

    <!-- Authorization Header -->

    <div class="rounded-xl border border-border-default
                bg-surface-panel p-5">

        <div class="flex flex-wrap items-center
                    justify-between gap-3">

            <div>

                <h3 class="text-lg font-semibold text-white">
                    Dispatch Authorization
                </h3>

                <p class="mt-1 text-sm text-content-secondary">
                    Explicit human approval of a movement's
                    issued manifest and operational revision.
                </p>

            </div>

            <button
                    type="button"
                    onclick={() => void refresh(movementId, true)}
                    disabled={loading || submitting}
                    class="rounded-lg border border-border-strong
                       px-4 py-2 text-sm text-content-secondary
                       hover:bg-surface-elevated disabled:opacity-50"
            >
                {loading ? 'Refreshing...' : 'Refresh Review'}
            </button>

        </div>

        {#if error}

            <div
                    role="alert"
                    class="mt-4 rounded-lg border border-red-800
                       bg-red-950/40 p-3 text-sm text-red-300"
            >

                {#if errorCode}

                    <p class="mb-1 text-xs font-semibold">
                        {errorCode}
                    </p>

                {/if}

                {error}

            </div>

        {/if}

        {#if success}

            <div
                    role="status"
                    class="mt-4 rounded-lg border border-emerald-800
                       bg-emerald-950/40 p-3 text-sm text-emerald-300"
            >
                {success}
            </div>

        {/if}

        {#if loading}

            <p class="mt-5 text-sm text-content-secondary">
                Loading dispatch authorization workspace...
            </p>

        {:else if context && loadedMovementId === movementId}

            <div class="mt-5 grid gap-4
                        md:grid-cols-2 xl:grid-cols-4">

                <div class="rounded-lg border border-border-default p-4">

                    <p class="text-xs text-content-secondary">
                        Authorization Status
                    </p>

                    <p class="mt-2 font-semibold {statusColor()}">
                        {statusLabel()}
                    </p>

                </div>

                <div class="rounded-lg border border-border-default p-4">

                    <p class="text-xs text-content-secondary">
                        Operational Revision
                    </p>

                    <p class="mt-2 font-semibold text-white">
                        {context.operationalRevision}
                    </p>

                </div>

                <div class="rounded-lg border border-border-default p-4">

                    <p class="text-xs text-content-secondary">
                        Blocking Findings
                    </p>

                    <p class="mt-2 font-semibold
                              {blockers.length > 0
                                ? 'text-red-400'
                                : 'text-emerald-400'}">

                        {blockers.length}

                    </p>

                </div>

                <div class="rounded-lg border border-border-default p-4">

                    <p class="text-xs text-content-secondary">
                        Recorded Authorizations
                    </p>

                    <p class="mt-2 font-semibold text-white">
                        {history.length}
                    </p>

                </div>

            </div>

            <div class="mt-4 rounded-lg border border-border-default p-4">

                <p class="text-xs text-content-secondary">
                    Issued Manifest ID
                </p>

                <p class="mt-2 break-all text-sm text-content-primary">

                    {context.manifestId ?? 'No uniquely issued manifest'}

                </p>

                {#if lastRefreshedAt}

                    <p class="mt-2 text-xs text-content-muted">

                        Last reviewed data refresh:
                        {formatDate(lastRefreshedAt)}

                    </p>

                {/if}

            </div>

            {#if currentAuthorization}

                <div class="mt-4 rounded-lg border border-emerald-800
                            bg-emerald-950/30 p-4">

                    <p class="font-medium text-emerald-300">
                        Current Dispatch Authorization
                    </p>

                    <p class="mt-2 text-sm text-content-secondary">

                        Authorization recorded for operational
                        revision {currentAuthorization.operationalRevision}.

                    </p>

                    <p class="mt-2 text-xs text-content-secondary">

                        Authorized:
                        {formatDate(currentAuthorization.authorizedAt)}

                    </p>

                    <p class="mt-2 break-all text-xs text-content-secondary">

                        Authorization ID:
                        {currentAuthorization.id}

                    </p>

                    <p class="mt-3 text-xs text-amber-400">

                        Authorization is not dispatch execution.
                        Operational readiness must be revalidated
                        when the movement is dispatched.

                    </p>

                </div>

            {:else if history.length > 0 && matchingAuthorizations.length === 0}

                <div class="mt-4 rounded-lg border border-amber-800
                            bg-amber-950/30 p-4 text-sm text-amber-300">

                    Previous authorizations do not match the current
                    issued manifest and operational revision.

                    Historical authorization records remain preserved.

                    A new authorization is required once all
                    readiness requirements are satisfied.

                </div>

            {:else if matchingAuthorizations.length > 0}

                <div class="mt-4 rounded-lg border border-amber-800
                            bg-amber-950/30 p-4 text-sm text-amber-300">

                    An authorization matches the loaded revision,
                    but current readiness requirements prevent
                    its operational use.

                </div>

            {/if}

        {/if}

    </div>

    <!-- Readiness Findings -->

    {#if context && !loading && loadedMovementId === movementId}

        <div class="rounded-xl border border-border-default
                    bg-surface-panel p-5">

            <h3 class="font-semibold text-white">
                Authorization Readiness
            </h3>

            <p class="mt-1 text-sm text-content-secondary">

                Backend assessment of operational requirements
                for the selected movement.

            </p>

            {#if blockers.length === 0}

                <div class="mt-4 rounded-lg border border-emerald-800
                            bg-emerald-950/30 p-3 text-sm text-emerald-300">

                    No blocking findings at the last refresh.

                </div>

            {:else}

                <div class="mt-4 rounded-lg border border-red-800
                            bg-red-950/30 p-3 text-sm text-red-300">

                    Resolve all blocking findings before
                    authorizing this movement.

                </div>

            {/if}

            {#if context.assessment.findings.length > 0}

                <div class="mt-4 space-y-3">

                    {#each [
                        ...blockers,
                        ...warnings,
                        ...informational
                    ] as finding, index (finding.code + '-' + index)}

                        <article class="rounded-lg border p-3
                            {finding.severity === 'BLOCKER'
                                ? 'border-red-900 bg-red-950/20'
                                : finding.severity === 'WARNING'
                                    ? 'border-amber-900 bg-amber-950/20'
                                    : 'border-border-strong bg-surface-base'}">

                            <div class="flex flex-wrap
                                        items-center gap-2">

                                <span class="text-xs font-semibold
                                    {finding.severity === 'BLOCKER'
                                        ? 'text-red-300'
                                        : finding.severity === 'WARNING'
                                            ? 'text-amber-300'
                                            : 'text-sky-300'}">

                                    {finding.severity}

                                </span>

                                <span class="break-all text-xs
                                             text-content-muted">

                                    {finding.code}

                                </span>

                            </div>

                            <p class="mt-2 text-sm text-content-primary">

                                {finding.description}

                            </p>

                        </article>

                    {/each}

                </div>

            {/if}

        </div>

    {/if}

    <!-- Explicit Human Authorization -->

    {#if eligible && !currentAuthorization && !loading && context}

        <div class="rounded-xl border border-border-default
                    bg-surface-panel p-5">

            <h3 class="font-semibold text-white">
                Authorizing Individual Review
            </h3>

            <p class="mt-2 text-sm text-content-secondary">

                Review the movement's issued manifest,
                physical QA/QC, and outstanding advisory
                findings before granting authorization.

            </p>

            <div class="mt-4 rounded-lg border border-border-strong
                        bg-surface-base/50 p-4">

                <p class="text-sm font-medium text-content-primary">

                    Authorization Revision:
                    {context.operationalRevision}

                </p>

                <p class="mt-2 text-xs text-content-secondary">

                    Approval is bound to the displayed manifest
                    and operational revision. The server will
                    reject an authorization if either changes
                    before submission.

                </p>

                <p class="mt-2 text-xs text-amber-400">

                    Refreshing the review clears approval confirmation.
                    Remarks are retained for manual review.

                </p>

            </div>

            <label class="mt-5 flex cursor-pointer items-start
                          gap-4 rounded-lg border border-border-strong
                          p-4 hover:bg-surface-elevated/50">

                <input
                        type="checkbox"
                        bind:checked={approved}
                        disabled={submitting}
                        class="mt-1 h-5 w-5 accent-action-primary"
                />

                <span>

                    <span class="block text-sm font-medium text-white">

                        I approve this movement for dispatch.

                    </span>

                    <span class="mt-1 block text-sm text-content-secondary">

                        I have reviewed the issued manifest,
                        operational readiness findings, and
                        required physical quality verification
                        for the displayed operational revision.

                    </span>

                </span>

            </label>

            <label
                    for="dispatch-authorization-remarks"
                    class="mt-5 block text-sm font-medium text-content-secondary"
            >

                Authorization Remarks

            </label>

            <textarea
                    id="dispatch-authorization-remarks"
                    bind:value={remarks}
                    disabled={submitting}
                    rows="3"
                    placeholder="Record authorization observations or remarks..."
                    class="mt-2 w-full rounded-lg border
                       border-border-strong bg-surface-base
                       p-3 text-sm text-content-primary"
            ></textarea>

            <button
                    type="button"
                    onclick={submitAuthorization}
                    disabled={!canSubmit}
                    class="mt-4 rounded-lg bg-action-primary
                       px-5 py-2.5 text-sm font-medium
                       text-action-text hover:bg-action-accent
                       disabled:cursor-not-allowed
                       disabled:opacity-40"
            >

                {submitting
                    ? 'Recording Authorization...'
                    : 'Authorize Dispatch'}

            </button>

            <p class="mt-3 text-xs text-content-secondary">
                Dispatch authorization is attributed to your
                authenticated CHARRON account.
            </p>

            <p class="mt-2 text-xs text-content-secondary">

                This action records authorization only.
                It does not change the movement status to DISPATCHED.

            </p>

        </div>

    {/if}

    <!-- Authorization History -->

    {#if context && !loading && loadedMovementId === movementId}

        <div class="rounded-xl border border-border-default
                    bg-surface-panel p-5">

            <h3 class="font-semibold text-white">
                Dispatch Authorization History
            </h3>

            <p class="mt-1 text-sm text-content-secondary">

                Historical authorization records are retained
                even when operational changes invalidate
                their current eligibility.

            </p>

            {#if history.length === 0}

                <p class="mt-4 text-sm text-content-muted">

                    No dispatch authorizations recorded.

                </p>

            {:else}

                <div class="mt-4 space-y-3">

                    {#each history as record (record.id)}

                        <article class="rounded-lg border
                                        border-border-default p-4">

                            <div class="flex flex-wrap items-center
                                        justify-between gap-2">

                                <span class="text-sm font-medium
                                             {recordStatusColor(record)}">

                                    {recordStatus(record)}

                                </span>

                                <span class="text-xs text-content-secondary">

                                    {formatDate(record.authorizedAt)}

                                </span>

                            </div>

                            <p class="mt-2 text-sm text-content-secondary">

                                Operational Revision:
                                {record.operationalRevision}

                            </p>

                            <p class="mt-2 break-all text-xs
                                      text-content-secondary">

                                Manifest: {record.manifestId}

                            </p>

                            <p class="mt-2 break-all text-xs
                                      text-content-secondary">

                                Authorized By: {record.authorizedBy}

                            </p>

                            <p class="mt-2 break-all text-xs
                                      text-content-muted">

                                Record ID: {record.id}

                            </p>

                            {#if record.remarks}

                                <p class="mt-3 whitespace-pre-wrap
                                          text-sm text-content-secondary">

                                    {record.remarks}

                                </p>

                            {/if}

                        </article>

                    {/each}

                </div>

            {/if}

        </div>

    {/if}

</section>