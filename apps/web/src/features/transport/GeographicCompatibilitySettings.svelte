<script lang="ts">

    import { onMount } from 'svelte'

    import {
        getGeographicCompatibilityPolicy,
        saveGeographicCompatibilityPolicy,
        type GeographicCompatibilityCriteria,
        type GeographicCompatibilityPolicy,
        type GeographicCompatibilityPolicyRequest
    } from '../../lib/api/geographicCompatibilityPolicy'

    import {
        ApiError,
        getOperationalErrorMessage,
        isExecutionOutcomeUncertain
    } from '../../lib/api/apiError'

    interface Props {
        canManage: boolean
    }

    let { canManage }: Props = $props()

    type DistanceUnit = 'MI' | 'KM'

    type CriterionKey = keyof GeographicCompatibilityCriteria

    type PolicyDraft = Record<
        CriterionKey,
        number | undefined
    >

    interface CriterionDefinition {

        key: CriterionKey

        label: string

        description: string

        applicability: string

        percentage: boolean
    }

    const criteria: CriterionDefinition[] = [

        {
            key: 'maximumAdditionalDistanceMeters',

            label: 'Maximum additional distance',

            description:
                'Maximum additional geographic distance compared ' +
                'with transporting both shipments independently.',

            applicability:
                'Consolidated and sequential transportation',

            percentage: false
        },

        {
            key: 'maximumRelativeDistanceIncreaseFraction',

            label: 'Maximum relative distance increase',

            description:
                'Maximum percentage increase compared with ' +
                'transporting both shipments independently.',

            applicability:
                'Consolidated and sequential transportation',

            percentage: true
        },

        {
            key: 'minimumConsolidationDistanceReductionMeters',

            label: 'Minimum consolidation distance reduction',

            description:
                'Minimum geographic distance savings required ' +
                'for a consolidated transportation opportunity.',

            applicability:
                'Consolidated transportation',

            percentage: false
        },

        {
            key: 'maximumEmptyTransferDistanceMeters',

            label: 'Maximum empty transfer distance',

            description:
                'Maximum geographic distance between completing ' +
                'one shipment and collecting the next.',

            applicability:
                'Sequential transportation',

            percentage: false
        }
    ]

    // ========================================================
    // Component state
    // ========================================================

    let distanceUnit = $state<DistanceUnit>('MI')

    let policy =
        $state<GeographicCompatibilityPolicy | null>(null)

    let draft = $state<PolicyDraft>({

        maximumAdditionalDistanceMeters: undefined,

        maximumRelativeDistanceIncreaseFraction: undefined,

        minimumConsolidationDistanceReductionMeters: undefined,

        maximumEmptyTransferDistanceMeters: undefined
    })

    let loading = $state(false)

    let saving = $state(false)

    let refreshRequired = $state(false)

    let error = $state<string | null>(null)

    let notice = $state<string | null>(null)

    let active = false

    let loadController: AbortController | null = null

    let dirty = $derived(

        policy !== null &&

        criteria.some(criterion =>

            draft[criterion.key] !==
            toDisplayValue(
                policy![criterion.key],
                criterion,
                distanceUnit
            )
        )
    )

    // ========================================================
    // Unit conversion
    // ========================================================

    function metersPerUnit(unit: DistanceUnit): number {

        return unit === 'MI'
            ? 1609.344
            : 1000
    }

    function toDisplayValue(

        value: number | null,

        criterion: CriterionDefinition,

        unit: DistanceUnit

    ): number | undefined {

        if (value === null) {

            return undefined
        }

        return criterion.percentage

            ? value * 100

            : value / metersPerUnit(unit)
    }

    function toCanonicalValue(

        value: number | undefined,

        criterion: CriterionDefinition,

        unit: DistanceUnit

    ): number | null {

        if (value === undefined) {

            return null
        }

        if (!Number.isFinite(value) || value < 0) {

            throw new Error(
                `${criterion.label} must be a finite, nonnegative number.`
            )
        }

        // Preserve the original canonical value when unchanged.

        if (

            policy !== null &&

            value === toDisplayValue(
                policy[criterion.key],
                criterion,
                unit
            )

        ) {

            return policy[criterion.key]
        }

        // Preserve canonical system defaults when copied
        // into an organization policy without modification.

        if (
            policy?.resolutionLevel === 'SYSTEM_DEFAULT' &&
            value === toDisplayValue(
                policy.effectiveCriteria[criterion.key],
                criterion,
                unit
            )
        ) {

            return policy.effectiveCriteria[criterion.key]
        }

        const converted = criterion.percentage

            ? value / 100

            : value * metersPerUnit(unit)

        if (!Number.isFinite(converted)) {

            throw new Error(
                `${criterion.label} exceeds the supported range.`
            )
        }

        return converted
    }

    function changeDistanceUnit(event: Event): void {

        const next = (
            event.currentTarget as HTMLSelectElement
        ).value as DistanceUnit

        if (next === distanceUnit) {

            return
        }

        if (next !== 'MI' && next !== 'KM') {

            return
        }

        try {

            const converted = { ...draft }

            for (const criterion of criteria) {

                if (!criterion.percentage) {

                    const canonical = toCanonicalValue(

                        draft[criterion.key],

                        criterion,

                        distanceUnit
                    )

                    converted[criterion.key] =
                        toDisplayValue(
                            canonical,
                            criterion,
                            next
                        )
                }
            }

            draft = converted

            distanceUnit = next

            error = null

        } catch (failure) {

            error = getOperationalErrorMessage(failure)

            ;(
                event.currentTarget as HTMLSelectElement
            ).value = distanceUnit
        }
    }

    // ========================================================
    // Effective policy presentation
    // ========================================================

    const effectiveValueFormatter = new Intl.NumberFormat(
        undefined,
        {
            maximumSignificantDigits: 10
        }
    )

    function formatEffectiveValue(
        value: number | null,
        criterion: CriterionDefinition
    ): string {

        const displayed = toDisplayValue(
            value,
            criterion,
            distanceUnit
        )

        if (displayed === undefined) {

            return 'Not evaluated'
        }

        const unit = criterion.percentage
            ? '%'
            : distanceUnit === 'MI'
                ? 'mi'
                : 'km'

        return `${effectiveValueFormatter.format(displayed)} ${unit}`
    }

    function copySystemDefaults(): void {

        if (
            !canManage ||
            !policy ||
            policy.resolutionLevel !== 'SYSTEM_DEFAULT' ||
            loading ||
            saving ||
            refreshRequired
        ) {

            return
        }

        const next = { ...draft }

        for (const criterion of criteria) {

            next[criterion.key] = toDisplayValue(
                policy.effectiveCriteria[criterion.key],
                criterion,
                distanceUnit
            )
        }

        draft = next

        error = null

        notice = null
    }

    function useSystemDefaults(): void {

        if (
            !canManage ||
            !policy ||
            loading ||
            saving ||
            refreshRequired
        ) {

            return
        }

        const next = { ...draft }

        for (const criterion of criteria) {

            next[criterion.key] = undefined
        }

        draft = next

        error = null

        notice = null
    }

    // ========================================================
    // Policy hydration
    // ========================================================

    function applyPolicy(
        snapshot: GeographicCompatibilityPolicy
    ): void {

        policy = snapshot

        const next = { ...draft }

        for (const criterion of criteria) {

            next[criterion.key] = toDisplayValue(

                snapshot[criterion.key],

                criterion,

                distanceUnit
            )
        }

        draft = next

        refreshRequired = false
    }

    // ========================================================
    // Policy retrieval
    // ========================================================

    async function loadPolicy(): Promise<void> {

        if (saving) {

            return
        }

        loadController?.abort()

        const controller = new AbortController()

        loadController = controller

        loading = true

        error = null

        notice = null

        try {

            const snapshot =
                await getGeographicCompatibilityPolicy(
                    controller.signal
                )

            if (

                !active ||

                controller.signal.aborted ||

                loadController !== controller

            ) {

                return
            }

            applyPolicy(snapshot)

        } catch (failure) {

            if (

                !active ||

                controller.signal.aborted ||

                loadController !== controller

            ) {

                return
            }

            error = getOperationalErrorMessage(

                failure,

                'Unable to retrieve geographic compatibility policy.'
            )

        } finally {

            if (active && loadController === controller) {

                loading = false

                loadController = null
            }
        }
    }

    // ========================================================
    // Policy persistence
    // ========================================================

    async function savePolicy(event: SubmitEvent): Promise<void> {

        event.preventDefault()

        if (

            !canManage ||

            !policy ||

            !dirty ||

            loading ||

            saving ||

            refreshRequired

        ) {

            return
        }

        error = null

        notice = null

        let request: GeographicCompatibilityPolicyRequest

        try {

            if (

                !Number.isSafeInteger(policy.policyRevision) ||

                policy.policyRevision < 0

            ) {

                throw new Error(
                    'The current policy revision is invalid. Reload the policy.'
                )
            }

            const values = {} as GeographicCompatibilityCriteria

            for (const criterion of criteria) {

                values[criterion.key] = toCanonicalValue(

                    draft[criterion.key],

                    criterion,

                    distanceUnit
                )
            }

            request = {

                expectedPolicyRevision: policy.policyRevision,

                ...values
            }

        } catch (failure) {

            error = getOperationalErrorMessage(failure)

            return
        }

        saving = true

        try {

            const updated =
                await saveGeographicCompatibilityPolicy(request)

            if (!active) {

                return
            }

            applyPolicy(updated)

            notice =
                'Geographic compatibility policy saved successfully.'

        } catch (failure) {

            if (!active) {

                return
            }

            if (

                failure instanceof ApiError &&

                failure.code ===
                'GEOGRAPHIC_COMPATIBILITY_POLICY_REVISION_CHANGED'

            ) {

                refreshRequired = true

                error =
                    'Another operator changed the geographic policy. ' +
                    'Reload the saved policy and review your changes ' +
                    'before submitting again.'

            } else if (isExecutionOutcomeUncertain(failure)) {

                refreshRequired = true

                error =
                    'The outcome of the save could not be confirmed. ' +
                    'Reload the policy before submitting another change.'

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

        void loadPolicy()

        return () => {

            active = false

            loadController?.abort()
        }
    })

</script>

<section class="space-y-6">

    <header class="flex flex-wrap items-start justify-between gap-4">

        <div class="space-y-2">

            <h2 class="text-xl font-semibold text-white">
                Geographic Compatibility
            </h2>

            <p class="max-w-3xl text-sm text-content-secondary">
                Configure geographic criteria used to prioritize
                shipment transportation opportunities.
                These criteria apply across the operational workspace.
            </p>

        </div>

        <button
                type="button"
                onclick={loadPolicy}
                disabled={loading || saving}
                class="rounded-lg border border-border-strong
                   px-4 py-2 text-sm hover:bg-surface-hover
                   disabled:cursor-not-allowed disabled:opacity-50"
        >
            {dirty
                ? 'Reload saved policy (discard edits)'
                : 'Refresh policy'}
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
            Loading geographic compatibility policy…
        </p>

    {:else if policy}

        <div
                class="flex flex-wrap items-center justify-between gap-4
                   rounded-lg border border-border-default p-4"
        >

            <div class="space-y-1">

                <p class="text-sm font-medium text-white">

                    {policy.resolutionLevel === 'SYSTEM_DEFAULT'
                        ? 'CHARRON system defaults active'
                        : 'Organization policy active'}

                </p>

                <p class="text-xs text-content-secondary">

                    {policy.persisted
                        ? `Policy revision ${policy.policyRevision}`
                        : 'Organization policy has not been saved.'}

                </p>

            </div>

            <label class="flex items-center gap-3 text-sm">

                Distance units

                <select
                        value={distanceUnit}
                        onchange={changeDistanceUnit}
                        disabled={loading || saving}
                        class="rounded-lg border border-border-strong
                           bg-surface-hover px-3 py-2 text-white
                           disabled:opacity-50"
                >
                    <option value="MI">Miles</option>
                    <option value="KM">Kilometers</option>
                </select>

            </label>

        </div>

        {#if !canManage}

            <p class="text-sm text-content-secondary">
                You have permission to view this policy.
                An authorized organization administrator can modify it.
            </p>

        {/if}

        <form onsubmit={savePolicy} class="space-y-6">

            <fieldset
                    disabled={!canManage ||
                    loading ||
                    saving ||
                    refreshRequired}
                    class="grid gap-4 lg:grid-cols-2"
            >

                {#each criteria as criterion (criterion.key)}

                    <div
                            class="space-y-3 rounded-lg
                               border border-border-default p-5"
                    >

                        <label
                                for={`geographic-policy-${criterion.key}`}
                                class="block text-sm font-medium text-white"
                        >
                            {criterion.label}
                        </label>

                        <p class="text-xs text-content-secondary">
                            {criterion.applicability}
                        </p>

                        <p class="text-sm text-content-secondary">
                            {criterion.description}
                        </p>

                        <div class="flex items-center gap-3">

                            <input
                                    id={`geographic-policy-${criterion.key}`}
                                    type="number"
                                    min="0"
                                    step="any"
                                    placeholder="No override"
                                    bind:value={draft[criterion.key]}
                                    class="min-w-0 flex-1 rounded-lg
                                       border border-border-strong
                                       bg-transparent px-3 py-2.5
                                       text-sm text-white
                                       disabled:opacity-60"
                            />

                            <span
                                    class="min-w-10 text-sm
                                       text-content-secondary"
                            >
                                {criterion.percentage
                                    ? '%'
                                    : distanceUnit === 'MI'
                                        ? 'mi'
                                        : 'km'}
                            </span>

                        </div>

                        <div class="space-y-1 rounded-lg
                                    bg-surface-elevated/50 p-3">

                            <p class="text-xs text-content-secondary">
                                Effective threshold
                            </p>

                            <p class="text-sm font-medium text-white">

                                {formatEffectiveValue(
                                    policy.effectiveCriteria[criterion.key],
                                    criterion
                                )}

                            </p>

                            <p class="text-xs text-emerald-400">

                                {policy.resolutionLevel === 'SYSTEM_DEFAULT'
                                    ? 'CHARRON system default'
                                    : 'Organization policy'}

                            </p>

                        </div>

                    </div>

                {/each}

            </fieldset>

            <div
                    class="space-y-2 rounded-lg
                       border border-border-default p-4
                       text-sm text-content-secondary"
            >

                <p>
                    Leave all four criteria blank to use CHARRON
                    system defaults. When an organization policy
                    contains at least one configured criterion,
                    blank criteria are excluded from evaluation.
                    Zero is a valid threshold.
                </p>

                <p>
                    Effective thresholds reflect the saved policy.
                    Changes take effect only after saving.
                </p>

                <p>
                    CHARRON system defaults are preliminary planning
                    assumptions and may be adjusted to reflect
                    organizational operating requirements.
                </p>

                <p>
                    Policy violations do not remove shipment
                    opportunities from discovery results.
                </p>

                <p>
                    Geographic compatibility does not establish
                    road routing, equipment capacity, loading
                    feasibility or delivery schedule compatibility.
                </p>

            </div>

            {#if canManage}

                <div class="flex flex-wrap items-center gap-3">

                    {#if policy.resolutionLevel === 'SYSTEM_DEFAULT'}

                        <button
                                type="button"
                                onclick={copySystemDefaults}
                                disabled={loading ||
                                saving ||
                                refreshRequired}
                                class="rounded-lg border border-border-strong
                                   px-4 py-2 text-sm text-white
                                   hover:bg-surface-hover
                                   disabled:opacity-50"
                        >
                            Copy system defaults
                        </button>

                    {/if}

                    <button
                            type="button"
                            onclick={useSystemDefaults}
                            disabled={loading ||
                            saving ||
                            refreshRequired ||
                            criteria.every(criterion =>
                                draft[criterion.key] === undefined)}
                            class="rounded-lg border border-border-strong
                               px-4 py-2 text-sm text-white
                               hover:bg-surface-hover
                               disabled:opacity-50"
                    >
                        Use system defaults
                    </button>

                </div>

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

                        {saving
                            ? 'Saving policy…'
                            : 'Save policy'}

                    </button>

                    {#if dirty}

                        <p class="text-sm text-amber-300">
                            Unsaved changes
                        </p>

                    {/if}

                </div>

            {/if}

        </form>

    {/if}

</section>