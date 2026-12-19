
<script lang="ts">
    import { onMount } from 'svelte'

    import {
        getMovements,
        type Movement
    } from '../../lib/api/movements'

    interface Props {
        onSelectMovement: (movement: Movement) => void
        dispatchMode?: boolean
    }

    let {
        onSelectMovement,
        dispatchMode = false
    }: Props = $props()

    let movements: Movement[] = $state([])
    let loading = $state(true)
    let error: string | null = $state(null)

    async function loadMovements(): Promise<void> {
        loading = true
        error = null

        try {
            movements = await getMovements()
        } catch (err) {
            error = err instanceof Error
                ? err.message
                : 'Unable to retrieve movements'
        } finally {
            loading = false
        }
    }

    onMount(() => {
        void loadMovements()
    })
</script>

<section class="space-y-4">
    <div>
        <h3 class="text-lg font-semibold text-white">
            {dispatchMode ? 'Dispatch Directory' : 'Movements'}
        </h3>

        <p class="mt-1 text-sm text-content-secondary">
            {dispatchMode
                ? 'Select a movement to review readiness or manage execution.'
                : 'Select a movement to prepare its equipment, loading, and manifests.'}
        </p>
    </div>

    {#if loading}
        <p class="text-sm text-content-secondary">
            Loading movements...
        </p>
    {:else if error}
        <p role="alert" class="text-sm text-red-400">
            {error}
        </p>
    {:else if movements.length === 0}
        <p class="rounded-lg border border-border-default
                  p-4 text-sm text-content-secondary">
            No movements have been registered.
        </p>
    {:else}
        <div class="overflow-x-auto rounded-lg border border-border-default">
            <table class="w-full text-left text-sm">
                <thead class="bg-surface-panel text-content-secondary">
                <tr>
                    <th class="p-3">Reference</th>
                    <th class="p-3">Origin</th>
                    <th class="p-3">Destination</th>
                    <th class="p-3">Departure</th>
                    <th class="p-3">Status</th>
                </tr>
                </thead>

                <tbody>
                {#each movements as movement (movement.id)}
                    <tr class="border-t border-border-default
                                   text-content-primary">

                        <td class="p-3 font-medium">
                            <button
                                    type="button"
                                    onclick={() => onSelectMovement(movement)}
                                    class="text-action-accent
                                           hover:text-brand-platinum
                                           hover:underline"
                            >
                                {movement.reference}
                            </button>
                        </td>

                        <td class="p-3">{movement.origin}</td>
                        <td class="p-3">{movement.destination}</td>

                        <td class="p-3">
                            {new Date(
                                movement.plannedDeparture
                            ).toLocaleString()}
                        </td>

                        <td class="p-3">
                            {movement.status.replaceAll('_', ' ')}
                        </td>
                    </tr>
                {/each}
                </tbody>
            </table>
        </div>
    {/if}
</section>
