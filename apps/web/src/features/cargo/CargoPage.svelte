
<script lang="ts">
    import { onMount } from 'svelte'
    import {
        getCargo,
        registerCargo,
        type Cargo,
        type CargoRegistrationData
    } from '../../lib/api/cargo'
    import CargoRegistrationForm from './CargoRegistrationForm.svelte'

    let cargo: Cargo[] = $state([])
    let loading = $state(true)
    let error: string | null = $state(null)
    let showRegistrationForm = $state(false)

    async function loadCargo(): Promise<void> {
        loading = true
        error = null

        try {
            cargo = await getCargo()
        } catch (err) {
            error = err instanceof Error
                ? err.message
                : 'Unable to retrieve cargo'
        } finally {
            loading = false
        }
    }

    function formatDimensions(item: Cargo): string {
        if (
            item.lengthMm === null ||
            item.widthMm === null ||
            item.heightMm === null
        ) {
            return 'Not specified'
        }

        return `${item.lengthMm} × ${item.widthMm} × ${item.heightMm} mm`
    }

    function formatWeight(grams: number | null): string {
        if (grams === null) {
            return 'Not specified'
        }

        return `${(grams / 1000).toLocaleString()} kg`
    }

    async function handleRegistration(
        data: CargoRegistrationData
    ): Promise<void> {
        const created = await registerCargo(data)

        cargo = [...cargo, created].sort((a, b) =>
            a.name.localeCompare(b.name)
        )

        showRegistrationForm = false
        error = null
    }

    onMount(() => {
        void loadCargo()
    })
</script>

<div class="space-y-6">
    <div class="flex flex-wrap items-center justify-between gap-4">
        <div>
            <h3 class="text-lg font-semibold text-white">Cargo</h3>
            <p class="mt-1 text-sm text-content-secondary">
                Manage reusable cargo definitions and physical measurements.
            </p>
        </div>


        {#if !showRegistrationForm}
            <button
                    type="button"
                    onclick={() => showRegistrationForm = true}
                    class="rounded-lg bg-action-primary px-4 py-2.5
           text-sm font-medium text-action-text
           hover:bg-action-accent"
            >
                + Register Cargo
            </button>
        {/if}

    </div>


    {#if showRegistrationForm}
        <CargoRegistrationForm
                onSubmit={handleRegistration}
                onCancel={() => showRegistrationForm = false}
        />
    {/if}


    <div class="overflow-hidden rounded-xl border border-border-default bg-surface-panel">
        <div class="flex items-center justify-between border-b border-border-default p-6">
            <div>
                <h4 class="font-semibold text-white">Cargo Catalog</h4>
                <p class="mt-1 text-sm text-content-secondary">
                    Registered cargo definitions
                </p>
            </div>

            <span class="rounded-lg bg-surface-elevated px-3 py-2 text-sm text-content-secondary">
        {cargo.length} Items
      </span>
        </div>

        {#if loading}
            <div class="p-8 text-center text-content-secondary">
                Loading cargo...
            </div>
        {:else if error}
            <div class="p-8 text-center">
                <p class="text-sm text-red-400">{error}</p>
                <button
                        type="button"
                        onclick={loadCargo}
                        class="mt-4 rounded-lg bg-surface-elevated px-4 py-2
                 text-sm text-white hover:bg-surface-hover"
                >
                    Retry
                </button>
            </div>
        {:else if cargo.length === 0}
            <div class="p-8 text-center text-content-secondary">
                No cargo definitions registered yet.
            </div>
        {:else}
            <div class="overflow-x-auto">
                <table class="w-full text-left text-sm">
                    <thead class="bg-surface-elevated/50 text-xs uppercase text-content-secondary">
                    <tr>
                        <th class="px-6 py-4 font-medium">Name</th>
                        <th class="px-6 py-4 font-medium">Reference</th>
                        <th class="px-6 py-4 font-medium">Weight</th>
                        <th class="px-6 py-4 font-medium">Dimensions</th>
                    </tr>
                    </thead>

                    <tbody class="divide-y divide-slate-800">
                    {#each cargo as item (item.id)}
                        <tr class="hover:bg-surface-elevated/30">
                            <td class="px-6 py-4 font-medium text-white">
                                {item.name}
                            </td>
                            <td class="px-6 py-4 text-content-secondary">
                                {item.reference ?? '—'}
                            </td>
                            <td class="px-6 py-4 text-content-secondary">
                                {formatWeight(item.weightGrams)}
                            </td>
                            <td class="px-6 py-4 text-content-secondary">
                                {formatDimensions(item)}
                            </td>
                        </tr>
                    {/each}
                    </tbody>
                </table>
            </div>
        {/if}
    </div>
</div>
