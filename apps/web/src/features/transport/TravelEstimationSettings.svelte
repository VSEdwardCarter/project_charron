<script lang="ts">

    import { onMount } from 'svelte'

    import {
        getTravelEstimationPolicy,
        saveTravelEstimationPolicy,
        type TravelEstimationParameters,
        type TravelEstimationPolicy
    } from '../../lib/api/travelEstimationPolicies'

    import {
        ApiError,
        getOperationalErrorMessage,
        isExecutionOutcomeUncertain
    } from '../../lib/api/apiError'

    interface Props {
        canManage: boolean
    }

    let { canManage }: Props = $props()

    type SpeedUnit = 'mph' | 'km/h'

    interface Draft {

        minimumSpeed: string

        maximumSpeed: string

        minimumMultiplier: string

        maximumMultiplier: string
    }

    let unit = $state<SpeedUnit>('mph')

    let policy =
        $state<TravelEstimationPolicy | null>(null)

    let draft = $state<Draft>({
        minimumSpeed: '',
        maximumSpeed: '',
        minimumMultiplier: '',
        maximumMultiplier: ''
    })

    let baseline = $state<Draft>({
        minimumSpeed: '',
        maximumSpeed: '',
        minimumMultiplier: '',
        maximumMultiplier: ''
    })

    let loading = $state(false)
    let saving = $state(false)
    let refreshRequired = $state(false)
    let clearPending = $state(false)

    let error = $state<string | null>(null)
    let notice = $state<string | null>(null)

    let active = false

    let controller: AbortController | null = null

    let dirty = $derived(

        policy !== null && (

            clearPending ||

            draft.minimumSpeed !== baseline.minimumSpeed ||

            draft.maximumSpeed !== baseline.maximumSpeed ||

            draft.minimumMultiplier !==
            baseline.minimumMultiplier ||

            draft.maximumMultiplier !==
            baseline.maximumMultiplier
        )
    )

    // ========================================================
    // Unit conversion
    // ========================================================

    function speedFactor(speedUnit: SpeedUnit): number {

        return speedUnit === 'mph'
            ? 0.44704
            : 1 / 3.6
    }

    function formatNumber(value: number): string {

        return Number(value.toPrecision(12)).toString()
    }

    function displaySpeed(

        metersPerSecond: number,

        speedUnit: SpeedUnit = unit

    ): string {

        return formatNumber(
            metersPerSecond / speedFactor(speedUnit)
        )
    }

    function createDraft(

        parameters: TravelEstimationParameters,

        speedUnit: SpeedUnit

    ): Draft {

        return {

            minimumSpeed: displaySpeed(

                parameters.minimumEffectiveSpeedMetersPerSecond,

                speedUnit
            ),

            maximumSpeed: displaySpeed(

                parameters.maximumEffectiveSpeedMetersPerSecond,

                speedUnit
            ),

            minimumMultiplier: formatNumber(

                parameters.minimumRoadDistanceMultiplier
            ),

            maximumMultiplier: formatNumber(

                parameters.maximumRoadDistanceMultiplier
            )
        }
    }

    function validateParameters(

        parameters: TravelEstimationParameters

    ): void {

        const minimumSpeed =
            parameters.minimumEffectiveSpeedMetersPerSecond

        const maximumSpeed =
            parameters.maximumEffectiveSpeedMetersPerSecond

        const minimumMultiplier =
            parameters.minimumRoadDistanceMultiplier

        const maximumMultiplier =
            parameters.maximumRoadDistanceMultiplier

        if (

            !Number.isFinite(minimumSpeed) ||

            !Number.isFinite(maximumSpeed) ||

            minimumSpeed <= 0 ||

            maximumSpeed < minimumSpeed

        ) {

            throw new Error(

                'Travel speeds must be positive, with maximum ' +
                'speed greater than or equal to minimum speed.'
            )
        }

        if (

            !Number.isFinite(minimumMultiplier) ||

            !Number.isFinite(maximumMultiplier) ||

            minimumMultiplier < 1 ||

            maximumMultiplier < minimumMultiplier

        ) {

            throw new Error(

                'Distance multipliers must be at least 1, ' +
                'with maximum greater than or equal to minimum.'
            )
        }
    }

    function applyPolicy(

        snapshot: TravelEstimationPolicy

    ): void {

        if (

            !Number.isSafeInteger(snapshot.policyRevision) ||

            snapshot.policyRevision < 0 ||

            snapshot.persisted !==
            (snapshot.policyRevision > 0) ||

            snapshot.configured !==
            (snapshot.parameters != null)

        ) {

            throw new Error(

                'The returned travel estimation policy is invalid.'
            )
        }

        validateParameters(snapshot.effectiveParameters)

        if (snapshot.parameters != null) {

            validateParameters(snapshot.parameters)
        }

        const next = createDraft(

            snapshot.effectiveParameters,

            unit
        )

        policy = snapshot

        draft = { ...next }

        baseline = { ...next }

        clearPending = false

        refreshRequired = false
    }

    function changeUnit(event: Event): void {

        if (!policy || dirty || saving || loading) {

            return
        }

        const selected = (
            event.currentTarget as HTMLSelectElement
        ).value

        if (selected !== 'mph' && selected !== 'km/h') {

            return
        }

        unit = selected

        const next = createDraft(

            policy.effectiveParameters,

            selected
        )

        draft = { ...next }

        baseline = { ...next }
    }

    // ========================================================
    // Form validation
    // ========================================================

    function parseNumber(

        value: string,

        label: string

    ): number {

        const trimmed = value.trim()

        if (!/^\d+(?:\.\d+)?(?:e[+-]?\d+)?$/i.test(trimmed)) {

            throw new Error(

                `${label} must be a valid number.`
            )
        }

        const parsed = Number(trimmed)

        if (!Number.isFinite(parsed)) {

            throw new Error(

                `${label} exceeds the supported range.`
            )
        }

        return parsed
    }

    function toParameters(): TravelEstimationParameters {

        if (!policy) {

            throw new Error(
                'Travel estimation policy is unavailable.'
            )
        }

        const effective = policy.effectiveParameters

        // Preserve the exact canonical values of fields
        // that have not been edited.

        const parameters: TravelEstimationParameters = {

            minimumEffectiveSpeedMetersPerSecond:

                draft.minimumSpeed === baseline.minimumSpeed

                    ? effective.minimumEffectiveSpeedMetersPerSecond

                    : parseNumber(
                    draft.minimumSpeed,
                    'Minimum speed'
                ) * speedFactor(unit),

            maximumEffectiveSpeedMetersPerSecond:

                draft.maximumSpeed === baseline.maximumSpeed

                    ? effective.maximumEffectiveSpeedMetersPerSecond

                    : parseNumber(
                    draft.maximumSpeed,
                    'Maximum speed'
                ) * speedFactor(unit),

            minimumRoadDistanceMultiplier:

                draft.minimumMultiplier === baseline.minimumMultiplier

                    ? effective.minimumRoadDistanceMultiplier

                    : parseNumber(
                        draft.minimumMultiplier,
                        'Minimum distance multiplier'
                    ),

            maximumRoadDistanceMultiplier:

                draft.maximumMultiplier === baseline.maximumMultiplier

                    ? effective.maximumRoadDistanceMultiplier

                    : parseNumber(
                        draft.maximumMultiplier,
                        'Maximum distance multiplier'
                    )
        }

        validateParameters(parameters)

        return parameters
    }

    function discardChanges(): void {

        draft = { ...baseline }

        clearPending = false

        error = null

        notice = null
    }

    function restoreSystemDefaults(): void {

        if (!canManage || !policy?.configured) {

            return
        }

        clearPending = true

        error = null

        notice = null
    }

    // ========================================================
    // Policy retrieval
    // ========================================================

    async function loadPolicy(): Promise<void> {

        if (saving) return

        controller?.abort()

        const requestController = new AbortController()

        controller = requestController

        loading = true

        error = null

        notice = null

        try {

            const snapshot =
                await getTravelEstimationPolicy(

                    requestController.signal
                )

            if (

                !active ||

                requestController.signal.aborted ||

                controller !== requestController

            ) {

                return
            }

            applyPolicy(snapshot)

        } catch (failure) {

            if (

                !active ||

                requestController.signal.aborted ||

                controller !== requestController

            ) {

                return
            }

            refreshRequired = true

            error = getOperationalErrorMessage(

                failure,

                'Unable to retrieve travel estimation policy.'
            )

        } finally {

            if (active && controller === requestController) {

                loading = false

                controller = null
            }
        }
    }

    // ========================================================
    // Policy persistence
    // ========================================================

    async function savePolicy(event: SubmitEvent): Promise<void> {

        event.preventDefault()

        if (

            !active ||

            !canManage ||

            !policy ||

            !dirty ||

            saving ||

            loading ||

            refreshRequired

        ) {

            return
        }

        error = null

        notice = null

        let parameters: TravelEstimationParameters | null

        try {

            parameters = clearPending
                ? null
                : toParameters()

        } catch (failure) {

            error = getOperationalErrorMessage(failure)

            return
        }

        saving = true

        let responseReceived = false

        try {

            const saved = await saveTravelEstimationPolicy({

                expectedPolicyRevision: policy.policyRevision,

                parameters
            })

            if (!active) return

            responseReceived = true

            applyPolicy(saved)

            notice = saved.configured

                ? 'Travel estimation policy saved.'

                : 'CHARRON system defaults restored.'

        } catch (failure) {

            if (!active) return

            if (responseReceived) {

                refreshRequired = true

                error =

                    'The save response could not be validated. ' +
                    'Refresh the policy before making another change.'

            } else if (

                failure instanceof ApiError &&

                failure.code ===
                'TRAVEL_ESTIMATION_POLICY_REVISION_CHANGED'

            ) {

                refreshRequired = true

                error =

                    'Another operator changed this policy. ' +
                    'Refresh before submitting another change.'

            } else if (

                isExecutionOutcomeUncertain(failure) ||

                (

                    failure instanceof ApiError &&

                    failure.isOperationalContention
                )

            ) {

                refreshRequired = true

                error =

                    'The save could not be confirmed. ' +
                    'Refresh before submitting another change.'

            } else {

                error = getOperationalErrorMessage(failure)
            }

        } finally {

            if (active) {

                saving = false
            }
        }
    }

    onMount(() => {

        active = true

        void loadPolicy()

        return () => {

            active = false

            controller?.abort()
        }
    })

