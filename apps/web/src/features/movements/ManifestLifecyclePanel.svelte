<script lang="ts">
    import { onMount } from 'svelte'

    import {
        getManifestLifecycle,
        getManifestFreshness,
        reviewManifest,
        issueManifest,
        type ManifestLifecycle,
        type ManifestFreshnessAssessment
    } from '../../lib/api/movementManifests'

    import {
        isOperationalContention,
        isExecutionOutcomeUncertain,
        getOperationalErrorMessage
    } from '../../lib/api/apiError'

    let {
        movementId,
        manifestId
    }: {
        movementId: string
        manifestId: string
    } = $props()


    let lifecycle = $state<ManifestLifecycle | null>(null)
    let freshness = $state<ManifestFreshnessAssessment | null>(null)

    let loading = $state(true)
    let submitting = $state(false)
    let error = $state('')
    let success = $state('')
    let remarks = $state('')

    let canReview = $derived(
        !loading &&
        !submitting &&
        lifecycle?.status === 'DRAFT' &&
        freshness?.status === 'CURRENT'
    )

    let canIssue = $derived(
        !loading &&
        !submitting &&
        lifecycle?.status === 'REVIEWED' &&
        freshness?.status === 'CURRENT'
    )

    onMount(() => {
        void refresh()
    })

    async function refresh(): Promise<void> {

        loading = true
        error = ''

        lifecycle = null
        freshness = null

        try {

            const [lifecycleResult, freshnessResult] =
                await Promise.all([
                    getManifestLifecycle(movementId, manifestId),
                    getManifestFreshness(movementId, manifestId)
                ])

            lifecycle = lifecycleResult
            freshness = freshnessResult

        } catch (err) {

            error = getOperationalErrorMessage(
                err,
                'Unable to retrieve manifest lifecycle'
            )

        } finally {

            loading = false
        }
    }

    async function transition(
        action: 'review' | 'issue'
    ): Promise<void> {

        if (action === 'review' && !canReview) return
        if (action === 'issue' && !canIssue) return

        submitting = true
        error = ''
        success = ''

        try {

            const request = {
                remarks: remarks.trim() || null
            }

            lifecycle = action === 'review'
                ? await reviewManifest(
                    movementId,
                    manifestId,
                    request
                )
                : await issueManifest(
                    movementId,
                    manifestId,
                    request
                )

            remarks = ''

            await refresh()

            success = action === 'review'
                ? 'Manifest reviewed successfully.'
                : 'Manifest issued successfully.'

            if (!lifecycle || !freshness) {

                error =
                    'The manifest transition succeeded, but the ' +
                    'current lifecycle state could not be retrieved. ' +
                    'Refresh before continuing.'
            }

        } catch (err) {

            const uncertain =
                isExecutionOutcomeUncertain(err)

            const contention =
                isOperationalContention(err)

            const transitionError =
                getOperationalErrorMessage(
                    err,
                    'Manifest transition failed'
                )

            await refresh()

            if (!lifecycle || !freshness) {

                error =
                    `${transitionError}. Current manifest state ` +
                    'could not be verified. Refresh before continuing.'

            } else if (uncertain) {

                error =
                    'The manifest transition outcome could not be ' +
                    'confirmed. Review the refreshed lifecycle status ' +
                    'and history before attempting another transition.'

            } else if (contention) {

                error =
                    'An operational conflict prevented the manifest ' +
                    'transition. Current state has been refreshed. ' +
                    'Review the records before trying again.'

            } else {

                error = transitionError
            }

        } finally {

            submitting = false
        }
    }

    function statusClass(status: string): string {
        switch (status) {
            case 'CURRENT':
            case 'ISSUED':
                return 'bg-emerald-950 text-emerald-400'

            case 'REVIEWED':
                return 'bg-blue-950 text-blue-300'

            case 'STALE':
                return 'bg-red-950 text-red-300'

            case 'UNVERIFIABLE':
                return 'bg-amber-950 text-amber-300'

            case 'SUPERSEDED':
                return 'bg-purple-950 text-purple-300'

            default:
                return 'bg-surface-elevated text-content-primary'
        }
    }

    function formatDate(value: string): string {
        return new Date(value).toLocaleString()
    }
</script>

