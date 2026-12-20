<script lang="ts">
    import { onMount, tick } from 'svelte'

    import {
        getShipments,
        getShipment,
        registerShipment,
        modifyShipment,
        cancelShipment,
        type Shipment,
        type ShipmentStatus,
        type ShipmentDemandData
    } from '../../lib/api/shipments'

    import {
        getLocation,
        type OperationalLocation
    } from '../../lib/api/locations'

    import { getCargo } from '../../lib/api/cargo'
    import { ApiError } from '../../lib/api/apiError'

    import type {
        ShipmentCommercialAgreement
    } from '../../lib/api/commercial'

    import CommercialShipmentRegistration from './CommercialShipmentRegistration.svelte'
    import ShipmentCommercialDetails from './ShipmentCommercialDetails.svelte'

    import ShipmentDemandForm from './ShipmentDemandForm.svelte'
    import ShipmentGeographicDiscovery from './ShipmentGeographicDiscovery.svelte'

    interface Props {
        canManage: boolean
        canManageCommercial?: boolean
        canReadCommercial?: boolean
        planningMode?: boolean
    }

    let {
        canManage: managementAllowed,
        canManageCommercial: commercialManagementAllowed = false,
        canReadCommercial: commercialReadAllowed = false,
        planningMode = false
    }: Props = $props()

    let canManage = $derived(
        managementAllowed && !planningMode
    )

    let canManageCommercial = $derived(
        canManage && commercialManagementAllowed
    )

    let canReadCommercial = $derived(
        commercialReadAllowed && !planningMode
    )

    const PAGE_SIZE = 25
    const LOCATION_LOOKUP_CONCURRENCY = 5

    let shipments = $state<Shipment[]>([])

    let statusFilter =
        $state<ShipmentStatus | 'ALL'>('ALL')

    let referenceInput = $state('')
    let referenceFilter = $state('')

    let offset = $state(0)
    let hasNextPage = $state(false)

    let loading = $state(true)
    let error = $state<string | null>(null)
    let notice = $state<string | null>(null)

    let locationCache =
        $state<Record<string, OperationalLocation>>({})

    let locationLookupFailed = $state(false)

    let cargoNames = $state<Record<string, string>>({})
    let cargoNamesLoaded = $state(false)
    let loadingCargoNames = $state(false)
    let cargoLookupError = $state<string | null>(null)

    let showForm = $state(false)

    let commercialRegistration =
        $state<'DOCUMENT' | 'MANUAL' | null>(null)

    let editingShipment =
        $state<Shipment | null>(null)

    let selectedShipment =
        $state<Shipment | null>(null)

    let formVersion = $state(0)

    let pendingCancellation =
        $state<Shipment | null>(null)

    let cancelling = $state(false)
    let cancellationConflict = $state(false)
    let cancellationError = $state<string | null>(null)

    let pageRequest: AbortController | null = null
    let destroyed = false

    let pageRoot = $state<HTMLDivElement>()

    let planningOverviewScroll: {
        element: Element
        top: number
        left: number
    }[] = []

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

    function locationName(locationId: string): string {

        return locationCache[locationId]?.name
            ?? locationId
    }

    function cargoName(cargoId: string): string {

        return cargoNames[cargoId] ?? cargoId
    }

    function totalQuantity(shipment: Shipment): number {

        return shipment.cargo.reduce(
            (total, line) => total + line.quantity,
            0
        )
    }

    function statusClass(status: ShipmentStatus): string {

        return status === 'PENDING'
            ? 'bg-amber-500/10 text-amber-400'
            : 'bg-surface-elevated text-content-secondary'
    }

    function validateRevision(revision: number): void {

        if (
            !Number.isSafeInteger(revision) ||
            revision < 0
        ) {

            throw new Error(
                'The shipment revision cannot be safely represented.'
            )
        }
    }

    // ========================================================
    // Resolve location names
    // ========================================================

    async function resolveLocations(
        records: Shipment[],
        signal: AbortSignal
    ): Promise<void> {

        const ids = Array.from(
            new Set(
                records.flatMap(shipment => [
                    shipment.originLocationId,
                    shipment.destinationLocationId
                ])
            )
        ).filter(id => !locationCache[id])

        let index = 0

        async function worker(): Promise<void> {

            while (
                index < ids.length &&
                !destroyed &&
                !signal.aborted
                ) {

                const id = ids[index++]

                if (!id) continue

                try {

                    const location = await getLocation(
                        id,
                        signal
                    )

                    if (destroyed || signal.aborted) {
                        return
                    }

                    locationCache[id] = location

                } catch {

                    if (destroyed || signal.aborted) {
                        return
                    }

                    locationLookupFailed = true
                }
            }
        }

        await Promise.all(
            Array.from(
                {
                    length: Math.min(
                        LOCATION_LOOKUP_CONCURRENCY,
                        ids.length
                    )
                },
                () => worker()
            )
        )
    }

    // ========================================================
    // Paginated shipment retrieval
    // ========================================================

    async function loadPage(
        requestedOffset: number,
        additionalRecords: Shipment[] = []
    ): Promise<void> {

        if (destroyed) return

        pageRequest?.abort()

        const controller = new AbortController()

        pageRequest = controller

        loading = true
        error = null
        locationLookupFailed = false

        try {

            const result = await getShipments({

                status: planningMode
                    ? 'PENDING'
                    : statusFilter === 'ALL'
                        ? undefined
                        : statusFilter,

                reference: referenceFilter || undefined,

                limit: PAGE_SIZE + 1,

                offset: requestedOffset,

                signal: controller.signal
            })

            if (destroyed || controller.signal.aborted) {
                return
            }

            shipments = result.slice(0, PAGE_SIZE)

            hasNextPage = result.length > PAGE_SIZE

            offset = requestedOffset

            await resolveLocations(
                [...shipments, ...additionalRecords],
                controller.signal
            )

        } catch (failure) {

            if (destroyed || controller.signal.aborted) {
                return
            }

            error = failure instanceof Error
                ? failure.message
                : 'Unable to retrieve shipments.'

        } finally {

            if (!destroyed && pageRequest === controller) {

                loading = false
                pageRequest = null
            }
        }
    }

    function changeStatusFilter(event: Event): void {

        statusFilter =
            (event.currentTarget as HTMLSelectElement)
                .value as ShipmentStatus | 'ALL'

        selectedShipment = null

        void loadPage(0)
    }

    function searchByReference(
        event: SubmitEvent
    ): void {

        event.preventDefault()

        if (loading || pendingCancellation) return

        referenceFilter = referenceInput.trim()
        selectedShipment = null

        void loadPage(0)
    }

    function clearReferenceSearch(): void {

        if (loading || pendingCancellation) return

        referenceInput = ''
        referenceFilter = ''
        selectedShipment = null

        void loadPage(0)
    }

    function refreshPage(): void {

        locationCache = {}

        selectedShipment = null

        void loadPage(offset)
    }

    // ========================================================
    // Shipment details
    // ========================================================

    async function loadCargoNames(): Promise<void> {

        if (cargoNamesLoaded || loadingCargoNames) return

        loadingCargoNames = true
        cargoLookupError = null

        try {

            const cargo = await getCargo()

            if (destroyed) return

            cargoNames = Object.fromEntries(
                cargo.map(item => [
                    item.id,
                    item.name
                ])
            )

            cargoNamesLoaded = true

        } catch (failure) {

            if (destroyed) return

            cargoLookupError = failure instanceof Error
                ? failure.message
                : 'Unable to retrieve cargo names.'

        } finally {

            if (!destroyed) {
                loadingCargoNames = false
            }
        }
    }

    function rememberPlanningOverviewScroll(): void {

        planningOverviewScroll = []

        let element: Element | null =
            pageRoot ?? null

        while (element) {

            planningOverviewScroll.push({
                element,
                top: element.scrollTop,
                left: element.scrollLeft
            })

            element = element.parentElement
        }
    }

    async function openPlanningDetail(): Promise<void> {

        await tick()

        if (
            destroyed ||
            !planningMode ||
            !selectedShipment
        ) {
            return
        }

        pageRoot?.scrollIntoView({
            block: 'start',
            behavior: 'instant'
        })

        pageRoot
            ?.querySelector<HTMLButtonElement>(
                '[data-planning-back]'
            )
            ?.focus({ preventScroll: true })
    }

    async function closePlanningShipment(): Promise<void> {

        const shipmentId = selectedShipment?.id

        selectedShipment = null

        const scrollPositions = planningOverviewScroll

        planningOverviewScroll = []

        await tick()

        if (destroyed || selectedShipment) return

        if (shipmentId) {

            document.getElementById(
                `plan-shipment-${shipmentId}`
            )?.focus({ preventScroll: true })
        }

        for (const position of scrollPositions) {

            if (position.element.isConnected) {

                position.element.scrollTop = position.top
                position.element.scrollLeft = position.left
            }
        }
    }

    function viewShipment(shipment: Shipment): void {

        if (planningMode) {

            rememberPlanningOverviewScroll()
        }

        selectedShipment = shipment

        if (planningMode) {

            void openPlanningDetail()
        }

        pendingCancellation = null
        cancellationError = null
        cancellationConflict = false

        void loadCargoNames()
    }

    // ========================================================
    // Shipment registration and modification
    // ========================================================

    function openCommercialRegistration(
        mode: 'DOCUMENT' | 'MANUAL'
    ): void {

        if (
            !canManageCommercial ||
            showForm ||
            pendingCancellation
        ) {

            return
        }

        selectedShipment = null

        editingShipment = null

        notice = null

        commercialRegistration = mode
    }

    function closeCommercialRegistration(): void {

        commercialRegistration = null
    }

    function commercialShipmentSaved(
        result: ShipmentCommercialAgreement
    ): void {

        if (destroyed || !canManageCommercial) {

            return
        }

        const saved = result.shipmentSnapshot.shipment

        closeCommercialRegistration()

        notice =
            `Shipment ${saved.reference} and commercial agreement registered.`

        statusFilter = 'PENDING'

        referenceInput = saved.reference

        referenceFilter = saved.reference

        viewShipment(saved)

        void loadPage(0, [saved])
    }

    function openRegistration(): void {

        if (!canManage) return

        editingShipment = null
        selectedShipment = null
        notice = null

        formVersion++
        showForm = true
    }

    function openModification(shipment: Shipment): void {

        if (!canManage || shipment.status !== 'PENDING') {
            return
        }

        editingShipment = shipment
        selectedShipment = null
        notice = null

        formVersion++
        showForm = true
    }

    function closeForm(): void {

        showForm = false
        editingShipment = null
    }

    async function saveShipment(
        demand: ShipmentDemandData
    ): Promise<void> {

        if (!canManage) {

            throw new Error(
                'Shipment management permission is required.'
            )
        }

        const original = editingShipment

        let saved: Shipment

        if (original) {

            validateRevision(original.demandRevision)

            saved = await modifyShipment(
                original.id,
                {
                    expectedDemandRevision:
                    original.demandRevision,

                    demand
                }
            )

        } else {

            saved = await registerShipment(demand)
        }

        if (destroyed) return

        notice = original
            ? `Shipment ${saved.reference} updated.`
            : `Shipment ${saved.reference} registered.`

        closeForm()

        statusFilter = 'PENDING'

        referenceInput = saved.reference
        referenceFilter = saved.reference

        viewShipment(saved)

        await loadPage(0, [saved])
    }

    async function reloadEditingShipment(): Promise<void> {

        if (!editingShipment) return

        const current = await getShipment(
            editingShipment.id
        )

        if (destroyed) return

        if (current.status !== 'PENDING') {

            closeForm()

            notice =
                `Shipment ${current.reference} is no longer pending.`

            await loadPage(offset)

            if (!destroyed) {
                viewShipment(current)
            }

            return
        }

        editingShipment = current

        // Recreate the form using the new authoritative snapshot.

        formVersion++
    }

    // ========================================================
    // Shipment cancellation
    // ========================================================

    function requestCancellation(
        shipment: Shipment
    ): void {

        if (!canManage || shipment.status !== 'PENDING') {
            return
        }

        pendingCancellation = shipment

        cancellationError = null
        cancellationConflict = false
    }

    function dismissCancellation(): void {

        if (cancelling) return

        pendingCancellation = null
        cancellationError = null
        cancellationConflict = false
    }

    async function confirmCancellation(): Promise<void> {

        if (
            !canManage ||
            !pendingCancellation ||
            cancelling ||
            cancellationConflict
        ) {

            return
        }

        const snapshot = pendingCancellation

        cancelling = true
        cancellationError = null

        try {

            validateRevision(snapshot.demandRevision)

            const cancelled = await cancelShipment(
                snapshot.id,
                {
                    expectedDemandRevision:
                    snapshot.demandRevision
                }
            )

            if (destroyed) return

            pendingCancellation = null

            notice =
                `Shipment ${cancelled.reference} cancelled.`

            selectedShipment = cancelled

            await loadPage(offset)

        } catch (failure) {

            if (destroyed) return

            if (
                failure instanceof ApiError &&
                (
                    failure.code === 'SHIPMENT_DEMAND_REVISION_CHANGED' ||
                    failure.code === 'SHIPMENT_LIFECYCLE_CONFLICT'
                )
            ) {

                cancellationConflict = true

                cancellationError =
                    'The shipment has changed. Reload its current ' +
                    'state before requesting cancellation again.'

            } else {

                cancellationError = failure instanceof Error
                    ? failure.message
                    : 'Unable to cancel shipment.'
            }

        } finally {

            if (!destroyed) {
                cancelling = false
            }
        }
    }

    async function reloadCancellationShipment(): Promise<void> {

        if (!pendingCancellation || cancelling) return

        cancelling = true

        try {

            const current = await getShipment(
                pendingCancellation.id
            )

            if (destroyed) return

            pendingCancellation = null
            cancellationError = null
            cancellationConflict = false

            await loadPage(offset)

            if (!destroyed) {
                viewShipment(current)
            }

        } catch (failure) {

            if (destroyed) return

            cancellationError = failure instanceof Error
                ? failure.message
                : 'Unable to reload shipment.'

        } finally {

            if (!destroyed) {
                cancelling = false
            }
        }
    }

    onMount(() => {

        void loadPage(0)

        return () => {

            destroyed = true

            pageRequest?.abort()
        }
    })