</script>

<section class="space-y-6 rounded-xl
                border border-border-default
                bg-surface-panel p-5">

    <header class="flex flex-wrap items-start
                   justify-between gap-4">

        <div>

            <h3 class="text-lg font-semibold text-white">
                Organization travel estimation policy
            </h3>

            <p class="mt-1 text-sm text-content-secondary">
                Configure the assumptions used to estimate
                travel durations from geographic distances.
            </p>

        </div>

        <button
                type="button"
                onclick={loadPolicy}
                disabled={loading || saving}
                class="rounded-lg border border-border-strong
                       px-4 py-2 text-sm hover:bg-surface-hover
                       disabled:opacity-50"
        >
            {dirty ? 'Reload (discard edits)' : 'Refresh policy'}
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

    {#if loading && !policy}

        <p role="status" class="text-sm text-content-secondary">
            Loading travel estimation policy…
        </p>

    {:else if policy}

        <div class="flex flex-wrap justify-between gap-4
                    rounded-lg border border-border-default p-4">

            <div>

                <p class="text-sm font-medium text-white">

                    {policy.configured
                        ? 'Organization-configured model'
                        : 'Using CHARRON system defaults'}

                </p>

                <p class="mt-1 text-xs text-content-secondary">

                    {policy.persisted
                        ? `Policy revision ${policy.policyRevision}`
                        : 'No saved organization configuration.'}

                </p>

            </div>

            {#if !canManage}

                <span class="self-start rounded-lg
                             bg-surface-elevated px-3 py-1
                             text-xs text-content-secondary">
                    Read-only
                </span>

            {/if}

        </div>

        <div class="flex flex-wrap items-center gap-3">

            <label class="text-sm text-content-secondary"
                   for="travel-speed-unit">
                Speed unit
            </label>

            <select
                    id="travel-speed-unit"
                    value={unit}
                    onchange={changeUnit}
                    disabled={dirty || loading || saving}
                    class="rounded-lg border border-border-strong
                           bg-surface-base px-3 py-2 text-sm
                           text-white disabled:opacity-50"
            >
                <option value="mph">Miles per hour (mph)</option>
                <option value="km/h">Kilometers per hour (km/h)</option>
            </select>

        </div>

        <form onsubmit={savePolicy} class="space-y-5">

            <fieldset
                    disabled={!canManage ||
                        loading ||
                        saving ||
                        refreshRequired ||
                        clearPending}
                    class="grid gap-4 lg:grid-cols-2"
            >

                {#each [
                    {
                        key: 'minimumSpeed',
                        label: `Minimum effective speed (${unit})`,
                        description: 'Lower effective travel speed.',
                        effective: displaySpeed(
                            policy.effectiveParameters
                                .minimumEffectiveSpeedMetersPerSecond
                        ) + ` ${unit}`
                    },
                    {
                        key: 'maximumSpeed',
                        label: `Maximum effective speed (${unit})`,
                        description: 'Upper effective travel speed.',
                        effective: displaySpeed(
                            policy.effectiveParameters
                                .maximumEffectiveSpeedMetersPerSecond
                        ) + ` ${unit}`
                    },
                    {
                        key: 'minimumMultiplier',
                        label: 'Minimum road distance multiplier',
                        description: 'Lower adjustment to geographic distance.',
                        effective: formatNumber(
                            policy.effectiveParameters
                                .minimumRoadDistanceMultiplier
                        )
                    },
                    {
                        key: 'maximumMultiplier',
                        label: 'Maximum road distance multiplier',
                        description: 'Upper adjustment to geographic distance.',
                        effective: formatNumber(
                            policy.effectiveParameters
                                .maximumRoadDistanceMultiplier
                        )
                    }
                ] as field (field.key)}

                    <div class="space-y-3 rounded-lg
                                border border-border-default p-4">

                        <label class="block space-y-2">

                            <span class="text-sm font-medium text-white">
                                {field.label}
                            </span>

                            <span class="block text-xs text-content-secondary">
                                {field.description}
                            </span>

                            <input
                                    type="text"
                                    inputmode="decimal"
                                    bind:value={draft[field.key as keyof Draft]}
                                    class="w-full rounded-lg
                                           border border-border-strong
                                           bg-surface-base px-3 py-2
                                           text-sm text-white
                                           disabled:opacity-60"
                            />

                        </label>

                        <div class="rounded-lg bg-surface-elevated/50 p-3">

                            <p class="text-xs text-content-secondary">
                                Effective value
                            </p>

                            <p class="mt-1 font-semibold text-white">
                                {field.effective}
                            </p>

                            <p class="mt-1 text-xs text-emerald-400">

                                {policy.configured

                                    ? 'Organization configuration'

                                    : 'CHARRON system default'}

                            </p>

                        </div>

                    </div>

                {/each}

            </fieldset>

            <p class="text-xs text-content-secondary">
                Effective values reflect the last saved
                organization configuration or system defaults.
                Travel estimates are geographic approximations,
                not verified route durations.
            </p>

            {#if clearPending}

                <p class="rounded-lg border border-amber-500/30
                          bg-amber-500/10 p-3 text-sm text-amber-300">
                    Saving will clear the organization configuration
                    and restore all CHARRON system defaults.
                </p>

            {/if}

            {#if canManage}

                <div class="flex flex-wrap items-center gap-3">

                    <button
                            type="submit"
                            disabled={!dirty ||
                                loading ||
                                saving ||
                                refreshRequired}
                            class="rounded-lg bg-action-primary
                                   px-5 py-2.5 text-sm font-medium
                                   text-action-text hover:bg-action-accent
                                   disabled:opacity-50"
                    >
                        {saving ? 'Saving policy…' : 'Save policy'}
                    </button>

                    {#if policy.configured && !clearPending}

                        <button
                                type="button"
                                onclick={restoreSystemDefaults}
                                disabled={saving || loading || refreshRequired}
                                class="rounded-lg border border-border-strong
                                       px-4 py-2.5 text-sm
                                       hover:bg-surface-hover
                                       disabled:opacity-50"
                        >
                            Use system defaults
                        </button>

                    {/if}

                    {#if dirty}

                        <button
                                type="button"
                                onclick={discardChanges}
                                disabled={saving || loading}
                                class="rounded-lg border border-border-default
                                       px-4 py-2.5 text-sm
                                       hover:bg-surface-hover
                                       disabled:opacity-50"
                        >
                            Discard changes
                        </button>

                        <span class="text-sm text-amber-300">
                            Unsaved changes
                        </span>

                    {/if}

                </div>

            {/if}

        </form>

    {/if}

</section>