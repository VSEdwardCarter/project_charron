<script lang="ts">
    import { onMount, untrack } from 'svelte'

    import {
        operationalContext,
        type OperationalContext
    } from '../../lib/auth/session'

    import { ApiError } from '../../lib/api/apiError'

    import {
        registerCommercialShipment,
        type CommercialAgreementData,
        type ShipmentCommercialAgreement
    } from '../../lib/api/commercial'

    import type {
        ShipmentDemandData
    } from '../../lib/api/shipments'

    import {
        FREIGHT_FIELD_LABELS,
        type FreightField
    } from '../../lib/document/freightDocumentInterpreter'

    import FreightDocumentImport from './FreightDocumentImport.svelte'
    import CommercialAgreementForm from './CommercialAgreementForm.svelte'
    import ShipmentDemandForm from './ShipmentDemandForm.svelte'

    type RegistrationMode =
        | 'DOCUMENT'
        | 'MANUAL'

    type RegistrationStage =
        | 'DOCUMENT'
        | 'AGREEMENT'
        | 'DEMAND'

    type ReviewedFields =
        Partial<Record<FreightField, string>>

    interface Props {

        mode: RegistrationMode

        onSaved: (
            agreement: ShipmentCommercialAgreement
        ) => void

        onCancel: () => void
    }

    let {
        mode,
        onSaved,
        onCancel
    }: Props = $props()

    const documentMode = untrack(
        () => mode === 'DOCUMENT'
    )

    let stage = $state<RegistrationStage>(
        documentMode
            ? 'DOCUMENT'
            : 'AGREEMENT'
    )

    let reviewed =
        $state<ReviewedFields>({})

    let agreement =
        $state<CommercialAgreementData | null>(null)

    let workspaceInvalid = $state(false)

    let saving = $state(false)

    let originalContext: OperationalContext | null = null

    let destroyed = false

    const operationalHints: FreightField[] = [
        'REFERENCE',
        'PICKUP',
        'DELIVERY',
        'COMMODITY',
        'QUANTITY',
        'WEIGHT',
        'EQUIPMENT',
        'TEMPERATURE'
    ]

    // ========================================================
    // Workspace protection
    // ========================================================

    function contextIsCurrent(): boolean {

        if (
            destroyed ||
            workspaceInvalid ||
            originalContext === null
        ) {

            return false
        }

        try {

            const current = operationalContext()

            if (current !== originalContext) {

                return false
            }

            if (
                current.mode === 'SANDBOX' &&
                Date.parse(current.workspace.expiresAt) <= Date.now()
            ) {

                return false
            }

            return true

        } catch {

            return false
        }
    }

    function invalidateWorkspace(): void {

        workspaceInvalid = true

        reviewed = {}

        agreement = null
    }

    function requireCurrentContext(): boolean {

        if (contextIsCurrent()) {

            return true
        }

        invalidateWorkspace()

        return false
    }

    // ========================================================
    // Lifecycle
    // ========================================================

    onMount(() => {

        try {

            originalContext = operationalContext()

            requireCurrentContext()

        } catch {

            invalidateWorkspace()
        }

        const timer = window.setInterval(() => {

            if (!workspaceInvalid) {

                requireCurrentContext()
            }

        }, 1000)

        return () => {

            destroyed = true

            window.clearInterval(timer)

            reviewed = {}

            agreement = null

            originalContext = null
        }
    })

    // ========================================================
    // Document review
    // ========================================================

    function acceptDocumentReview(
        fields: ReviewedFields
    ): void {

        if (!requireCurrentContext()) {

            return
        }

        reviewed = { ...fields }

        stage = 'AGREEMENT'
    }

    // ========================================================
    // Commercial agreement review
    // ========================================================

    function acceptAgreement(
        confirmed: CommercialAgreementData
    ): void {

        if (!requireCurrentContext()) {

            return
        }

        agreement = confirmed

        stage = 'DEMAND'
    }

    function editAgreement(): void {

        if (
            saving ||
            !requireCurrentContext()
        ) {

            return
        }

        stage = 'AGREEMENT'
    }

    // ========================================================
    // Atomic shipment registration
    // ========================================================

    async function save(
        demand: ShipmentDemandData
    ): Promise<void> {

        if (saving) {

            return
        }

        if (!requireCurrentContext()) {

            throw new Error(
                'The operational workspace is no longer available.'
            )
        }

        const confirmed = agreement

        if (!confirmed) {

            throw new Error(
                'A confirmed commercial agreement is required.'
            )
        }

        saving = true

        try {

            const result =
                await registerCommercialShipment({

                    demand,

                    agreement: confirmed
                })

            if (
                destroyed ||
                !requireCurrentContext()
            ) {

                return
            }

            // Both resources have been persisted atomically.
            // The returned agreement contains the shipment snapshot.

            reviewed = {}

            agreement = null

            onSaved(result)

        } catch (failure) {

            if (
                destroyed ||
                !requireCurrentContext()
            ) {

                return
            }

            if (
                failure instanceof ApiError &&
                failure.status >= 400 &&
                failure.status < 500
            ) {

                throw failure
            }

            // A connection or server failure may leave the
            // outcome of an already submitted command uncertain.

            throw new Error(

                'Shipment registration could not be confirmed. ' +

                'Check the shipment list for the submitted ' +
                'reference before retrying.'

            )

        } finally {

            if (!destroyed) {

                saving = false
            }
        }
    }

    // ========================================================
    // Cancellation
    // ========================================================

    function cancel(): void {

        if (saving && !workspaceInvalid) {

            return
        }

        reviewed = {}

        agreement = null

        onCancel()
    }
