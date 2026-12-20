<script lang="ts">
    import { onMount } from 'svelte'

    import {
        operationalContext,
        type OperationalContext
    } from '../../lib/auth/session'

    import { ApiError } from '../../lib/api/apiError'

    import {
        getLatestCommercialAgreement,
        getCommercialAgreementHistory,
        appendCommercialAgreement,
        type ShipmentCommercialAgreement,
        type CommercialAgreementData
    } from '../../lib/api/commercial'

    import type {
        Shipment
    } from '../../lib/api/shipments'

    import CommercialAgreementForm from './CommercialAgreementForm.svelte'

    // ========================================================
    // Component contracts
    // ========================================================

    interface Props {

        shipment: Shipment

        canManage: boolean
    }

    let {
        shipment,
        canManage
    }: Props = $props()

    // ========================================================
    // Component state
    // ========================================================

    let latest =
        $state<ShipmentCommercialAgreement | null>(null)

    let selected =
        $state<ShipmentCommercialAgreement | null>(null)

    let history =
        $state<ShipmentCommercialAgreement[]>([])

    let loading = $state(true)

    let error = $state<string | null>(null)

    let historyVisible = $state(false)

    let historyLoading = $state(false)

    let historyError = $state<string | null>(null)

    let historyOffset = $state(0)

    let hasNextHistoryPage = $state(false)

    let workspaceInvalid = $state(false)

    let editing = $state(false)

    let saving = $state(false)

    let revisionBlocked = $state(false)

    let revisionError = $state<string | null>(null)

    let revisionNotice = $state<string | null>(null)

    let expectedAgreementRevision = 0

    let expectedDemandRevision = $state(0)

    let editorInput =
        $state<CommercialAgreementData | null>(null)

    const HISTORY_PAGE_SIZE = 10

    let latestRequest: AbortController | null = null

    let historyRequest: AbortController | null = null

    let originalContext: OperationalContext | null = null

    let destroyed = false

    let viewingHistoricalRevision = $derived(
        selected !== null &&
        latest !== null &&
        selected.id !== latest.id
    )

    let recordedDemandDiffers = $derived(
        selected !== null &&
        selected.shipmentDemandRevision !==
        shipment.demandRevision
    )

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

        latestRequest?.abort()

        historyRequest?.abort()

        latest = null
        selected = null
        history = []

        editorInput = null
        editing = false

        revisionNotice = null
        revisionError = null

        error = null
        historyError = null
    }

    function requireCurrentContext(): boolean {

        if (contextIsCurrent()) {

            return true
        }

        invalidateWorkspace()

        return false
    }

    // ========================================================
    // Display formatting
    // ========================================================

    function formatDate(value: string): string {

        const date = new Date(value)

        if (!Number.isFinite(date.getTime())) {

            return value
        }

        return date.toLocaleString(undefined, {

            year: 'numeric',

            month: 'short',

            day: 'numeric',

            hour: 'numeric',

            minute: '2-digit',

            timeZoneName: 'short'
        })
    }

    function formatClassification(
        value: string
    ): string {

        const words =
            value.toLowerCase().replace(/_/g, ' ')

        return words.charAt(0).toUpperCase() +
            words.slice(1)
    }

    // ========================================================
    // Latest commercial agreement
    // ========================================================

    async function loadLatest(): Promise<void> {

        if (!requireCurrentContext() || saving) {

            return
        }

        latestRequest?.abort()

        historyRequest?.abort()

        const controller = new AbortController()

        latestRequest = controller

        loading = true

        error = null

        latest = null
        selected = null

        history = []
        historyVisible = false
        historyLoading = false
        historyError = null

        editing = false
        editorInput = null

        revisionError = null
        revisionBlocked = false

        try {

            const agreement =
                await getLatestCommercialAgreement(

                    shipment.id,

                    controller.signal
                )

            if (
                controller.signal.aborted ||
                !requireCurrentContext()
            ) {

                return
            }

            latest = agreement

            selected = agreement

        } catch (failure) {

            if (
                controller.signal.aborted ||
                !requireCurrentContext()
            ) {

                return
            }

            if (
                failure instanceof ApiError &&
                failure.isNotFound
            ) {

                // Having no commercial agreement is a valid
                // state for an operational shipment.

                latest = null
                selected = null

            } else {

                error = failure instanceof Error

                    ? failure.message

                    : 'Unable to retrieve commercial agreement.'
            }

        } finally {

            if (
                !destroyed &&
                latestRequest === controller
            ) {

                latestRequest = null

                loading = false
            }
        }
    }

    // ========================================================
    // Paginated agreement history
    // ========================================================

    async function loadHistory(
        offset: number = 0
    ): Promise<void> {

        if (!requireCurrentContext() || editing) {

            return
        }

        historyRequest?.abort()

        const controller = new AbortController()

        historyRequest = controller

        historyVisible = true

        historyLoading = true

        historyError = null

        history = []

        hasNextHistoryPage = false

        try {

            const records =
                await getCommercialAgreementHistory(

                    shipment.id,

                    {
                        limit: HISTORY_PAGE_SIZE + 1,

                        offset,

                        signal: controller.signal
                    }
                )

            if (
                controller.signal.aborted ||
                !requireCurrentContext()
            ) {

                return
            }

            history =
                records.slice(0, HISTORY_PAGE_SIZE)

            hasNextHistoryPage =
                records.length > HISTORY_PAGE_SIZE

            historyOffset = offset

        } catch (failure) {

            if (
                controller.signal.aborted ||
                !requireCurrentContext()
            ) {

                return
            }

            historyError = failure instanceof Error

                ? failure.message

                : 'Unable to retrieve agreement history.'

        } finally {

            if (
                !destroyed &&
                historyRequest === controller
            ) {

                historyRequest = null

                historyLoading = false
            }
        }
    }

    function selectRevision(
        agreement: ShipmentCommercialAgreement
    ): void {

        if (!requireCurrentContext() || editing) {

            return
        }

        selected = agreement
    }

    function displayLatest(): void {

        if (!requireCurrentContext() || editing) {

            return
        }

        selected = latest
    }

    function closeHistory(): void {

        historyRequest?.abort()

        history = []

        historyVisible = false

        historyLoading = false

        historyError = null

        displayLatest()
    }

    // ========================================================
    // Revision preparation
    // ========================================================

    function openEditor(): void {

        if (
            !canManage ||
            loading ||
            error ||
            saving ||
            !requireCurrentContext()
        ) {

            return
        }

        expectedAgreementRevision =
            latest?.agreementRevision ?? 0

        expectedDemandRevision =
            shipment.demandRevision

        if (
            !Number.isSafeInteger(expectedAgreementRevision) ||
            !Number.isSafeInteger(expectedDemandRevision) ||
            expectedAgreementRevision < 0 ||
            expectedDemandRevision < 0
        ) {

            revisionError =
                'Commercial or demand revision cannot be safely represented.'

            return
        }

        editorInput = latest

            ? {

                terms: { ...latest.terms },

                parties: latest.parties.map(party => ({

                    role: party.role,

                    counterpartyId: party.counterpartyId,

                    identity: { ...party.identity }
                })),

                compensation: latest.compensation.map(
                    component => ({

                        componentType:
                        component.componentType,

                        description: component.description,

                        currencyCode: component.currencyCode,

                        amount: component.amount
                    })
                )
            }

            : null

        closeHistory()

        revisionError = null

        revisionNotice = null

        revisionBlocked = false

        editing = true
    }

    function closeEditor(): void {

        if (saving) return

        editing = false

        editorInput = null

        revisionError = null

        revisionBlocked = false
    }

    // ========================================================
    // Record a new immutable agreement revision
    // ========================================================

    async function saveRevision(
        agreement: CommercialAgreementData
    ): Promise<void> {

        if (
            saving ||
            revisionBlocked ||
            !editing ||
            !canManage ||
            !requireCurrentContext()
        ) {

            return
        }

        saving = true

        revisionError = null

        try {

            const result =
                await appendCommercialAgreement(

                    shipment.id,

                    {

                        expectedDemandRevision,

                        expectedAgreementRevision,

                        agreement
                    }
                )

            if (!requireCurrentContext()) {

                return
            }

            latest = result

            selected = result

            history = []

            historyVisible = false

            editing = false

            editorInput = null

            revisionNotice =
                `Commercial agreement revision ` +
                `${result.agreementRevision} recorded.`

        } catch (failure) {

            if (!requireCurrentContext()) {

                return
            }

            if (

                failure instanceof ApiError &&

                failure.isConflict

            ) {

                revisionBlocked = true

                revisionError =

                    'The shipment demand or commercial agreement ' +

                    'has changed. Close this editor, refresh the ' +
                    'shipment, and review the latest agreement ' +
                    'before submitting another revision.'

            } else if (

                failure instanceof ApiError &&

                failure.status >= 400 &&

                failure.status < 500

            ) {

                revisionError = failure.message

            } else {

                revisionBlocked = true

                revisionError =

                    'The commercial revision could not be confirmed. ' +

                    'Close this editor and refresh the agreement ' +
                    'history before retrying.'
            }

        } finally {

            if (!destroyed) {

                saving = false
            }
        }
    }

    // ========================================================
    // Lifecycle
    // ========================================================

    onMount(() => {

        try {

            originalContext = operationalContext()

            void loadLatest()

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

            latestRequest?.abort()

            historyRequest?.abort()

            latest = null

            selected = null

            history = []

            editorInput = null

            originalContext = null
        }
    })
