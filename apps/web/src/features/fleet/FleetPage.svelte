
<script lang="ts">
    import { onMount } from 'svelte'
    import { getEquipment, registerEquipment, type EquipmentRegistrationData } from '../../lib/api/equipment'
    import EquipmentDetails from './EquipmentDetails.svelte'
    import {
        categoryLabels,
        type Equipment, type EquipmentCategory,
    } from '../../lib/models/equipment'
    import EquipmentRegistrationForm from './EquipmentRegistrationForm.svelte'

    interface Props {
        categories?: readonly EquipmentCategory[]
    }

    let { categories }: Props = $props()

    let selectedEquipment: Equipment | null = $state(null)
    let showRegistrationForm = $state(false)
    let equipment: Equipment[] = $state([])

    let visibleEquipment = $derived(
        categories
            ? equipment.filter(item => categories.includes(item.category))
            : equipment
    )

    const categoryEntries = Object.entries(categoryLabels) as [
        EquipmentCategory,
        string
    ][]

    let categorySummary = $derived(
        categoryEntries.map(([category, label]) => ({
            category,
            label,
            count: equipment.filter(
                item => item.category === category
            ).length
        }))
    )

    let loading = $state(true)
    let error: string | null = $state(null)

    async function loadEquipment(): Promise<void> {
        loading = true
        error = null

        try {
            equipment = await getEquipment()
        } catch (err) {
            error = err instanceof Error
                ? err.message
                : 'Unable to retrieve equipment'
        } finally {
            loading = false
        }
    }


    async function handleRegistration(
        data: EquipmentRegistrationData
    ): Promise<void> {
        try {
            const created = await registerEquipment(data)

            equipment = [...equipment, created].sort((a, b) =>
                a.name.localeCompare(b.name)
            )

            showRegistrationForm = false
            error = null
        } catch (err) {
            console.error('Equipment registration failed:', err)
            alert(
                err instanceof Error
                    ? err.message
                    : 'Unable to register equipment'
            )
        }
    }


    onMount(() => {
        void loadEquipment()
    })
</script>

{#if selectedEquipment}
    <EquipmentDetails
            equipment={selectedEquipment}
            onBack={() => selectedEquipment = null}
    />
{:else}

{#if !categories && !showRegistrationForm}
    <div class="mb-6 flex justify-end">
        <button
                type="button"
                onclick={() => showRegistrationForm = true}
                class="rounded-lg bg-action-primary px-4 py-2.5 text-sm font-medium text-action-text hover:bg-action-accent"
        >
            + Register Equipment
        </button>
    </div>
{/if}


{#if !categories && showRegistrationForm}
    <div class="mb-6">
        <EquipmentRegistrationForm
                onCancel={() => showRegistrationForm = false}
                onSubmit={handleRegistration}
        />
    </div>
{/if}

{#if !categories && !loading && !error}

    <div class="mb-6 grid grid-cols-2 gap-3
                sm:grid-cols-3 xl:grid-cols-4">

        {#each categorySummary as item (item.category)}

            <div class="rounded-xl border border-border-default
                        bg-surface-panel p-4">

                <p class="text-xs text-content-secondary">
                    {item.label}
                </p>

                <p class="mt-2 text-2xl font-semibold
                          text-content-primary">
                    {item.count}
                </p>

            </div>

        {/each}

    </div>

{/if}

<div class="overflow-hidden rounded-xl border border-border-default bg-surface-panel">
    <div class="flex items-center justify-between border-b border-border-default p-6">
        <div>
            <h3 class="text-lg font-semibold">Equipment</h3>
            <p class="mt-1 text-sm text-content-secondary">
                {categories
                    ? categories.map(category => categoryLabels[category]).join(' / ')
                    : 'Vehicles, trailers, and operational equipment'}
            </p>
        </div>

        <span class="rounded-lg bg-surface-elevated px-3 py-2 text-sm text-content-secondary">
      {visibleEquipment.length} Assets
    </span>
    </div>

    {#if loading}
        <div class="p-8 text-center text-content-secondary">
            Loading equipment...
        </div>
    {:else if error}
        <div class="p-8 text-center">
            <p class="text-red-400">{error}</p>

            <button
                    type="button"
                    onclick={loadEquipment}
                    class="mt-4 rounded-lg bg-surface-elevated px-4 py-2 text-sm text-white hover:bg-surface-hover"
            >
                Retry
            </button>
        </div>
    {:else if visibleEquipment.length === 0}
        <div class="p-8 text-center text-content-secondary">
            {categories
                ? 'No equipment registered in these categories.'
                : 'No equipment registered yet.'}
        </div>
    {:else}
        <div class="overflow-x-auto">
            <table class="w-full text-left text-sm">
                <thead class="bg-surface-elevated/50 text-xs uppercase tracking-wide text-content-secondary">
                <tr>
                    <th class="px-6 py-4 font-medium">Name</th>
                    <th class="px-6 py-4 font-medium">Category</th>
                    <th class="px-6 py-4 font-medium">VIN</th>
                </tr>
                </thead>

                <tbody class="divide-y divide-slate-800">
                {#each visibleEquipment as item (item.id)}
                    <tr class="transition-colors hover:bg-surface-elevated/40">

                        <td class="px-6 py-4 font-medium text-white">
                            <button
                                    type="button"
                                    onclick={() => selectedEquipment = item}
                                    class="text-left hover:text-action-accent hover:underline"
                            >
                                {item.name}
                            </button>
                        </td>


                        <td class="px-6 py-4 text-content-secondary">
                            {categoryLabels[item.category]}
                        </td>

                        <td class="px-6 py-4 text-content-secondary">
                            {item.vin ?? '—'}
                        </td>
                    </tr>
                {/each}
                </tbody>
            </table>
        </div>
    {/if}
</div>
{/if}