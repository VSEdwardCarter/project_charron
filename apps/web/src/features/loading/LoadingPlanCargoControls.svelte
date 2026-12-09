
<script lang="ts">
    import { onMount } from 'svelte'

    import { getCargo } from '../../lib/api/cargo'

    import {
        addLoadingPlanCargo,
        getLoadingPlanCargo,
        updateLoadingPlanCargoQuantity,
        removeLoadingPlanCargo,
        type LoadingPlanCargo
    } from '../../lib/api/loadingPlanCargo'

    import {
        isOperationalContention,
        isExecutionOutcomeUncertain,
        getOperationalErrorMessage
    } from '../../lib/api/apiError'

    interface Props {
        planId: string
    }

    let { planId }: Props = $props()

    let catalog: Awaited<ReturnType<typeof getCargo>> = $state([])
    let cargoLines: LoadingPlanCargo[] = $state([])

    let selectedCargoId = $state('')
    let quantity = $state(1)

    let loading = $state(true)
    let working = $state(false)
    let recoveryRequired = $state(false)
    let error: string | null = $state(null)
    let message: string | null = $state(null)

    let editedQuantities: Record<string, number> = $state({})

    const assignedCargoIds = $derived(
        new Set(cargoLines.map((line) => line.cargoId))
    )

    const availableCargo = $derived(
        catalog.filter((item) => !assignedCargoIds.has(item.id))
    )

    function cargoName(cargoId: string): string {
        return catalog.find((item) => item.id === cargoId)?.name
            ?? cargoId
    }

    async function loadData(): Promise<void> {

        loading = true
        recoveryRequired = true
        error = null

        try {

            const [catalogItems, lines] = await Promise.all([
                getCargo(),
                getLoadingPlanCargo(planId)
            ])

            if (!Array.isArray(catalogItems)) {

                throw new Error(
                    'Unexpected cargo catalog response'
                )
            }

            catalog = catalogItems
            cargoLines = lines

            editedQuantities = Object.fromEntries(
                lines.map((line) => [line.id, line.quantity])
            )

            if (!availableCargo.some(
                item => item.id === selectedCargoId
            )) {

                selectedCargoId = ''
                quantity = 1
            }

            recoveryRequired = false

        } catch (err) {

            error = getOperationalErrorMessage(
                err,
                'Unable to load cargo'
            )

        } finally {

            loading = false
        }
    }

    function handleMutationFailure(
        failure: unknown,
        fallbackMessage: string
    ): void {

        if (isOperationalContention(failure)) {

            recoveryRequired = true

            error = getOperationalErrorMessage(
                failure,
                fallbackMessage
            )

        } else if (isExecutionOutcomeUncertain(failure)) {

            recoveryRequired = true

            error =
                'The cargo operation outcome could not be confirmed. ' +
                'Refresh and review the current cargo assignments ' +
                'before attempting another change.'

        } else {

            error = getOperationalErrorMessage(
                failure,
                fallbackMessage
            )
        }
    }

    async function addCargo(): Promise<void> {

        if (working || loading || recoveryRequired) return

        if (
            !selectedCargoId ||
            !Number.isInteger(quantity) ||
            quantity <= 0
        ) {

            error =
                'Select cargo and enter a positive whole-number quantity.'

            return
        }

        working = true
        error = null
        message = null

        try {

            const added = await addLoadingPlanCargo(planId, {
                cargoId: selectedCargoId,
                quantity
            })

            cargoLines = [...cargoLines, added]
            editedQuantities[added.id] = added.quantity

            selectedCargoId = ''
            quantity = 1

            message = 'Cargo added to the loading plan.'

        } catch (err) {

            handleMutationFailure(
                err,
                'Unable to add cargo'
            )

        } finally {

            working = false
        }
    }

    async function updateQuantity(
        line: LoadingPlanCargo
    ): Promise<void> {

        if (working || loading || recoveryRequired) return

        const newQuantity = editedQuantities[line.id]

        if (
            !Number.isInteger(newQuantity) ||
            newQuantity <= 0
        ) {

            error = 'Quantity must be a positive whole number.'

            return
        }

        working = true
        error = null
        message = null

        try {

            const updated = await updateLoadingPlanCargoQuantity(
                planId,
                line.id,
                newQuantity
            )

            cargoLines = cargoLines.map(
                item => item.id === line.id ? updated : item
            )

            editedQuantities[updated.id] = updated.quantity

            message = 'Cargo quantity updated.'

        } catch (err) {

            handleMutationFailure(
                err,
                'Unable to update cargo quantity'
            )

        } finally {

            working = false
        }
    }

    async function removeCargo(
        line: LoadingPlanCargo
    ): Promise<void> {

        if (working || loading || recoveryRequired) return

        working = true
        error = null
        message = null

        try {

            await removeLoadingPlanCargo(planId, line.id)

            cargoLines = cargoLines.filter(
                item => item.id !== line.id
            )

            delete editedQuantities[line.id]

            message = 'Cargo removed from the loading plan.'

        } catch (err) {

            handleMutationFailure(
                err,
                'Unable to remove cargo'
            )

        } finally {

            working = false
        }
    }

    onMount(() => {
        void loadData()
    })