</script>

<div class="space-y-5">

    {#if workspaceInvalid}

        <section
                class="rounded-xl border border-red-500/30
                   bg-red-500/5 p-5"
        >
            <h3 class="font-semibold text-red-400">
                Operational workspace unavailable
            </h3>

            <p class="mt-2 text-sm text-content-secondary">
                The workspace has changed or expired.
                Unsaved document review and commercial information
                have been discarded.
            </p>

            <button
                    type="button"
                    onclick={cancel}
                    class="mt-4 rounded-lg border border-border-default
                       px-4 py-2 text-sm text-white"
            >
                Close registration
            </button>
        </section>

    {:else}

        <div
                aria-label="Registration progress"
                class="flex flex-wrap gap-2 text-xs"
        >
            {#if documentMode}
                <span
                        class="rounded-full px-3 py-1
                           {stage === 'DOCUMENT'
                               ? 'bg-action-accent text-white'
                               : 'bg-surface-elevated text-content-secondary'}"
                >
                    Document review
                </span>
            {/if}

            <span
                    class="rounded-full px-3 py-1
                       {stage === 'AGREEMENT'
                           ? 'bg-action-accent text-white'
                           : 'bg-surface-elevated text-content-secondary'}"
            >
                Commercial agreement
            </span>

            <span
                    class="rounded-full px-3 py-1
                       {stage === 'DEMAND'
                           ? 'bg-action-accent text-white'
                           : 'bg-surface-elevated text-content-secondary'}"
            >
                Shipment demand
            </span>
        </div>

        {#if stage === 'DOCUMENT'}

            <FreightDocumentImport
                    onConfirm={acceptDocumentReview}
                    onCancel={cancel}
            />

        {:else if stage === 'AGREEMENT'}

            <CommercialAgreementForm
                    reviewedFields={reviewed}
                    initialAgreement={agreement}
                    onConfirm={acceptAgreement}
                    onCancel={cancel}
            />

        {:else if stage === 'DEMAND' && agreement}

            <section
                    class="rounded-xl border border-border-default
                       bg-surface-panel p-4"
            >
                <div
                        class="flex flex-wrap items-center
                           justify-between gap-3"
                >
                    <h3 class="font-semibold text-white">
                        Confirmed commercial agreement
                    </h3>

                    <button
                            type="button"
                            onclick={editAgreement}
                            disabled={saving}
                            class="rounded-lg border border-border-default
                               px-3 py-2 text-xs text-white
                               disabled:opacity-50"
                    >
                        Edit agreement
                    </button>
                </div>

                <dl class="mt-3 grid gap-3 sm:grid-cols-2 lg:grid-cols-4">

                    <div>
                        <dt class="text-xs text-content-secondary">
                            Status
                        </dt>

                        <dd class="mt-1 text-sm text-white">
                            {agreement.terms.status}
                        </dd>
                    </div>

                    <div>
                        <dt class="text-xs text-content-secondary">
                            Direction
                        </dt>

                        <dd class="mt-1 text-sm text-white">
                            {agreement.terms.compensationDirection}
                        </dd>
                    </div>

                    <div>
                        <dt class="text-xs text-content-secondary">
                            Agreed total
                        </dt>

                        <dd class="mt-1 text-sm text-white">
                            {#if agreement.terms.agreedTotalAmount !== null}
                                {agreement.terms.currencyCode}
                                {agreement.terms.agreedTotalAmount}
                            {:else}
                                Not established
                            {/if}
                        </dd>
                    </div>

                    <div>
                        <dt class="text-xs text-content-secondary">
                            Commercial parties
                        </dt>

                        <dd class="mt-1 text-sm text-white">
                            {agreement.parties.length}
                        </dd>
                    </div>

                </dl>

                <p class="mt-3 text-xs text-content-secondary">
                    Editing the agreement will reset unsaved
                    shipment demand entries.
                </p>
            </section>

            {#if operationalHints.some(field => reviewed[field])}

                <section
                        class="rounded-xl border border-border-default
                           bg-surface-panel p-4"
                >
                    <h3 class="font-semibold text-white">
                        Reviewed transportation information
                    </h3>

                    <p class="mt-1 text-sm text-content-secondary">
                        Use these values to select the correct
                        locations, scheduling and cargo definitions.
                    </p>

                    <dl class="mt-4 grid gap-4 sm:grid-cols-2">

                        {#each operationalHints as field}
                            {#if reviewed[field]}
                                <div>
                                    <dt
                                            class="text-xs
                                               text-content-secondary"
                                    >
                                        {FREIGHT_FIELD_LABELS[field]}
                                    </dt>

                                    <dd
                                            class="mt-1 whitespace-pre-wrap
                                               break-words text-sm text-white"
                                    >
                                        {reviewed[field]}
                                    </dd>
                                </div>
                            {/if}
                        {/each}

                    </dl>
                </section>

            {/if}

            <ShipmentDemandForm
                    initialReference={reviewed.REFERENCE ?? ''}
                    submitLabel="Register shipment and agreement"
                    onSubmit={save}
                    onCancel={cancel}
            />

            <p class="text-xs text-content-secondary">
                The shipment and commercial agreement will be
                saved together. Unused document review information
                will be discarded.
            </p>

        {/if}

    {/if}

</div>