<script lang="ts">
    import { onMount, untrack } from 'svelte'

    import {
        getCargo,
        type Cargo
    } from '../../lib/api/cargo'

    import { ApiError } from '../../lib/api/apiError'

    import type {
        Shipment,
        ShipmentDemandData
    } from '../../lib/api/shipments'

    import LocationSelector from './LocationSelector.svelte'

    interface Props {
        shipment?: Shipment | null

        initialReference?: string

        submitLabel?: string

        onSubmit: (
            data: ShipmentDemandData
        ) => Promise<void>

        onCancel: () => void

        onReload?: () => Promise<void>
    }

    interface DraftCargoLine {
        key: number
        cargoId: string
        quantity: number | undefined
    }

    let {
        shipment = null,
        initialReference = '',
        submitLabel = 'Register shipment',
        onSubmit,
        onCancel,
        onReload
    }: Props = $props()

    // Capture the original editing snapshot.
    // The parent recreates the form when that snapshot changes.

    const initial = untrack(() => shipment)

    const inputClass =
        'mt-1 w-full rounded-lg border border-border-default ' +
        'bg-surface-base px-3 py-2.5 text-sm text-white ' +
        'focus:border-action-accent focus:outline-none'

    const timeZone =
        Intl.DateTimeFormat().resolvedOptions().timeZone

    let reference = $state(
        initial?.reference ?? untrack(() => initialReference)
    )

    let originLocationId =
        $state(initial?.originLocationId ?? '')

    let destinationLocationId =
        $state(initial?.destinationLocationId ?? '')

    let availableForPickupAt = $state(
        toLocalInput(initial?.availableForPickupAt)
    )

    let deliveryWindowStart = $state(
        toLocalInput(initial?.deliveryWindowStart)
    )

    let deliveryWindowEnd = $state(
        toLocalInput(initial?.deliveryWindowEnd)
    )

    let nextLineKey = 0

    let cargoLines = $state<DraftCargoLine[]>(
        initial?.cargo.length
            ? initial.cargo.map(line => ({
                key: nextLineKey++,
                cargoId: line.cargoId,
                quantity: line.quantity
            }))
            : [
                {
                    key: nextLineKey++,
                    cargoId: '',
                    quantity: 1
                }
            ]
    )

    let cargoCatalog = $state<Cargo[]>([])
    let loadingCargo = $state(true)
    let cargoError = $state<string | null>(null)

    let saving = $state(false)
    let conflict = $state(false)
    let error = $state<string | null>(null)

    let destroyed = false

    // ========================================================
    // Date and time conversion
    // ========================================================

    function toLocalInput(
        value?: string
    ): string {

        if (!value) return ''

        const date = new Date(value)

        if (!Number.isFinite(date.getTime())) {
            return ''
        }

        const local = new Date(
            date.getTime() -
            date.getTimezoneOffset() * 60_000
        )

        return local.toISOString().slice(0, 19)
    }

    function normalizeLocalInput(
        value: string
    ): string {

        return value.length === 16
            ? `${value}:00`
            : value
    }

    function toInstant(
        value: string,
        original?: string
    ): string | null {

        if (!value) return null

        const normalized = normalizeLocalInput(value)

        // Preserve the exact original timestamp when unchanged,
        // including any precision beyond the input control.

        if (
            original &&
            normalized === toLocalInput(original)
        ) {

            return original
        }

        const date = new Date(value)

        if (!Number.isFinite(date.getTime())) {
            return null
        }

        // Reject local times normalized by the browser,
        // including nonexistent daylight-saving transition times.

        if (
            toLocalInput(date.toISOString()) !== normalized
        ) {

            return null
        }

        return date.toISOString()
    }

    // ========================================================
    // Cargo catalog
    // ========================================================

    async function loadCargoCatalog(): Promise<void> {

        loadingCargo = true
        cargoError = null

        try {

            const result = await getCargo()

            if (destroyed) return

            cargoCatalog = [...result].sort(
                (a, b) => a.name.localeCompare(b.name)
            )

        } catch (failure) {

            if (destroyed) return

            cargoError = failure instanceof Error
                ? failure.message
                : 'Unable to retrieve cargo definitions.'

        } finally {

            if (!destroyed) {
                loadingCargo = false
            }
        }
    }

    function formatCargo(item: Cargo): string {

        return item.reference
            ? `${item.name} (${item.reference})`
            : item.name
    }

    function availableCargo(
        line: DraftCargoLine
    ): Cargo[] {

        return cargoCatalog.filter(item =>

            item.id === line.cargoId ||

            !cargoLines.some(other =>
                other.key !== line.key &&
                other.cargoId === item.id
            )
        )
    }

    function addCargoLine(): void {

        cargoLines = [
            ...cargoLines,
            {
                key: nextLineKey++,
                cargoId: '',
                quantity: 1
            }
        ]
    }

    function removeCargoLine(key: number): void {

        if (cargoLines.length <= 1) return

        cargoLines = cargoLines.filter(
            line => line.key !== key
        )
    }

    // ========================================================
    // Shipment submission
    // ========================================================

    async function submit(
        event: SubmitEvent
    ): Promise<void> {

        event.preventDefault()

        if (
            saving ||
            conflict ||
            loadingCargo ||
            cargoError
        ) {

            return
        }

        error = null

        if (!reference.trim()) {

            error = 'Shipment reference is required.'
            return
        }

        if (reference.trim().length > 100) {

            error = 'Shipment reference must not exceed 100 characters.'
            return
        }

        if (!originLocationId || !destinationLocationId) {

            error = 'Select an origin and destination.'
            return
        }

        if (originLocationId === destinationLocationId) {

            error = 'Origin and destination must be different.'
            return
        }

        const pickup = toInstant(
            availableForPickupAt,
            initial?.availableForPickupAt
        )

        const windowStart = toInstant(
            deliveryWindowStart,
            initial?.deliveryWindowStart
        )

        const windowEnd = toInstant(
            deliveryWindowEnd,
            initial?.deliveryWindowEnd
        )

        if (!pickup || !windowStart || !windowEnd) {

            error = 'Valid pickup and delivery dates are required.'
            return
        }

        if (
            Date.parse(windowStart) >= Date.parse(windowEnd)
        ) {

            error =
                'Delivery window start must precede its end.'

            return
        }

        if (
            Date.parse(pickup) >= Date.parse(windowEnd)
        ) {

            error =
                'Pickup availability must precede the delivery deadline.'

            return
        }

        if (cargoLines.length === 0) {

            error =
                'A shipment must contain at least one cargo type.'

            return
        }

        const cargo: ShipmentDemandData['cargo'] = []

        const selectedCargo = new Set<string>()

        for (const line of cargoLines) {

            if (!line.cargoId) {

                error = 'Select cargo for every cargo line.'
                return
            }

            if (!cargoCatalog.some(item => item.id === line.cargoId)) {

                error =
                    'One or more selected cargo definitions are unavailable.'

                return
            }

            if (selectedCargo.has(line.cargoId)) {

                error =
                    'Each cargo type may appear only once in a shipment.'

                return
            }

            if (
                typeof line.quantity !== 'number' ||
                !Number.isInteger(line.quantity) ||
                line.quantity < 1 ||
                line.quantity > 2_147_483_647
            ) {

                error =
                    'Cargo quantities must be positive whole numbers ' +
                    'not exceeding 2,147,483,647.'

                return
            }

            selectedCargo.add(line.cargoId)

            cargo.push({
                cargoId: line.cargoId,
                quantity: line.quantity
            })
        }

        saving = true

        try {

            await onSubmit({
                reference: reference.trim(),
                originLocationId,
                destinationLocationId,
                availableForPickupAt: pickup,
                deliveryWindowStart: windowStart,
                deliveryWindowEnd: windowEnd,
                cargo
            })

        } catch (failure) {

            if (destroyed) return

            if (
                failure instanceof ApiError &&
                (
                    failure.code === 'SHIPMENT_DEMAND_REVISION_CHANGED' ||
                    failure.code === 'SHIPMENT_LIFECYCLE_CONFLICT'
                )
            ) {

                conflict = true

                error =
                    'This shipment has changed. Reload the current ' +
                    'shipment before submitting another modification.'

            } else {

                error = failure instanceof Error
                    ? failure.message
                    : 'Unable to save shipment.'
            }

        } finally {

            if (!destroyed) {
                saving = false
            }
        }
    }

    async function reload(): Promise<void> {

        if (!onReload || saving) return

        saving = true

        try {

            await onReload()

        } catch (failure) {

            if (destroyed) return

            error = failure instanceof Error
                ? failure.message
                : 'Unable to reload shipment.'

        } finally {

            if (!destroyed) {
                saving = false
            }
        }
    }

    onMount(() => {

        void loadCargoCatalog()

        return () => {
            destroyed = true
        }
    })
