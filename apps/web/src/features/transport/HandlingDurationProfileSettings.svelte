<script lang="ts">
    import { onMount } from 'svelte'

    import {
        getHandlingDurationProfile,
        getEffectiveHandlingDurationProfile,
        type EffectiveHandlingDuration,
        type EffectiveHandlingDurationProfile,
        saveHandlingDurationProfile,
        type HandlingDurationActivity,
        type HandlingDurationConfiguration,
        type HandlingDurationProfile,
        type HandlingDurationProfileRequest,
        type HandlingDurationRange
    } from '../../lib/api/handlingDurationProfiles'

    import {
        ApiError,
        getOperationalErrorMessage,
        isExecutionOutcomeUncertain
    } from '../../lib/api/apiError'

    interface Props {
        canManage: boolean
        locationId?: string | null
        locationName?: string
    }

    let {
        canManage,
        locationId = null,
        locationName
    }: Props = $props()

    // ========================================================
    // Activity definitions
    // ========================================================

    const activities: {
        key: HandlingDurationActivity
        label: string
        description: string
    }[] = [
        {
            key: 'locationProcessing',
            label: 'Location processing',
            description:
                'Time associated with arrival, check-in, documentation, ' +
                'and other location processing activities.'
        },
        {
            key: 'unloading',
            label: 'Unloading',
            description:
                'Time required to remove cargo from transportation equipment.'
        },
        {
            key: 'loadReconfiguration',
            label: 'Load reconfiguration',
            description:
                'Time required to reposition or reorganize existing cargo.'
        },
        {
            key: 'loading',
            label: 'Loading',
            description:
                'Time required to place cargo onto transportation equipment.'
        }
    ]

    interface DurationDraft {
        minimum: string
        maximum: string
    }

    type ProfileDraft = Record<
        HandlingDurationActivity,
        DurationDraft
    >

    // ========================================================
    // Component state
    // ========================================================

    let profile =
        $state<HandlingDurationProfile | null>(null)

    let effectiveProfile =
        $state<EffectiveHandlingDurationProfile | null>(null)

    let draft = $state<ProfileDraft>(
        createDraft(null)
    )

    let loading = $state(false)
    let saving = $state(false)
    let refreshRequired = $state(false)

    let error = $state<string | null>(null)
    let notice = $state<string | null>(null)

    let active = false

    let loadController: AbortController | null = null

    let dirty = $derived(
        profile !== null &&
        activities.some(activity => {

            const saved = profile![activity.key]

            return (
                draft[activity.key].minimum !==
                formatDuration(saved?.minimumSeconds) ||

                draft[activity.key].maximum !==
                formatDuration(saved?.maximumSeconds)
            )
        })
    )

    // ========================================================
    // Duration conversion
    // ========================================================

    function formatDuration(
        seconds: number | undefined
    ): string {

        if (seconds === undefined) {
            return ''
        }

        if (!Number.isSafeInteger(seconds) || seconds < 0) {
            throw new Error(
                'Duration exceeds the supported frontend range.'
            )
        }

        const minutes = Math.floor(seconds / 60)
        const remainder = seconds % 60

        return `${minutes}:${String(remainder).padStart(2, '0')}`
    }

    function parseDuration(
        value: string,
        field: string
    ): number {

        const normalized = value.trim()

        // Accept whole minutes or minutes:seconds.

        const match =
            /^(\d+)(?::([0-5]\d))?$/.exec(normalized)

        if (!match) {

            throw new Error(
                `${field} must be entered as minutes or MM:SS.`
            )
        }

        const minutes = Number(match[1])

        const seconds = match[2] === undefined
            ? 0
            : Number(match[2])

        const total = minutes * 60 + seconds

        if (
            !Number.isSafeInteger(minutes) ||
            !Number.isSafeInteger(total) ||
            total < 0
        ) {

            throw new Error(
                `${field} exceeds the supported duration range.`
            )
        }

        return total
    }

    function formatRange(
        range: HandlingDurationRange
    ): string {

        return (
            `${formatDuration(range.minimumSeconds)} – ` +
            `${formatDuration(range.maximumSeconds)}`
        )
    }

    function effectiveSource(
        value: EffectiveHandlingDuration
    ): string {

        switch (value.resolutionLevel) {

            case 'LOCATION_SPECIFIC':
                return 'Location override'

            case 'ORGANIZATION_DEFAULT':
                return 'Organization configuration'

            case 'FALLBACK':
                return 'CHARRON system default'
        }
    }

    function validateEffectiveProfile(
        snapshot: EffectiveHandlingDurationProfile
    ): void {

        if (snapshot.locationId !== locationId) {
            throw new Error('Unexpected effective profile scope.')
        }

        for (const activity of activities) {

            formatRange(snapshot[activity.key])
        }
    }

    function toCanonicalRange(
        value: DurationDraft,
        label: string
    ): HandlingDurationRange | null {

        const minimum = value.minimum.trim()
        const maximum = value.maximum.trim()

        if (minimum === '' && maximum === '') {
            return null
        }

        if (minimum === '' || maximum === '') {

            throw new Error(
                `${label} requires both minimum and maximum durations.`
            )
        }

        const minimumSeconds = parseDuration(
            minimum,
            `${label} minimum`
        )

        const maximumSeconds = parseDuration(
            maximum,
            `${label} maximum`
        )

        if (maximumSeconds < minimumSeconds) {

            throw new Error(
                `${label} maximum cannot be less than its minimum.`
            )
        }

        return {
            minimumSeconds,
            maximumSeconds
        }
    }

    // ========================================================
    // Profile hydration
    // ========================================================

    function createDraft(
        snapshot: HandlingDurationProfile | null
    ): ProfileDraft {

        const result = {} as ProfileDraft

        for (const activity of activities) {

            const range = snapshot?.[activity.key]

            result[activity.key] = {
                minimum: formatDuration(range?.minimumSeconds),
                maximum: formatDuration(range?.maximumSeconds)
            }
        }

        return result
    }

    function applyProfile(
        snapshot: HandlingDurationProfile
    ): void {

        const next = createDraft(snapshot)

        profile = snapshot
        draft = next
        refreshRequired = false
    }

    function clearActivity(
        activity: HandlingDurationActivity
    ): void {

        draft[activity] = {
            minimum: '',
            maximum: ''
        }
    }

    // ========================================================
    // Profile retrieval
    // ========================================================

    async function loadProfile(): Promise<void> {

        if (saving) return

        loadController?.abort()

        const controller = new AbortController()

        loadController = controller

        loading = true
        error = null
        notice = null
        effectiveProfile = null

        try {

            const [snapshot, effectiveSnapshot] =
                await Promise.all([

                    getHandlingDurationProfile(
                        locationId,
                        controller.signal
                    ),

                    getEffectiveHandlingDurationProfile(
                        locationId,
                        controller.signal
                    )
                ])

            if (
                !active ||
                controller.signal.aborted ||
                loadController !== controller
            ) {

                return
            }

            // Validate display precision before applying state.

            validateEffectiveProfile(effectiveSnapshot)

            applyProfile(snapshot)

            effectiveProfile = effectiveSnapshot

        } catch (failure) {

            if (
                !active ||
                controller.signal.aborted ||
                loadController !== controller
            ) {

                return
            }

            refreshRequired = true

            error = getOperationalErrorMessage(
                failure,
                'Unable to retrieve handling duration configuration.'
            )

        } finally {

            if (active && loadController === controller) {

                loading = false
                loadController = null
            }
        }
    }

    // ========================================================
    // Refresh effective durations after saving
    // ========================================================

    async function refreshEffectiveAfterSave(): Promise<void> {

        effectiveProfile = null

        const controller = new AbortController()

        loadController = controller

        try {

            const snapshot =
                await getEffectiveHandlingDurationProfile(

                    locationId,

                    controller.signal
                )

            if (!active || controller.signal.aborted) return

            validateEffectiveProfile(snapshot)

            effectiveProfile = snapshot

        } catch (failure) {

            if (!active || controller.signal.aborted) return

            refreshRequired = true

            error =
                'The profile was saved, but effective durations ' +
                'could not be refreshed. Reload the profile.'

        } finally {

            if (loadController === controller) {

                loadController = null
            }
        }
    }

    // ========================================================
    // Profile persistence
    // ========================================================

    async function saveProfile(
        event: SubmitEvent
    ): Promise<void> {

        event.preventDefault()

        if (
            !active ||
            !canManage ||
            !profile ||
            !dirty ||
            loading ||
            saving ||
            refreshRequired
        ) {

            return
        }

        error = null
        notice = null

        let request: HandlingDurationProfileRequest

        try {

            if (
                !Number.isSafeInteger(profile.profileRevision) ||
                profile.profileRevision < 0
            ) {

                throw new Error(
                    'The current profile revision is invalid. Reload the profile.'
                )
            }

            const configuration =
                {} as HandlingDurationConfiguration

            for (const activity of activities) {

                configuration[activity.key] =
                    toCanonicalRange(
                        draft[activity.key],
                        activity.label
                    )
            }

            request = {

                expectedProfileRevision:
                profile.profileRevision,

                ...configuration
            }

        } catch (failure) {

            error = getOperationalErrorMessage(failure)

            return
        }

        saving = true

        try {

            const updated =
                await saveHandlingDurationProfile(
                    request,
                    locationId
                )

            if (!active) return

            applyProfile(updated)

            notice = 'Handling duration profile saved successfully.'

            await refreshEffectiveAfterSave()

        } catch (failure) {

            if (!active) return

            if (
                failure instanceof ApiError &&

                failure.code ===
                'HANDLING_PROFILE_REVISION_CHANGED'
            ) {

                refreshRequired = true

                error =
                    'Another operator changed this profile. ' +
                    'Reload the saved profile before submitting another change.'

            } else if (
                failure instanceof ApiError &&
                failure.isOperationalContention
            ) {

                refreshRequired = true

                error = getOperationalErrorMessage(failure)

            } else if (
                isExecutionOutcomeUncertain(failure)
            ) {

                refreshRequired = true

                error =
                    'The outcome of the save could not be confirmed. ' +
                    'Reload the profile before submitting another change.'

            } else {

                error = getOperationalErrorMessage(failure)
            }

        } finally {

            if (active) {
                saving = false
            }
        }
    }

    // ========================================================
    // Component lifecycle
    // ========================================================

    onMount(() => {

        active = true

        void loadProfile()

        return () => {

            active = false

            loadController?.abort()
        }
    })