</script>

<section class="space-y-4 rounded-lg border p-4">
    <div>
        <h3 class="text-lg font-semibold">Planned Cargo</h3>
        <p class="text-sm opacity-70">
            Assign cargo from the catalog to this loading plan.
            These assignments do not confirm physical loading.
        </p>
    </div>

    {#if loading}
        <p class="text-sm">Loading cargo...</p>
    {:else}
        <div class="flex flex-wrap items-end gap-3">
            <label class="flex min-w-64 flex-1 flex-col gap-1 text-sm">
                Cargo

                <select
                        bind:value={selectedCargoId}
                        disabled={working || recoveryRequired}
                        class="rounded-md border border-slate-600 bg-surface-panel p-2 text-white"
                        style="color-scheme: dark;"
                >
                    <option value="" class="bg-surface-panel text-white">
                        Select cargo
                    </option>

                    {#each availableCargo as item (item.id)}
                        <option
                                value={item.id}
                                class="bg-surface-panel text-white"
                        >
                            {item.name}{item.reference ? ` (${item.reference})` : ''}
                        </option>
                    {/each}
                </select>

            </label>

            <label class="flex w-28 flex-col gap-1 text-sm">
                Quantity
                <input
                        type="number"
                        min="1"
                        step="1"
                        bind:value={quantity}
                        disabled={working || recoveryRequired}
                        class="rounded-md border p-2"
                />
            </label>

            <button
                    type="button"
                    onclick={addCargo}
                    disabled={working || recoveryRequired || !selectedCargoId}
                    class="rounded-md border px-4 py-2 font-medium disabled:opacity-50"
            >
                {working ? 'Working...' : 'Add Cargo'}
            </button>
        </div>

        {#if cargoLines.length === 0}
            <p class="text-sm opacity-70">
                No cargo assigned to this loading plan.
            </p>
        {:else}
            <div class="overflow-x-auto">
                <table class="w-full text-left text-sm">
                    <thead>
                    <tr class="border-b">
                        <th class="p-2">Cargo</th>
                        <th class="p-2">Quantity</th>
                        <th class="p-2">Actions</th>
                    </tr>
                    </thead>
                    <tbody>
                    {#each cargoLines as line (line.id)}
                        <tr class="border-b">
                            <td class="p-2">{cargoName(line.cargoId)}</td>
                            <td class="p-2">
                                <input
                                        type="number"
                                        min="1"
                                        step="1"
                                        bind:value={editedQuantities[line.id]}
                                        disabled={working || recoveryRequired}
                                        class="w-24 rounded-md border p-2"
                                        aria-label={`Quantity for ${cargoName(line.cargoId)}`}
                                />
                            </td>
                            <td class="p-2">
                                <div class="flex flex-wrap gap-2">
                                    <button
                                            type="button"
                                            onclick={() => updateQuantity(line)}
                                            disabled={
                                                working ||
                                                recoveryRequired ||
                                                editedQuantities[line.id] === line.quantity
                                            }
                                            class="rounded-md border px-3 py-1 disabled:opacity-50"
                                    >
                                        Update
                                    </button>

                                    <button
                                            type="button"
                                            onclick={() => removeCargo(line)}
                                            disabled={working || recoveryRequired}
                                            class="rounded-md border px-3 py-1 disabled:opacity-50"
                                    >
                                        Remove
                                    </button>
                                </div>
                            </td>
                        </tr>
                    {/each}
                    </tbody>
                </table>
            </div>
        {/if}
    {/if}

    {#if message}
        <p class="text-sm text-status-success" role="status">
            {message}
        </p>
    {/if}

    {#if error}
        <p class="text-sm text-red-600" role="alert">
            {error}
        </p>
        <button
                type="button"
                onclick={loadData}
                disabled={working || loading}
                class="rounded-md border px-3 py-1 text-sm"
        >
            Refresh Cargo Assignments
        </button>
    {/if}
</section>