</script>

<div bind:this={pageRoot} class="space-y-6">

    {#if !planningMode || !selectedShipment}

    <div class="flex flex-wrap items-center justify-between gap-4">

        <div>

            <h3 class="text-lg font-semibold text-white">
                {planningMode
                    ? 'Shipment planning'
                    : 'Shipment management'}
            </h3>

            <p class="mt-1 text-sm text-content-secondary">
                {planningMode
                    ? 'Select a pending shipment to evaluate transportation opportunities.'
                    : 'Register and manage transportation demand.'}
            </p>

        </div>

        {#if canManage && !showForm && !pendingCancellation && !commercialRegistration}

            <div class="flex flex-wrap items-center gap-2">

                {#if canManageCommercial}

                    <button
                        type="button"
                        onclick={() => openCommercialRegistration('DOCUMENT')}
                        class="rounded-lg border border-border-default
                               px-4 py-2.5 text-sm font-medium text-white
                               hover:bg-surface-hover"
                    >
                        Import freight document
                    </button>

                    <button
                        type="button"
                        onclick={() => openCommercialRegistration('MANUAL')}
                        class="rounded-lg border border-border-default
                               px-4 py-2.5 text-sm font-medium text-white
                               hover:bg-surface-hover"
                    >
                        Register commercial shipment
                    </button>

                {/if}

                <button
                    type="button"
                    onclick={openRegistration}
                    class="rounded-lg bg-action-primary px-4 py-2.5
                           text-sm font-medium text-action-text
                           hover:bg-action-accent"
                >
                    + Register shipment
                </button>

            </div>

        {/if}

    </div>

    {/if}

    {#if notice}

        <p
                role="status"
                class="rounded-lg border border-emerald-500/30
                   bg-emerald-500/10 p-3 text-sm text-emerald-400"
        >
            {notice}
        </p>

    {/if}

    {#if commercialRegistration && canManageCommercial}

        {#key commercialRegistration}

            <CommercialShipmentRegistration
                mode={commercialRegistration}
                onSaved={commercialShipmentSaved}
                onCancel={closeCommercialRegistration}
            />

        {/key}

    {:else if showForm && canManage}

        {#key formVersion}

            <ShipmentDemandForm
                    shipment={editingShipment}
                    onSubmit={saveShipment}
                    onCancel={closeForm}
                    onReload={reloadEditingShipment}
            />

        {/key}

    {:else}

        <!-- Selected shipment details -->

        {#if selectedShipment}

            {#if planningMode}

                <button
                    type="button"
                    data-planning-back
                    onclick={closePlanningShipment}
                    class="inline-flex items-center gap-2
                           rounded-lg border border-border-default
                           px-4 py-2 text-sm text-content-secondary
                           hover:bg-surface-hover hover:text-white"
                >
                    <span aria-hidden="true">←</span>
                    Back to Transportation Planning
                </button>

            {/if}

            <section class="space-y-5 rounded-xl
                            border border-border-default
                            bg-surface-panel p-6">

                <div class="flex flex-wrap items-center
                            justify-between gap-3">

                    <div>

                        <h4 class="text-lg font-semibold text-white">
                            {selectedShipment.reference}
                        </h4>

                        <span
                                class={`mt-2 inline-block rounded-md
                                    px-2 py-1 text-xs font-medium
                                    ${statusClass(selectedShipment.status)}`}
                        >

                            {selectedShipment.status === 'PENDING'
                                ? 'Pending'
                                : 'Cancelled'}

                        </span>

                    </div>

                    {#if !planningMode}

                    <button
                            type="button"
                            disabled={cancelling || pendingCancellation !== null}
                            onclick={() => selectedShipment = null}
                            class="rounded-lg border border-border-default
                               px-3 py-2 text-sm text-content-secondary
                               hover:bg-surface-hover disabled:opacity-40"
                    >
                        Close details
                    </button>

                    {/if}

                </div>

                <dl class="grid gap-4 md:grid-cols-2 xl:grid-cols-3">

                    <div>
                        <dt class="text-xs text-content-secondary">
                            Origin
                        </dt>
                        <dd class="mt-1 text-sm text-white">
                            {locationName(selectedShipment.originLocationId)}
                        </dd>
                    </div>

                    <div>
                        <dt class="text-xs text-content-secondary">
                            Destination
                        </dt>
                        <dd class="mt-1 text-sm text-white">
                            {locationName(selectedShipment.destinationLocationId)}
                        </dd>
                    </div>

                    <div>
                        <dt class="text-xs text-content-secondary">
                            Demand revision
                        </dt>
                        <dd class="mt-1 text-sm text-white">
                            {selectedShipment.demandRevision}
                        </dd>
                    </div>

                    <div>
                        <dt class="text-xs text-content-secondary">
                            Available for pickup
                        </dt>
                        <dd class="mt-1 text-sm text-white">
                            {formatDate(selectedShipment.availableForPickupAt)}
                        </dd>
                    </div>

                    <div>
                        <dt class="text-xs text-content-secondary">
                            Delivery window start
                        </dt>
                        <dd class="mt-1 text-sm text-white">
                            {formatDate(selectedShipment.deliveryWindowStart)}
                        </dd>
                    </div>

                    <div>
                        <dt class="text-xs text-content-secondary">
                            Delivery window end
                        </dt>
                        <dd class="mt-1 text-sm text-white">
                            {formatDate(selectedShipment.deliveryWindowEnd)}
                        </dd>
                    </div>

                </dl>

                <div class="space-y-3">

                    <h5 class="font-medium text-white">
                        Cargo composition
                    </h5>

                    {#if loadingCargoNames}

                        <p role="status" class="text-sm text-content-secondary">
                            Resolving cargo names...
                        </p>

                    {:else if cargoLookupError}

                        <p role="alert" class="text-sm text-red-400">
                            {cargoLookupError}
                        </p>

                        <button
                                type="button"
                                onclick={loadCargoNames}
                                class="text-sm text-action-accent"
                        >
                            Retry cargo lookup
                        </button>

                    {/if}

                    {#if selectedShipment.cargo.length === 0}

                        <p class="text-sm text-content-secondary">
                            No cargo recorded.
                        </p>

                    {:else}

                        <div class="divide-y divide-slate-800
                                    rounded-lg border border-border-default">

                            {#each selectedShipment.cargo as line (line.id)}

                                <div class="flex items-center
                                            justify-between gap-4 p-3 text-sm">

                                    <span class="text-content-secondary">
                                        {cargoName(line.cargoId)}
                                    </span>

                                    <span class="font-medium text-white">
                                        {line.quantity.toLocaleString()}
                                    </span>

                                </div>

                            {/each}

                        </div>

                    {/if}

                </div>

                {#if canReadCommercial}

                    {#key `${selectedShipment.id}:${selectedShipment.demandRevision}`}

                        <ShipmentCommercialDetails
                            shipment={selectedShipment}
                            canManage={canManageCommercial}
                        />

                    {/key}

                {/if}

                {#if canManage && selectedShipment.status === 'PENDING' && !pendingCancellation}

                    <div class="flex flex-wrap justify-end gap-3
                                border-t border-border-default pt-4">

                        <button
                                type="button"
                                onclick={() => {
                                if (selectedShipment) {
                                    requestCancellation(selectedShipment)
                                }
                            }}
                                class="rounded-lg border border-red-500/30
                                   px-4 py-2 text-sm text-red-400
                                   hover:bg-red-500/10"
                        >
                            Cancel shipment
                        </button>

                        <button
                                type="button"
                                onclick={() => {
                                if (selectedShipment) {
                                    openModification(selectedShipment)
                                }
                            }}
                                class="rounded-lg bg-action-primary
                                   px-4 py-2 text-sm font-medium
                                   text-action-text hover:bg-action-accent"
                        >
                            Modify shipment
                        </button>

                    </div>

                {/if}

                {#if pendingCancellation && canManage}

                    <div class="space-y-4 rounded-lg
                                border border-red-500/30
                                bg-red-500/5 p-4">

                        <h5 class="font-medium text-white">
                            Cancel shipment {pendingCancellation.reference}?
                        </h5>

                        <p class="text-sm text-content-secondary">
                            Cancellation removes the shipment from active
                            transportation demand while retaining its historical record.
                        </p>

                        {#if cancellationError}

                            <p role="alert" class="text-sm text-red-400">
                                {cancellationError}
                            </p>

                        {/if}

                        <div class="flex flex-wrap justify-end gap-3">

                            <button
                                    type="button"
                                    disabled={cancelling}
                                    onclick={dismissCancellation}
                                    class="rounded-lg border border-border-default
                                       px-4 py-2 text-sm
                                       text-content-secondary disabled:opacity-40"
                            >
                                Keep shipment
                            </button>

                            {#if cancellationConflict}

                                <button
                                        type="button"
                                        disabled={cancelling}
                                        onclick={reloadCancellationShipment}
                                        class="rounded-lg border border-border-default
                                           px-4 py-2 text-sm text-white
                                           hover:bg-surface-hover disabled:opacity-40"
                                >
                                    Reload shipment
                                </button>

                            {:else}

                                <button
                                        type="button"
                                        disabled={cancelling}
                                        onclick={confirmCancellation}
                                        class="rounded-lg bg-red-700 px-4 py-2
                                           text-sm font-medium text-white
                                           hover:bg-red-600 disabled:opacity-40"
                                >
                                    {cancelling
                                        ? 'Cancelling...'
                                        : 'Confirm cancellation'}
                                </button>

                            {/if}

                        </div>

                    </div>

                {/if}

            </section>

            {#if planningMode && selectedShipment.status === 'PENDING' && !pendingCancellation}

                {#key `${selectedShipment.id}:${selectedShipment.demandRevision}`}

                    <ShipmentGeographicDiscovery
                        shipmentId={selectedShipment.id}
                        shipmentReference={selectedShipment.reference}
                        availableForPickupAt={selectedShipment.availableForPickupAt}
                        deliveryWindowStart={selectedShipment.deliveryWindowStart}
                        deliveryWindowEnd={selectedShipment.deliveryWindowEnd}
                    />

                {/key}

            {/if}

        {/if}

        <!-- Shipment directory -->

        {#if !planningMode || !selectedShipment}

        <div class="overflow-hidden rounded-xl
                    border border-border-default bg-surface-panel">

            <div class="flex flex-wrap items-center justify-between
                        gap-3 border-b border-border-default p-5">

                <h4 class="font-semibold text-white">
                    {planningMode
                        ? 'Pending shipments'
                        : 'Shipment directory'}
                </h4>

                <div class="flex flex-wrap items-center gap-3">

                    <form
                        class="flex flex-wrap items-center gap-2"
                        onsubmit={searchByReference}
                    >

                        <input
                            type="search"
                            aria-label="Search shipment reference"
                            placeholder="Shipment reference"
                            maxlength={100}
                            bind:value={referenceInput}
                            disabled={loading || pendingCancellation !== null}
                            class="w-48 rounded-lg border border-border-default
                                   bg-surface-base px-3 py-2 text-sm
                                   text-white disabled:opacity-40"
                        />

                        <button
                            type="submit"
                            disabled={loading || pendingCancellation !== null}
                            class="rounded-lg bg-action-primary px-3 py-2
                                   text-sm font-medium text-action-text
                                   hover:bg-action-accent disabled:opacity-40"
                        >
                            Search
                        </button>

                        {#if referenceInput || referenceFilter}

                            <button
                                type="button"
                                onclick={clearReferenceSearch}
                                disabled={loading || pendingCancellation !== null}
                                class="rounded-lg border border-border-default
                                       px-3 py-2 text-sm text-content-secondary
                                       hover:bg-surface-hover disabled:opacity-40"
                            >
                                Clear
                            </button>

                        {/if}

                    </form>

                    {#if !planningMode}

                    <label class="flex items-center gap-2
                                  text-sm text-content-secondary">

                        Status

                        <select
                                value={statusFilter}
                                onchange={changeStatusFilter}
                                disabled={loading || pendingCancellation !== null}
                                class="rounded-lg border border-border-default
                                   bg-surface-base px-3 py-2
                                   text-sm text-white disabled:opacity-40"
                        >
                            <option value="ALL">All shipments</option>
                            <option value="PENDING">Pending</option>
                            <option value="CANCELLED">Cancelled</option>
                        </select>

                    </label>

                    {/if}

                    <button
                            type="button"
                            onclick={refreshPage}
                            disabled={loading || pendingCancellation !== null}
                            class="rounded-lg bg-surface-elevated px-3 py-2
                               text-sm text-content-secondary
                               hover:bg-surface-hover disabled:opacity-40"
                    >
                        Refresh
                    </button>

                </div>

            </div>

            {#if loading}

                <p role="status" class="p-8 text-center text-content-secondary">
                    Loading shipments...
                </p>

            {:else if error}

                <div class="p-8 text-center">

                    <p role="alert" class="text-sm text-red-400">
                        {error}
                    </p>

                    <button
                            type="button"
                            onclick={refreshPage}
                            disabled={pendingCancellation !== null}
                            class="mt-4 rounded-lg bg-surface-elevated
                               px-4 py-2 text-sm text-white
                               hover:bg-surface-hover disabled:opacity-40"
                    >
                        Retry
                    </button>

                </div>

            {:else if shipments.length === 0}

                <p class="p-8 text-center text-content-secondary">
                    No shipments match the selected filter.
                </p>

            {:else}

                {#if locationLookupFailed}

                    <p role="status" class="p-4 text-sm text-amber-400">
                        Some location names could not be retrieved.
                        Their identifiers are displayed instead.
                    </p>

                {/if}

                <div class="overflow-x-auto">

                    <table class="w-full text-left text-sm">

                        <thead class="bg-surface-elevated/50
                                      text-xs uppercase text-content-secondary">

                        <tr>

                            <th scope="col" class="px-5 py-4 font-medium">
                                Reference
                            </th>

                            <th scope="col" class="px-5 py-4 font-medium">
                                Origin / Destination
                            </th>

                            <th scope="col" class="px-5 py-4 font-medium">
                                Delivery deadline
                            </th>

                            <th scope="col" class="px-5 py-4 font-medium">
                                Cargo quantity
                            </th>

                            <th scope="col" class="px-5 py-4 font-medium">
                                Status
                            </th>

                            <th scope="col" class="px-5 py-4 font-medium">
                                Details
                            </th>

                        </tr>

                        </thead>

                        <tbody class="divide-y divide-slate-800">

                        {#each shipments as shipment (shipment.id)}

                            <tr class="hover:bg-surface-elevated/30">

                                <td class="px-5 py-4 font-medium text-white">
                                    {shipment.reference}
                                </td>

                                <td class="px-5 py-4">

                                    <div class="text-white">
                                        {locationName(shipment.originLocationId)}
                                    </div>

                                    <div class="mt-1 text-xs text-content-secondary">
                                        To {locationName(shipment.destinationLocationId)}
                                    </div>

                                </td>

                                <td class="px-5 py-4 text-content-secondary">
                                    {formatDate(shipment.deliveryWindowEnd)}
                                </td>

                                <td class="px-5 py-4 text-content-secondary">

                                    <div>
                                        {totalQuantity(shipment).toLocaleString()}
                                    </div>

                                    <div class="mt-1 text-xs">
                                        {shipment.cargo.length} {shipment.cargo.length === 1 ? 'cargo type' : 'cargo types'}
                                    </div>

                                </td>

                                <td class="px-5 py-4">

                                        <span
                                                class={`rounded-md px-2 py-1
                                                    text-xs font-medium
                                                    ${statusClass(shipment.status)}`}
                                        >

                                            {shipment.status === 'PENDING'
                                                ? 'Pending'
                                                : 'Cancelled'}

                                        </span>

                                </td>

                                <td class="px-5 py-4">

                                    <button
                                            type="button"
                                            disabled={pendingCancellation !== null}
                                            id={planningMode
                                                ? `plan-shipment-${shipment.id}`
                                                : undefined}
                                            onclick={() => viewShipment(shipment)}
                                            class="rounded-lg border border-border-default
                                                   px-3 py-1.5 text-sm text-white
                                                   hover:bg-surface-hover disabled:opacity-40"
                                    >
                                        {planningMode ? 'Plan' : 'View'}
                                    </button>

                                </td>

                            </tr>

                        {/each}

                        </tbody>

                    </table>

                </div>

            {/if}

            {#if !loading && !error}

                <div class="flex flex-wrap items-center justify-between
                            gap-3 border-t border-border-default p-4">

                    <span class="text-sm text-content-secondary">

                        {shipments.length > 0
                            ? `Showing ${offset + 1}–${offset + shipments.length}`
                            : 'No shipments on this page'}

                    </span>

                    <div class="flex gap-2">

                        <button
                                type="button"
                                disabled={offset === 0 || pendingCancellation !== null}
                                onclick={() => {
                                selectedShipment = null
                                void loadPage(Math.max(0, offset - PAGE_SIZE))
                            }}
                                class="rounded-lg border border-border-default
                                   px-3 py-2 text-sm text-content-secondary
                                   hover:bg-surface-hover disabled:opacity-40"
                        >
                            Previous
                        </button>

                        <button
                                type="button"
                                disabled={!hasNextPage || pendingCancellation !== null}
                                onclick={() => {
                                selectedShipment = null
                                void loadPage(offset + PAGE_SIZE)
                            }}
                                class="rounded-lg border border-border-default
                                   px-3 py-2 text-sm text-content-secondary
                                   hover:bg-surface-hover disabled:opacity-40"
                        >
                            Next
                        </button>

                    </div>

                </div>

            {/if}

        </div>

        {/if}

    {/if}

</div>