<section class="rounded-lg border border-border-default bg-surface-panel p-5">

    <div class="mb-4 flex items-center justify-between">
        <div>
            <h3 class="text-lg font-semibold text-white">
                Manifest Lifecycle
            </h3>

            <p class="text-sm text-content-secondary">
                Review, issuance, and historical accountability
            </p>
        </div>

        <button
                class="rounded border border-border-strong px-3 py-2 text-sm
                   hover:bg-surface-elevated disabled:opacity-50"
                onclick={refresh}
                disabled={loading || submitting}
        >
            Refresh
        </button>
    </div>

    {#if error}
        <div class="mb-4 rounded border border-red-800 bg-red-950/40 p-3
                    text-sm text-red-300">
            {error}
        </div>
    {/if}

    {#if success}
        <div class="mb-4 rounded border border-emerald-800 bg-emerald-950/40 p-3
                    text-sm text-emerald-400">
            {success}
        </div>
    {/if}

    {#if loading}
        <p class="text-sm text-content-secondary">
            Loading manifest lifecycle...
        </p>

    {:else if lifecycle && freshness}

        <div class="mb-5 grid grid-cols-1 gap-4 md:grid-cols-2">

            <div class="rounded border border-border-default p-4">
                <p class="mb-2 text-sm text-content-secondary">
                    Lifecycle Status
                </p>

                <span class="rounded px-3 py-1 text-sm font-semibold
                             {statusClass(lifecycle.status)}">
                    {lifecycle.status}
                </span>
            </div>

            <div class="rounded border border-border-default p-4">
                <p class="mb-2 text-sm text-content-secondary">
                    Operational Freshness
                </p>

                <span class="rounded px-3 py-1 text-sm font-semibold
                             {statusClass(freshness.status)}">
                    {freshness.status}
                </span>
            </div>

        </div>

        {#if freshness.status !== 'CURRENT'}

            <div class="mb-4 rounded border border-amber-800
                        bg-amber-950/40 p-4 text-sm text-amber-300">

                <p class="font-semibold">
                    Manifest is not confirmed current
                </p>

                {#if freshness.reason}
                    <p class="mt-1">{freshness.reason}</p>
                {/if}

                {#if freshness.changes.length > 0}
                    <ul class="mt-2 list-disc pl-5">
                        {#each freshness.changes as change}
                            <li>{change.replaceAll('_', ' ')}</li>
                        {/each}
                    </ul>
                {/if}

                <p class="text-xs text-content-secondary">
                    Review and issuance are attributed to your
                    authenticated CHARRON account.
                </p>

            </div>

        {/if}

        {#if lifecycle.status === 'DRAFT' ||
        lifecycle.status === 'REVIEWED'}

            <div class="mb-5 space-y-3">

                <label
                        for="manifest-remarks"
                        class="block text-sm font-medium text-content-primary"
                >
                    Remarks (optional)
                </label>

                <textarea
                        id="manifest-remarks"
                        bind:value={remarks}
                        disabled={submitting}
                        rows="2"
                        placeholder="Enter review or issuance remarks..."
                        class="w-full rounded border border-border-strong p-2 text-sm"
                ></textarea>

                <div class="flex gap-3">

                    <button
                            onclick={() => transition('review')}
                            disabled={!canReview}
                            class="rounded bg-action-primary px-4 py-2 text-sm
                               font-medium text-action-text hover:bg-action-accent
                               disabled:cursor-not-allowed disabled:opacity-40"
                    >
                        Review Manifest
                    </button>

                    <button
                            onclick={() => transition('issue')}
                            disabled={!canIssue}
                            class="rounded bg-action-primary px-4 py-2 text-sm
                               font-medium text-action-text hover:bg-action-accent
                               disabled:cursor-not-allowed disabled:opacity-40"
                    >
                        Issue Manifest
                    </button>

                </div>


            </div>

        {/if}

        <div class="border-t border-border-default pt-4">

            <h4 class="mb-3 font-semibold text-white">
                Lifecycle History
            </h4>

            <div class="mb-3 rounded bg-surface-elevated p-3 text-sm">
                <p class="font-medium text-content-primary">
                    Manifest Generated
                </p>

                <p class="text-content-secondary">
                    {formatDate(lifecycle.generatedAt)}
                </p>
            </div>

            {#each lifecycle.events as event (event.id)}

                <div class="mb-3 rounded border border-border-default p-3">

                    <div class="flex flex-wrap items-center gap-2 text-sm">

                        <span class="rounded px-2 py-1
                                     {statusClass(event.previousStatus)}">
                            {event.previousStatus}
                        </span>

                        <span class="text-content-secondary">→</span>

                        <span class="rounded px-2 py-1
                                     {statusClass(event.newStatus)}">
                            {event.newStatus}
                        </span>

                    </div>

                    <p class="mt-2 text-xs text-content-secondary">
                        {formatDate(event.recordedAt)}
                    </p>

                    <p class="mt-1 break-all text-xs text-content-secondary">
                        Actor: {event.actorId}
                    </p>

                    {#if event.remarks}
                        <p class="mt-2 text-sm text-content-primary">
                            {event.remarks}
                        </p>
                    {/if}

                </div>

            {/each}

        </div>

    {/if}

</section>