</script>

<section
        class="space-y-4 border-t border-border-default pt-5"
>
    <div
            class="flex flex-wrap items-center
               justify-between gap-3"
    >
        <div>
            <h5 class="font-semibold text-white">
                Commercial agreement
            </h5>

            <p class="mt-1 text-xs text-content-secondary">
                Historical transportation commercial terms
                and expected compensation.
            </p>
        </div>

        {#if !workspaceInvalid && !editing}
            <div class="flex flex-wrap gap-2">

                <button
                        type="button"
                        onclick={() => void loadLatest()}
                        disabled={loading || saving}
                        class="rounded-lg border border-border-default
                           px-3 py-2 text-xs text-white
                           disabled:opacity-50"
                >
                    Refresh
                </button>

                {#if canManage && !loading && !error}
                    <button
                            type="button"
                            onclick={openEditor}
                            class="rounded-lg bg-action-primary
                               px-3 py-2 text-xs font-medium
                               text-action-text"
                    >
                        {latest
                            ? 'Record new revision'
                            : 'Record commercial agreement'}
                    </button>
                {/if}

            </div>
        {/if}
    </div>

    {#if workspaceInvalid}

        <p role="alert" class="text-sm text-red-400">
            The operational workspace is no longer available.
        </p>

    {:else}

        {#if revisionNotice}
            <p
                    role="status"
                    class="rounded-lg border border-emerald-500/30
                       bg-emerald-500/10 p-3
                       text-sm text-emerald-400"
            >
                {revisionNotice}
            </p>
        {/if}

        {#if revisionError}
            <p
                    role="alert"
                    class="rounded-lg border border-red-500/30
                       bg-red-500/10 p-3 text-sm text-red-400"
            >
                {revisionError}
            </p>
        {/if}

        {#if editing}

            <div
                    class="rounded-lg border border-border-default
                       bg-surface-base p-4"
            >
                <p class="mb-4 text-sm text-content-secondary">
                    The existing commercial agreement will be
                    retained. Confirming this form records a new
                    agreement revision against shipment demand
                    revision {expectedDemandRevision}.
                </p>

                <fieldset
                        disabled={saving || revisionBlocked}
                        class="disabled:opacity-60"
                >
                    <CommercialAgreementForm
                            initialAgreement={editorInput}
                            onConfirm={data => void saveRevision(data)}
                            onCancel={closeEditor}
                    />
                </fieldset>

                {#if saving}
                    <p
                            role="status"
                            class="mt-3 text-sm text-content-secondary"
                    >
                        Recording commercial agreement…
                    </p>
                {/if}

                {#if revisionBlocked}
                    <button
                            type="button"
                            onclick={closeEditor}
                            class="mt-3 rounded-lg
                               border border-border-default
                               px-3 py-2 text-sm text-white"
                    >
                        Discard unsaved revision
                    </button>
                {/if}
            </div>

        {:else if loading}

            <p role="status" class="text-sm text-content-secondary">
                Retrieving commercial agreement…
            </p>

        {:else if error}

            <p role="alert" class="text-sm text-red-400">
                {error}
            </p>

        {:else if !selected}

            <p class="text-sm text-content-secondary">
                No commercial agreement has been recorded
                for this shipment.
            </p>

        {:else}

            <!-- ===========================================
                 Agreement revision identity
                 =========================================== -->

            <div
                    class="flex flex-wrap items-center
                       justify-between gap-3"
            >
                <div>
                    <span
                            class="rounded-md bg-surface-elevated
                               px-2 py-1 text-xs text-white"
                    >
                        Revision {selected.agreementRevision}
                    </span>

                    {#if viewingHistoricalRevision}
                        <span class="ml-2 text-xs text-amber-400">
                            Historical revision
                        </span>
                    {:else}
                        <span class="ml-2 text-xs text-emerald-400">
                            Latest revision
                        </span>
                    {/if}
                </div>

                <div class="flex flex-wrap gap-2">

                    {#if viewingHistoricalRevision}
                        <button
                                type="button"
                                onclick={displayLatest}
                                class="rounded-lg border border-border-default
                                   px-3 py-2 text-xs text-white"
                        >
                            View latest
                        </button>
                    {/if}

                    <button
                            type="button"
                            onclick={() => {
                            if (historyVisible) {
                                closeHistory()
                            } else {
                                void loadHistory(0)
                            }
                        }}
                            class="rounded-lg border border-border-default
                               px-3 py-2 text-xs text-white"
                    >
                        {historyVisible
                            ? 'Close history'
                            : 'View revision history'}
                    </button>

                </div>
            </div>

            {#if historyVisible}

                <div
                        class="rounded-lg border border-border-default
                           bg-surface-base p-3"
                >
                    <h6 class="text-sm font-medium text-white">
                        Agreement revision history
                    </h6>

                    {#if historyLoading}

                        <p class="mt-3 text-sm text-content-secondary">
                            Loading revisions…
                        </p>

                    {:else if historyError}

                        <p role="alert" class="mt-3 text-sm text-red-400">
                            {historyError}
                        </p>

                        <button
                                type="button"
                                onclick={() => void loadHistory(historyOffset)}
                                class="mt-2 text-xs text-action-accent"
                        >
                            Retry history
                        </button>

                    {:else}

                        <div
                                class="mt-3 divide-y
                                   divide-border-default"
                        >
                            {#each history as record (record.id)}
                                <button
                                        type="button"
                                        onclick={() => selectRevision(record)}
                                        aria-pressed={selected.id === record.id}
                                        class="flex w-full flex-wrap items-center
                                           justify-between gap-3 py-3
                                           text-left"
                                >
                                    <div>
                                        <p class="text-sm text-white">
                                            Revision
                                            {record.agreementRevision}
                                        </p>

                                        <p class="text-xs text-content-secondary">
                                            {formatDate(record.recordedAt)}
                                        </p>
                                    </div>

                                    <div class="text-right">
                                        <p class="text-xs text-content-secondary">
                                            {formatClassification(record.terms.status)}
                                        </p>

                                        <p class="text-sm text-white">
                                            {record.terms.agreedTotalAmount
                                            === null
                                                ? 'Not established'
                                                : `${record.terms.currencyCode} ${record.terms.agreedTotalAmount}`}
                                        </p>
                                    </div>
                                </button>
                            {/each}
                        </div>

                        <div
                                class="mt-3 flex items-center
                                   justify-between gap-3"
                        >
                            <button
                                    type="button"
                                    disabled={historyOffset === 0}
                                    onclick={() => void loadHistory(
                                    Math.max(
                                        0,
                                        historyOffset - HISTORY_PAGE_SIZE
                                    )
                                )}
                                    class="text-xs text-white disabled:opacity-40"
                            >
                                Previous
                            </button>

                            <button
                                    type="button"
                                    disabled={!hasNextHistoryPage}
                                    onclick={() => void loadHistory(
                                    historyOffset + HISTORY_PAGE_SIZE
                                )}
                                    class="text-xs text-white disabled:opacity-40"
                            >
                                Next
                            </button>
                        </div>

                    {/if}

                </div>

            {/if}

            <!-- ===========================================
                 Commercial summary
                 =========================================== -->

            <dl class="grid gap-4 sm:grid-cols-2 xl:grid-cols-4">

                <div>
                    <dt class="text-xs text-content-secondary">
                        Source
                    </dt>

                    <dd class="mt-1 text-sm text-white">
                        {formatClassification(selected.terms.sourceType)}
                    </dd>
                </div>

                <div>
                    <dt class="text-xs text-content-secondary">
                        Commercial status
                    </dt>

                    <dd class="mt-1 text-sm text-white">
                        {formatClassification(selected.terms.status)}
                    </dd>
                </div>

                <div>
                    <dt class="text-xs text-content-secondary">
                        Compensation direction
                    </dt>

                    <dd class="mt-1 text-sm text-white">
                        {formatClassification(
                            selected.terms.compensationDirection
                        )}
                    </dd>
                </div>

                <div>
                    <dt class="text-xs text-content-secondary">
                        Agreed total
                    </dt>

                    <dd class="mt-1 font-semibold text-white">
                        {#if selected.terms.agreedTotalAmount !== null}
                            {selected.terms.currencyCode}
                            {selected.terms.agreedTotalAmount}
                        {:else}
                            Not established
                        {/if}
                    </dd>
                </div>

                <div>
                    <dt class="text-xs text-content-secondary">
                        Confirmation reference
                    </dt>

                    <dd class="mt-1 text-sm text-white">
                        {selected.terms.confirmationReference ?? '—'}
                    </dd>
                </div>

                <div>
                    <dt class="text-xs text-content-secondary">
                        Purchase order
                    </dt>

                    <dd class="mt-1 text-sm text-white">
                        {selected.terms.purchaseOrderReference ?? '—'}
                    </dd>
                </div>

                <div>
                    <dt class="text-xs text-content-secondary">
                        Confirmation date
                    </dt>

                    <dd class="mt-1 text-sm text-white">
                        {selected.terms.confirmationDate ?? '—'}
                    </dd>
                </div>

                <div>
                    <dt class="text-xs text-content-secondary">
                        Recorded
                    </dt>

                    <dd class="mt-1 text-sm text-white">
                        {formatDate(selected.recordedAt)}
                    </dd>
                </div>

            </dl>

            <p class="text-xs text-content-secondary">
                Agreed compensation does not represent
                realized revenue or expense.
            </p>

            <!-- ===========================================
                 Historical shipment demand
                 =========================================== -->

            {#if recordedDemandDiffers}
                <div
                        class="rounded-lg border border-amber-500/30
                           bg-amber-500/10 p-3 text-xs text-amber-400"
                >
                    This agreement was recorded against demand
                    revision {selected.shipmentDemandRevision}.
                    The current shipment is at demand
                    revision {shipment.demandRevision}.
                </div>
            {/if}

            <details
                    class="rounded-lg border border-border-default p-3"
            >
                <summary
                        class="cursor-pointer text-sm
                           font-medium text-white"
                >
                    Recorded shipment demand snapshot
                </summary>

                <dl class="mt-4 grid gap-4 sm:grid-cols-2">

                    <div>
                        <dt class="text-xs text-content-secondary">
                            Shipment reference
                        </dt>

                        <dd class="mt-1 text-sm text-white">
                            {selected.shipmentSnapshot.shipment.reference}
                        </dd>
                    </div>

                    <div>
                        <dt class="text-xs text-content-secondary">
                            Demand revision
                        </dt>

                        <dd class="mt-1 text-sm text-white">
                            {selected.shipmentDemandRevision}
                        </dd>
                    </div>

                    <div>
                        <dt class="text-xs text-content-secondary">
                            Recorded origin
                        </dt>

                        <dd class="mt-1 text-sm text-white">
                            {selected.shipmentSnapshot.origin.name}
                        </dd>
                    </div>

                    <div>
                        <dt class="text-xs text-content-secondary">
                            Recorded destination
                        </dt>

                        <dd class="mt-1 text-sm text-white">
                            {selected.shipmentSnapshot.destination.name}
                        </dd>
                    </div>

                    <div>
                        <dt class="text-xs text-content-secondary">
                            Available for pickup
                        </dt>

                        <dd class="mt-1 text-sm text-white">
                            {formatDate(
                                selected.shipmentSnapshot.shipment
                                    .availableForPickupAt
                            )}
                        </dd>
                    </div>

                    <div>
                        <dt class="text-xs text-content-secondary">
                            Recorded delivery window
                        </dt>

                        <dd class="mt-1 text-sm text-white">
                            {formatDate(
                                selected.shipmentSnapshot.shipment
                                    .deliveryWindowStart
                            )}

                            –

                            {formatDate(
                                selected.shipmentSnapshot.shipment
                                    .deliveryWindowEnd
                            )}
                        </dd>
                    </div>

                </dl>

                <div class="mt-4 space-y-2">

                    <h6 class="text-sm font-medium text-white">
                        Recorded cargo
                    </h6>

                    {#each selected.shipmentSnapshot.cargo as item}
                        <div
                                class="flex items-center justify-between gap-3
                                   rounded-md bg-surface-elevated p-3"
                        >
                            <span class="text-sm text-white">
                                {item.name}
                            </span>

                            <span class="text-sm text-content-secondary">
                                Quantity: {item.line.quantity}
                            </span>
                        </div>
                    {/each}

                </div>
            </details>

            <!-- ===========================================
                 Commercial parties
                 =========================================== -->

            <div class="space-y-3">
                <h6 class="text-sm font-medium text-white">
                    Commercial parties
                </h6>

                {#if selected.parties.length === 0}
                    <p class="text-sm text-content-secondary">
                        No parties recorded.
                    </p>
                {/if}

                <div class="grid gap-3 lg:grid-cols-2">

                    {#each selected.parties as party (party.id)}
                        <article
                                class="rounded-lg border border-border-default
                                   bg-surface-base p-3"
                        >
                            <p class="text-xs text-content-secondary">
                                {formatClassification(party.role)}
                            </p>

                            <h6 class="mt-1 font-medium text-white">
                                {party.identity.companyName}
                            </h6>

                            <dl class="mt-3 space-y-2 text-xs">

                                {#if party.identity.countryCode}
                                    <div>
                                        <dt class="text-content-secondary">
                                            Country
                                        </dt>

                                        <dd class="text-white">
                                            {party.identity.countryCode}
                                        </dd>
                                    </div>
                                {/if}

                                {#if party.identity.mcNumber}
                                    <div>
                                        <dt class="text-content-secondary">
                                            MC number
                                        </dt>

                                        <dd class="text-white">
                                            {party.identity.mcNumber}
                                        </dd>
                                    </div>
                                {/if}

                                {#if party.identity.dotNumber}
                                    <div>
                                        <dt class="text-content-secondary">
                                            USDOT number
                                        </dt>

                                        <dd class="text-white">
                                            {party.identity.dotNumber}
                                        </dd>
                                    </div>
                                {/if}

                                {#if party.identity.contactName}
                                    <div>
                                        <dt class="text-content-secondary">
                                            Contact
                                        </dt>

                                        <dd class="text-white">
                                            {party.identity.contactName}
                                        </dd>
                                    </div>
                                {/if}

                                {#if party.identity.contactEmail}
                                    <div>
                                        <dt class="text-content-secondary">
                                            Email
                                        </dt>

                                        <dd class="break-words text-white">
                                            {party.identity.contactEmail}
                                        </dd>
                                    </div>
                                {/if}

                                {#if party.identity.contactPhone}
                                    <div>
                                        <dt class="text-content-secondary">
                                            Phone
                                        </dt>

                                        <dd class="text-white">
                                            {party.identity.contactPhone}
                                        </dd>
                                    </div>
                                {/if}

                                {#if party.identity.billingAddress}
                                    <div>
                                        <dt class="text-content-secondary">
                                            Billing address
                                        </dt>

                                        <dd
                                                class="whitespace-pre-wrap
                                                   break-words text-white"
                                        >
                                            {party.identity.billingAddress}
                                        </dd>
                                    </div>
                                {/if}

                            </dl>
                        </article>
                    {/each}

                </div>
            </div>

            <!-- ===========================================
                 Compensation breakdown
                 =========================================== -->

            <div class="space-y-3">
                <h6 class="text-sm font-medium text-white">
                    Compensation components
                </h6>

                {#if selected.compensation.length === 0}
                    <p class="text-sm text-content-secondary">
                        No compensation components recorded.
                    </p>
                {:else}
                    <div
                            class="divide-y divide-border-default
                               rounded-lg border border-border-default"
                    >
                        {#each selected.compensation as component (component.id)}
                            <div
                                    class="flex flex-wrap items-center
                                       justify-between gap-3 p-3"
                            >
                                <div>
                                    <p class="text-sm text-white">
                                        {formatClassification(
                                            component.componentType
                                        )}
                                    </p>

                                    {#if component.description}
                                        <p class="text-xs text-content-secondary">
                                            {component.description}
                                        </p>
                                    {/if}
                                </div>

                                <span class="text-sm font-medium text-white">
                                    {component.currencyCode}
                                    {component.amount}
                                </span>
                            </div>
                        {/each}
                    </div>
                {/if}
            </div>

            <!-- ===========================================
                 Additional terms
                 =========================================== -->

            <details
                    class="rounded-lg border border-border-default p-3"
            >
                <summary
                        class="cursor-pointer text-sm
                           font-medium text-white"
                >
                    Additional commercial terms
                </summary>

                <dl class="mt-4 space-y-4">

                    <div>
                        <dt class="text-xs text-content-secondary">
                            Payment terms
                        </dt>

                        <dd class="mt-1 whitespace-pre-wrap break-words text-sm text-white">
                            {selected.terms.paymentTerms ?? 'Not recorded'}
                        </dd>
                    </div>

                    <div>
                        <dt class="text-xs text-content-secondary">
                            Detention terms
                        </dt>

                        <dd class="mt-1 whitespace-pre-wrap break-words text-sm text-white">
                            {selected.terms.detentionTerms ?? 'Not recorded'}
                        </dd>
                    </div>

                    <div>
                        <dt class="text-xs text-content-secondary">
                            Layover terms
                        </dt>

                        <dd class="mt-1 whitespace-pre-wrap break-words text-sm text-white">
                            {selected.terms.layoverTerms ?? 'Not recorded'}
                        </dd>
                    </div>

                    <div>
                        <dt class="text-xs text-content-secondary">
                            Cancellation terms
                        </dt>

                        <dd class="mt-1 whitespace-pre-wrap break-words text-sm text-white">
                            {selected.terms.cancellationTerms ?? 'Not recorded'}
                        </dd>
                    </div>

                    <div>
                        <dt class="text-xs text-content-secondary">
                            Commercial notes
                        </dt>

                        <dd class="mt-1 whitespace-pre-wrap break-words text-sm text-white">
                            {selected.terms.commercialNotes ?? 'Not recorded'}
                        </dd>
                    </div>

                </dl>
            </details>

        {/if}

    {/if}
</section>