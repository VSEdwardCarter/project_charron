<script lang="ts">
    import { untrack } from 'svelte'

    import {
        getManifests,
        getManifestLifecycle,
        getManifestFreshness,
        type MovementManifest,
        type ManifestFreshnessAssessment
    } from '../../lib/api/movementManifests'

    import {
        getQualityVerifications,
        getQualityVerificationContext,
        completeQualityVerification,
        type MovementQualityVerification,
        type QualityVerificationChecks,
        type VerificationStatus
    } from '../../lib/api/movementQualityVerifications'

    import {
        isOperationalContention,
        isExecutionOutcomeUncertain,
        getOperationalErrorMessage
    } from '../../lib/api/apiError'

    let {
        movementId
    }: {
        movementId: string
    } = $props()


    const checklist: {
        key: keyof QualityVerificationChecks
        label: string
        description: string
    }[] = [
        {
            key: 'equipmentAssignmentVerified',
            label: 'Equipment Assignment',
            description:
                'Confirm physical equipment matches the issued manifest.'
        },
        {
            key: 'equipmentInspectionCompleted',
            label: 'Equipment Inspection',
            description:
                'Confirm required physical equipment inspections have been completed.'
        },
        {
            key: 'cargoReconciliationVerified',
            label: 'Cargo Reconciliation',
            description:
                'Confirm physical cargo identities and quantities match the issued manifest.'
        },
        {
            key: 'loadingArrangementVerified',
            label: 'Loading Arrangement',
            description:
                'Confirm the physical cargo arrangement matches the approved loading plan.'
        },
        {
            key: 'cargoSecurementVerified',
            label: 'Cargo Securement',
            description:
                'Confirm required cargo securement checks have been completed.'
        },
        {
            key: 'documentationVerified',
            label: 'Documentation',
            description:
                'Confirm required movement documentation is present and accurate.'
        }
    ]

    function emptyChecks(): QualityVerificationChecks {
        return {
            equipmentAssignmentVerified: false,
            equipmentInspectionCompleted: false,
            cargoReconciliationVerified: false,
            loadingArrangementVerified: false,
            cargoSecurementVerified: false,
            documentationVerified: false
        }
    }

    let issuedManifest =
        $state<MovementManifest | null>(null)

    let freshness =
        $state<ManifestFreshnessAssessment | null>(null)

    let history =
        $state<MovementQualityVerification[]>([])

    let verificationStatus =
        $state<VerificationStatus | null>(null)

    let inspectionRevision =
        $state<number | null>(null)

    let inspectionMovementId =
        $state<string | null>(null)

    let checks = $state<QualityVerificationChecks>(
        emptyChecks()
    )

    let remarks = $state('')
    let loading = $state(true)
    let submitting = $state(false)
    let error = $state('')
    let success = $state('')

    // Non-reactive request generation counters.
    // Prevent outdated responses from modifying current state.

    let refreshGeneration = 0
    let submissionGeneration = 0

    let completedCount = $derived(
        checklist.filter(item => checks[item.key]).length
    )

    let eligible = $derived(
        inspectionMovementId === movementId &&
        issuedManifest !== null &&
        freshness?.status === 'CURRENT' &&
        verificationStatus !== null &&
        verificationStatus !== 'NOT_ELIGIBLE' &&
        inspectionRevision !== null &&
        Number.isSafeInteger(inspectionRevision) &&
        inspectionRevision >= 0
    )

    let canSubmit = $derived(
        eligible &&
        completedCount === checklist.length &&
        !loading &&
        !submitting
    )

    // Reload when the selected movement changes.
    // Invalidate pending requests when the component is destroyed.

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

    async function refresh(
        selectedMovementId: string = movementId
    ): Promise<boolean> {

        const generation = ++refreshGeneration

        loading = true
        error = ''
        success = ''

        issuedManifest = null
        freshness = null
        history = []
        verificationStatus = null

        inspectionRevision = null
        inspectionMovementId = null

        checks = emptyChecks()
        remarks = ''

        try {

            const manifests =
                await getManifests(selectedMovementId)

            if (!isCurrentRefresh(
                generation,
                selectedMovementId
            )) {
                return false
            }

            const manifestStates = await Promise.all(
                manifests.map(async manifest => ({
                    manifest,
                    lifecycle: await getManifestLifecycle(
                        selectedMovementId,
                        manifest.id
                    )
                }))
            )

            if (!isCurrentRefresh(
                generation,
                selectedMovementId
            )) {
                return false
            }

            const issued = manifestStates.filter(
                item => item.lifecycle.status === 'ISSUED'
            )

            if (issued.length > 1) {

                throw new Error(
                    'Multiple issued manifests detected.'
                )
            }

            if (issued.length === 0) {
                return true
            }

            const selectedManifest = issued[0].manifest
            const manifestId = selectedManifest.id

            // Capture the revision before loading supporting data.
            // Never advance the inspection revision during submission.

            const context =
                await getQualityVerificationContext(
                    selectedMovementId,
                    manifestId
                )

            if (!isCurrentRefresh(
                generation,
                selectedMovementId
            )) {
                return false
            }

            if (
                context.movementId !== selectedMovementId ||
                context.manifestId !== manifestId
            ) {

                throw new Error(
                    'Quality verification context does not match ' +
                    'the selected movement and manifest.'
                )
            }

            if (
                !Number.isSafeInteger(
                    context.operationalRevision
                ) ||
                context.operationalRevision < 0
            ) {

                throw new Error(
                    'Invalid operational revision returned by the server.'
                )
            }

            const [
                freshnessResult,
                historyResult
            ] = await Promise.all([
                getManifestFreshness(
                    selectedMovementId,
                    manifestId
                ),
                getQualityVerifications(
                    selectedMovementId,
                    manifestId
                )
            ])

            if (!isCurrentRefresh(
                generation,
                selectedMovementId
            )) {
                return false
            }

            // Confirm that the context remained stable while the
            // supporting inspection information was being loaded.

            const confirmedContext =
                await getQualityVerificationContext(
                    selectedMovementId,
                    manifestId
                )

            if (!isCurrentRefresh(
                generation,
                selectedMovementId
            )) {
                return false
            }

            if (
                confirmedContext.movementId !==
                selectedMovementId ||
                confirmedContext.manifestId !==
                manifestId ||
                confirmedContext.operationalRevision !==
                context.operationalRevision ||
                confirmedContext.status !== context.status
            ) {

                throw new Error(
                    'The verification context changed while loading. ' +
                    'Refresh the workspace before beginning inspection.'
                )
            }

            issuedManifest = selectedManifest
            freshness = freshnessResult
            history = historyResult

            verificationStatus = confirmedContext.status

            inspectionRevision =
                context.operationalRevision

            inspectionMovementId =
                selectedMovementId

            return true

        } catch (err) {

            if (isCurrentRefresh(
                generation,
                selectedMovementId
            )) {

                error = getOperationalErrorMessage(
                    err,
                    'Unable to load quality verification'
                )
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

    async function submitVerification() {

        if (
            !canSubmit ||
            !issuedManifest ||
            inspectionRevision === null ||
            inspectionMovementId !== movementId
        ) {
            return
        }

        const selectedMovementId = movementId
        const selectedManifestId = issuedManifest.id

        const expectedOperationalRevision =
            inspectionRevision

        const submittedChecks = {
            ...checks
        }

        const submittedRemarks =
            remarks.trim() || null

        const generation = ++submissionGeneration

        submitting = true
        error = ''
        success = ''

        try {

            await completeQualityVerification(
                selectedMovementId,
                selectedManifestId,
                {
                    expectedOperationalRevision,
                    ...submittedChecks,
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

            const uncertain =
                isExecutionOutcomeUncertain(err)

            const contention =
                isOperationalContention(err)

            const message = getOperationalErrorMessage(
                err,
                'Unable to complete quality verification'
            )

            // Never carry completed inspection checks forward
            // into a newly loaded operational revision.

            const refreshed =
                await refresh(selectedMovementId)

            if (isCurrentSubmission(
                generation,
                selectedMovementId
            )) {

                if (!refreshed) {

                    error =
                        `${message}. Current verification state ` +
                        'could not be confirmed. Refresh before continuing.'

                } else if (uncertain) {

                    error =
                        'The verification submission outcome could not ' +
                        'be confirmed. Review the refreshed verification ' +
                        'status and history before submitting again. ' +
                        'Inspection checks must be completed again ' +
                        'before any subsequent submission.'

                } else if (contention) {

                    error =
                        'An operational conflict prevented verification. ' +
                        'Current state has been refreshed. Review the ' +
                        'operational revision and complete the ' +
                        'inspection checks again.'

                } else {

                    error =
                        message +
                        ' Reloaded inspection checks must be completed again.'
                }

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
                'Quality verification recorded successfully.'

            if (!refreshed) {

                error =
                    'Verification was recorded, but the workspace ' +
                    'could not be refreshed. Refresh before continuing.'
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

    function verificationStatusLabel(
        status: VerificationStatus | null
    ): string {

        switch (status) {

            case 'VERIFIED':
                return 'Verified'

            case 'VERIFICATION_REQUIRED':
                return 'Verification Required'

            case 'REVERIFICATION_REQUIRED':
                return 'Reverification Required'

            case 'NOT_ELIGIBLE':
                return 'Not Eligible'

            default:
                return 'Unknown'
        }
    }

    function verificationStatusColor(
        status: VerificationStatus | null
    ): string {

        switch (status) {

            case 'VERIFIED':
                return 'text-emerald-400'

            case 'VERIFICATION_REQUIRED':
            case 'REVERIFICATION_REQUIRED':
                return 'text-amber-400'

            case 'NOT_ELIGIBLE':
                return 'text-red-400'

            default:
                return 'text-content-secondary'
        }
    }

    function formatDate(value: string): string {

        return new Date(value).toLocaleString()
    }
</script>

<section class="space-y-5">

    <!-- QA/QC Header -->

    <div class="rounded-xl border border-border-default
                bg-surface-panel p-5">

        <div class="flex flex-wrap items-center
                    justify-between gap-3">

            <div>

                <h3 class="text-lg font-semibold text-white">
                    Operational QA/QC
                </h3>

                <p class="mt-1 text-sm text-content-secondary">
                    Physical verification against the issued manifest.
                </p>

            </div>

            <button
                    type="button"
                    onclick={() => void refresh()}
                    disabled={loading || submitting}
                    class="rounded-lg border border-border-strong
                       px-4 py-2 text-sm text-content-secondary
                       hover:bg-surface-elevated disabled:opacity-50"
            >
                Refresh
            </button>

        </div>

        {#if error}

            <div class="mt-4 rounded-lg border border-red-800
                        bg-red-950/40 p-3 text-sm text-red-300">

                {error}

            </div>

        {/if}

        {#if success}

            <div class="mt-4 rounded-lg border border-emerald-800
                        bg-emerald-950/40 p-3 text-sm text-emerald-300">

                {success}

            </div>

        {/if}

        {#if loading}

            <p class="mt-5 text-sm text-content-secondary">
                Loading quality verification workspace...
            </p>

        {:else if !issuedManifest && !error}

            <div class="mt-5 rounded-lg border border-amber-800
                        bg-amber-950/40 p-4 text-sm text-amber-300">

                An issued manifest is required before
                operational quality verification can begin.

            </div>

        {:else if issuedManifest && freshness}

            <div class="mt-5 grid gap-4 md:grid-cols-2 xl:grid-cols-5">

                <div class="rounded-lg border border-border-default p-4">

                    <p class="text-xs text-content-secondary">
                        Issued Manifest
                    </p>

                    <p class="mt-2 font-semibold text-white">
                        Version {issuedManifest.version}
                    </p>

                </div>

                <div class="rounded-lg border border-border-default p-4">

                    <p class="text-xs text-content-secondary">
                        Manifest Freshness
                    </p>

                    <p class="mt-2 font-semibold
                              {freshness.status === 'CURRENT'
                                ? 'text-emerald-400'
                                : 'text-red-400'}">

                        {freshness.status}

                    </p>

                </div>

                <div class="rounded-lg border border-border-default p-4">

                    <p class="text-xs text-content-secondary">
                        Operational Revision
                    </p>

                    <p class="mt-2 font-semibold text-white">

                        {inspectionRevision ?? 'Unknown'}

                    </p>

                </div>

                <div class="rounded-lg border border-border-default p-4">

                    <p class="text-xs text-content-secondary">
                        Recorded Verifications
                    </p>

                    <p class="mt-2 font-semibold text-white">
                        {history.length}
                    </p>

                </div>

                <div class="rounded-lg border border-border-default p-4">

                    <p class="text-xs text-content-secondary">
                        Verification Status
                    </p>

                    <p class="mt-2 font-semibold
                            {verificationStatusColor(verificationStatus)}">

                        {verificationStatusLabel(verificationStatus)}

                    </p>

                </div>

            </div>

            {#if verificationStatus === 'REVERIFICATION_REQUIRED'}

                <div class="mt-4 rounded-lg border border-amber-800
                            bg-amber-950/40 p-4 text-sm text-amber-300">

                    Operational changes have invalidated previous
                    quality verifications. A new physical verification
                    must be completed before dispatch readiness
                    requirements can be satisfied.

                    Previous verification records remain available
                    in the historical record.

                </div>

            {/if}

            {#if !eligible}

                <div class="mt-4 rounded-lg border border-amber-800
                            bg-amber-950/40 p-4 text-sm text-amber-300">

                    Quality verification is unavailable because
                    manifest eligibility or the operational
                    revision cannot be confirmed.

                    {#if freshness.reason}

                        <p class="mt-2">
                            {freshness.reason}
                        </p>

                    {/if}

                </div>

            {/if}

        {/if}

    </div>

    <!-- Verification Checklist -->

    {#if eligible && !loading}

        <div class="rounded-xl border border-border-default
                    bg-surface-panel p-5">

            <div class="flex flex-wrap items-center
                        justify-between gap-2">

                <h3 class="font-semibold text-white">
                    Operator Verification Checklist
                </h3>

                <span class="text-sm text-content-secondary">
                    {completedCount} / {checklist.length}
                </span>

            </div>

            <!-- Inspection revision binding -->

            <div class="mt-4 rounded-lg border border-border-strong
                        bg-surface-base/50 p-3">

                <p class="text-sm font-medium text-content-primary">

                    Inspection Revision: {inspectionRevision}

                </p>

                <p class="mt-1 text-xs text-content-secondary">

                    This inspection is bound to the operational
                    revision loaded when the workspace was opened
                    or refreshed.

                    Changes to operational data may invalidate
                    this inspection before submission.

                </p>

                <p class="mt-2 text-xs text-amber-400">

                    Refreshing this workspace clears all completed
                    checklist items and reviewer remarks.

                </p>

            </div>

            <div class="mt-4 h-2 overflow-hidden
                        rounded-full bg-surface-elevated">

                <div
                        class="h-full rounded-full bg-emerald-600
                           transition-all"
                        style:width={`${completedCount /
                        checklist.length * 100}%`}
                ></div>

            </div>

            <div class="mt-5 space-y-3">

                {#each checklist as item (item.key)}

                    <label class="flex cursor-pointer items-start
                                  gap-4 rounded-lg border
                                  border-border-default p-4
                                  hover:bg-surface-elevated/50">

                        <input
                                type="checkbox"
                                bind:checked={checks[item.key]}
                                disabled={submitting}
                                class="mt-1 h-5 w-5 accent-action-primary"
                        />

                        <div>

                            <p class="text-sm font-medium text-white">
                                {item.label}
                            </p>

                            <p class="mt-1 text-sm text-content-secondary">
                                {item.description}
                            </p>

                        </div>

                    </label>

                {/each}

            </div>

            <label
                    for="quality-remarks"
                    class="mt-5 block text-sm font-medium text-content-secondary"
            >
                Reviewer Remarks
            </label>

            <textarea
                    id="quality-remarks"
                    bind:value={remarks}
                    disabled={submitting}
                    rows="3"
                    placeholder="Record inspection observations..."
                    class="mt-2 w-full rounded-lg border
                       border-border-strong bg-surface-base
                       p-3 text-sm text-content-primary"
            ></textarea>

            <button
                    type="button"
                    onclick={submitVerification}
                    disabled={!canSubmit}
                    class="mt-4 rounded-lg bg-action-primary
                       px-5 py-2.5 text-sm font-medium
                       text-action-text hover:bg-action-accent
                       disabled:cursor-not-allowed
                       disabled:opacity-40"
            >

                {submitting
                    ? 'Recording Verification...'
                    : 'Complete Quality Verification'}

            </button>

            <p class="mt-3 text-xs text-content-secondary">
                Quality verification is attributed to your
                authenticated CHARRON account.
            </p>

            <p class="mt-2 text-xs text-content-secondary">

                Verification does not constitute dispatch authorization.

            </p>

        </div>

    {/if}

    <!-- Verification History -->

    {#if issuedManifest && !loading}

        <div class="rounded-xl border border-border-default
                    bg-surface-panel p-5">

            <h3 class="font-semibold text-white">
                Verification History
            </h3>

            <p class="mt-1 text-sm text-content-secondary">

                Completed records for manifest Version
                {issuedManifest.version}.

                Historical records do not necessarily represent
                verification of the current operational revision.

            </p>

            {#if history.length === 0}

                <p class="mt-4 text-sm text-content-muted">
                    No completed verifications recorded.
                </p>

            {:else}

                <div class="mt-4 space-y-3">

                    {#each history as record (record.id)}

                        <article class="rounded-lg border
                                        border-border-default p-4">

                            <div class="flex flex-wrap items-center
                                        justify-between gap-2">

                                <span class="text-sm font-medium
                                             text-emerald-400">

                                    Verification Completed

                                </span>

                                <span class="text-xs text-content-secondary">

                                    {formatDate(record.verifiedAt)}

                                </span>

                            </div>

                            <p class="mt-2 break-all text-xs
                                      text-content-secondary">

                                Reviewer: {record.reviewerId}

                            </p>

                            <p class="mt-2 text-sm text-content-secondary">

                                All six required checks acknowledged.

                            </p>

                            {#if record.remarks}

                                <p class="mt-2 text-sm text-content-secondary">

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