</script>

<div class="rounded-xl border border-border-default
            bg-surface-panel p-6">

    <h4 class="text-lg font-semibold text-white">

        {initial
            ? `Modify shipment ${initial.reference}`
            : 'Register shipment'}

    </h4>

    <form class="mt-6 space-y-6" onsubmit={submit}>

        <fieldset
                disabled={saving || conflict}
                class="space-y-6"
        >

            <label class="block text-sm text-content-secondary">

                Shipment reference

                <input
                        class={inputClass}
                        type="text"
                        bind:value={reference}
                        maxlength={100}
                        required
                        placeholder="SHP-001"
                />

            </label>

            <!-- Transportation locations -->

            <section class="space-y-4">

                <h5 class="font-medium text-white">
                    Origin and destination
                </h5>

                <div class="grid gap-4 lg:grid-cols-2">

                    <LocationSelector
                            label="Origin location"
                            bind:selectedId={originLocationId}
                            disabled={saving || conflict}
                    />

                    <LocationSelector
                            label="Destination location"
                            bind:selectedId={destinationLocationId}
                            disabled={saving || conflict}
                    />

                </div>

            </section>

            <!-- Shipment demand scheduling -->

            <section class="space-y-4">

                <div>

                    <h5 class="font-medium text-white">
                        Pickup and delivery
                    </h5>

                    <p class="mt-1 text-xs text-content-secondary">
                        Times are entered in {timeZone}.
                    </p>

                </div>

                <div class="grid gap-4 lg:grid-cols-3">

                    <label class="text-sm text-content-secondary">

                        Available for pickup

                        <input
                                class={inputClass}
                                type="datetime-local"
                                bind:value={availableForPickupAt}
                                step={1}
                                required
                        />

                    </label>

                    <label class="text-sm text-content-secondary">

                        Delivery window start

                        <input
                                class={inputClass}
                                type="datetime-local"
                                bind:value={deliveryWindowStart}
                                step={1}
                                required
                        />

                    </label>

                    <label class="text-sm text-content-secondary">

                        Delivery window end

                        <input
                                class={inputClass}
                                type="datetime-local"
                                bind:value={deliveryWindowEnd}
                                step={1}
                                required
                        />

                    </label>

                </div>

            </section>

            <!-- Shipment cargo composition -->

            <section class="space-y-4">

                <h5 class="font-medium text-white">
                    Shipment cargo
                </h5>

                {#if loadingCargo}

                    <p role="status" class="text-sm text-content-secondary">
                        Loading cargo catalog...
                    </p>

                {:else if cargoError}

                    <p role="alert" class="text-sm text-red-400">
                        {cargoError}
                    </p>

                    <button
                            type="button"
                            onclick={loadCargoCatalog}
                            class="rounded-lg border border-border-default
                               px-3 py-2 text-sm text-content-secondary
                               hover:bg-surface-hover"
                    >
                        Retry
                    </button>

                {:else if cargoCatalog.length === 0}

                    <p class="text-sm text-content-secondary">
                        Register cargo definitions before creating a shipment.
                    </p>

                {:else}

                    {#each cargoLines as line (line.key)}

                        <div class="grid items-end gap-3
                                    rounded-lg border border-border-default
                                    p-4 md:grid-cols-[1fr_8rem_auto]">

                            <label class="text-sm text-content-secondary">

                                Cargo definition

                                <select
                                        class={inputClass}
                                        bind:value={line.cargoId}
                                        required
                                >

                                    <option value="">
                                        Select cargo
                                    </option>

                                    {#if line.cargoId && !cargoCatalog.some(item => item.id === line.cargoId)}

                                        <option value={line.cargoId}>
                                            Unavailable cargo
                                        </option>

                                    {/if}

                                    {#each availableCargo(line) as item (item.id)}

                                        <option value={item.id}>
                                            {formatCargo(item)}
                                        </option>

                                    {/each}

                                </select>

                            </label>

                            <label class="text-sm text-content-secondary">

                                Quantity

                                <input
                                        class={inputClass}
                                        type="number"
                                        bind:value={line.quantity}
                                        min={1}
                                        max={2147483647}
                                        step={1}
                                        required
                                />

                            </label>

                            <button
                                    type="button"
                                    disabled={cargoLines.length === 1}
                                    onclick={() => removeCargoLine(line.key)}
                                    class="rounded-lg border border-border-default
                                       px-3 py-2.5 text-sm text-content-secondary
                                       hover:bg-surface-hover disabled:opacity-40"
                            >
                                Remove
                            </button>

                        </div>

                    {/each}

                    <button
                            type="button"
                            onclick={addCargoLine}
                            disabled={cargoLines.length >= cargoCatalog.length}
                            class="rounded-lg border border-border-default
                               px-4 py-2 text-sm text-content-secondary
                               hover:bg-surface-hover disabled:opacity-40"
                    >
                        + Add cargo line
                    </button>

                {/if}

            </section>

        </fieldset>

        {#if error}

            <div
                    role="alert"
                    class="space-y-3 rounded-lg border border-red-500/30
                       bg-red-500/10 p-4"
            >

                <p class="text-sm text-red-400">
                    {error}
                </p>

                {#if conflict && onReload}

                    <p class="text-xs text-content-secondary">
                        Reloading will discard unsaved form changes.
                    </p>

                    <button
                            type="button"
                            disabled={saving}
                            onclick={reload}
                            class="rounded-lg border border-border-default
                               px-4 py-2 text-sm text-white
                               hover:bg-surface-hover disabled:opacity-50"
                    >
                        Reload current shipment
                    </button>

                {/if}

            </div>

        {/if}

        <div class="flex flex-wrap justify-end gap-3
                    border-t border-border-default pt-5">

            <button
                    type="button"
                    disabled={saving}
                    onclick={onCancel}
                    class="rounded-lg border border-border-default
                       px-4 py-2.5 text-sm text-content-secondary
                       hover:bg-surface-hover disabled:opacity-50"
            >
                Cancel
            </button>

            <button
                    type="submit"
                    disabled={
                    saving ||
                    conflict ||
                    loadingCargo ||
                    cargoError !== null ||
                    cargoCatalog.length === 0
                }
                    class="rounded-lg bg-action-primary px-4 py-2.5
                       text-sm font-medium text-action-text
                       hover:bg-action-accent disabled:opacity-50"
            >

                {saving
                    ? 'Saving...'
                    : initial
                        ? 'Save changes'
                        : submitLabel}

            </button>

        </div>

    </form>

</div>