</script>

<section class="space-y-5 rounded-xl
                border border-border-default
                bg-surface-panel p-5">

    <header class="flex flex-wrap items-start
                   justify-between gap-4">

        <div class="space-y-1">

            <h3 class="text-lg font-semibold text-white">

                {locationId === null
                    ? 'Organization handling duration defaults'
                    : `Handling durations — ${locationName ?? 'Location'}`}

            </h3>

            <p class="text-sm text-content-secondary">

                {locationId === null
                    ? 'Configure default time ranges for operational activities.'
                    : 'Override organizational defaults for this location.'}

            </p>

        </div>

        <button
                type="button"
                onclick={loadProfile}
                disabled={loading || saving}
                class="rounded-lg border border-border-strong
                   px-4 py-2 text-sm hover:bg-surface-hover
                   disabled:cursor-not-allowed
                   disabled:opacity-50"
        >

            {dirty
                ? 'Reload (discard edits)'
                : 'Refresh profile'}

        </button>

    </header>

    {#if error}

        <p
                role="alert"
                class="rounded-lg border border-amber-500/30
                   bg-amber-500/10 p-4 text-sm text-amber-300"
        >
            {error}
        </p>

    {/if}

    {#if notice}

        <p
                role="status"
                class="rounded-lg border border-emerald-500/30
                   bg-emerald-500/10 p-4 text-sm text-emerald-300"
        >
            {notice}
        </p>

    {/if}

    {#if loading && !profile}

        <p role="status" class="text-sm text-content-secondary">
            Loading handling duration profile…
        </p>

    {:else if profile}

        <div class="flex flex-wrap items-center
                    justify-between gap-3 rounded-lg
                    border border-border-default p-4">

            <div class="space-y-1">

                <p class="text-sm font-medium text-white">

                    {profile.configured
                        ? 'Configured profile'
                        : 'No configured overrides'}

                </p>

                <p class="text-xs text-content-secondary">

                    {profile.persisted
                        ? `Profile revision ${profile.profileRevision}`
                        : 'Profile has not been saved.'}

                </p>

            </div>

            {#if !canManage}

                <span class="rounded-lg bg-surface-elevated
                             px-3 py-1 text-xs text-content-secondary">
                    Read-only
                </span>

            {/if}

        </div>

        <p class="text-sm text-content-secondary">
            Enter durations in minutes or minutes:seconds.
            For example, 20:30 represents 20 minutes and 30 seconds.
            Zero is a valid duration.
        </p>

        <form onsubmit={saveProfile} class="space-y-5">

            <fieldset
                    disabled={!canManage ||
                    loading ||
                    saving ||
                    refreshRequired}
                    class="grid gap-4 lg:grid-cols-2"
            >

                {#each activities as activity (activity.key)}

                    {@const effective =
                        effectiveProfile?.[activity.key] ?? null}

                    {@const empty =
                        draft[activity.key].minimum.trim() === '' &&
                        draft[activity.key].maximum.trim() === ''}

                    <div class="space-y-3 rounded-lg
                                border border-border-default p-4">

                        <div class="flex items-start
                                    justify-between gap-3">

                            <h4 class="text-sm font-medium text-white">
                                {activity.label}
                            </h4>

                            {#if canManage && !empty}

                                <button
                                        type="button"
                                        onclick={() =>
                                        clearActivity(activity.key)}
                                        class="text-xs text-content-secondary
                                           hover:text-white"
                                >

                                    {locationId === null
                                        ? 'Use system default'
                                        : 'Inherit default'}

                                </button>

                            {/if}

                        </div>

                        <p class="text-xs text-content-secondary">
                            {activity.description}
                        </p>

                        <div class="grid grid-cols-2 gap-3">

                            <label class="space-y-1">

                                <span class="text-xs text-content-secondary">
                                    Minimum (MM:SS)
                                </span>

                                <input
                                        type="text"
                                        placeholder="Not set"
                                        bind:value={draft[activity.key].minimum}
                                        class="w-full min-w-0 rounded-lg
                                           border border-border-strong
                                           bg-transparent px-3 py-2
                                           text-sm text-white
                                           disabled:opacity-60"
                                />

                            </label>

                            <label class="space-y-1">

                                <span class="text-xs text-content-secondary">
                                    Maximum (MM:SS)
                                </span>

                                <input
                                        type="text"
                                        placeholder="Not set"
                                        bind:value={draft[activity.key].maximum}
                                        class="w-full min-w-0 rounded-lg
                                           border border-border-strong
                                           bg-transparent px-3 py-2
                                           text-sm text-white
                                           disabled:opacity-60"
                                />

                            </label>

                        </div>

                        <div class="rounded-lg bg-surface-elevated/50
                                    p-3 space-y-1">

                            <p class="text-xs text-content-secondary">
                                Effective duration (MM:SS)
                            </p>

                            {#if effective}

                                <p class="text-base font-semibold text-white">
                                    {formatRange(effective)}
                                </p>

                                <p class="text-xs text-emerald-400">
                                    {effectiveSource(effective)}
                                </p>

                            {:else}

                                <p class="text-sm text-content-secondary">
                                    {loading || saving
                                        ? 'Refreshing effective values…'
                                        : 'Effective duration unavailable'}
                                </p>

                            {/if}

                        </div>

                    </div>

                {/each}

            </fieldset>

            <p class="text-xs text-content-secondary">

                {locationId === null
                    ? 'Leave both fields blank to inherit CHARRON system defaults.'
                    : 'Leave both fields blank to inherit organization or CHARRON system defaults.'}

            </p>

            {#if canManage}

                <div class="flex flex-wrap items-center gap-4">

                    <button
                            type="submit"
                            disabled={!dirty ||
                            loading ||
                            saving ||
                            refreshRequired}
                            class="rounded-lg bg-action-primary
                               px-5 py-2.5 text-sm font-medium
                               text-action-text hover:bg-action-accent
                               disabled:cursor-not-allowed
                               disabled:opacity-50"
                    >

                        {saving ? 'Saving profile…' : 'Save profile'}

                    </button>

                    {#if dirty}

                        <p class="text-sm text-amber-300">
                            Unsaved changes. Effective values reflect saved configuration.
                        </p>

                    {/if}

                </div>

            {/if}

        </form>

    {/if}

</section>