
<script lang="ts">
    import { onMount } from 'svelte'
    import {
        getCargo,
        registerCargo,
        type Cargo,
        type CargoRegistrationData
    } from '../../lib/api/cargo'
    import CargoRegistrationForm from './CargoRegistrationForm.svelte'

    type CargoView =
        | 'stackable'
        | 'non-stackable'
        | 'floor-required'
        | 'unverified'

    interface Props {
        view?: CargoView
    }

    let { view }: Props = $props()

    let cargo: Cargo[] = $state([])

    const viewLabels: Record<CargoView, string> = {
        stackable: 'Stackable Cargo',
        'non-stackable': 'Non-stackable Cargo',
        'floor-required': 'Floor-Required Cargo',
        unverified: 'Unverified Handling'
    }

    function matchesView(
        item: Cargo,
        selectedView: CargoView
    ): boolean {

        switch (selectedView) {

            case 'stackable':
                return item.stackable === true
                    && item.maxSupportedWeightGrams !== null
                    && item.maxSupportedWeightGrams > 0

            case 'non-stackable':
                return item.stackable === false
                    || (
                        item.stackable === true
                        && item.maxSupportedWeightGrams === 0
                    )

            case 'floor-required':
                return item.floorPlacementRequired === true

            case 'unverified':
                return item.stackable === null
                    || (
                        item.stackable === true
                        && item.maxSupportedWeightGrams === null
                    )
                    || item.floorPlacementRequired === null
                    || item.orientationPolicy === 'UNKNOWN'
        }
    }

    let visibleCargo = $derived(
        view
            ? cargo.filter(item => matchesView(item, view))
            : cargo
    )

    let handlingSummary = $derived(
        (Object.keys(viewLabels) as CargoView[]).map(category => ({
            category,
            label: viewLabels[category],
            count: cargo.filter(
                item => matchesView(item, category)
            ).length
        }))
    )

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

    function formatBoolean(value: boolean | null): string {
        if (value === true) return 'Yes'
        if (value === false) return 'No'
        return 'Unknown'
    }

    function formatPackaging(item: Cargo): string {
        const labels: Record<string, string> = {
            UNKNOWN: 'Unknown',
            UNPACKAGED: 'Unpackaged',
            PALLETIZED: 'Palletized',
            CRATED: 'Crated',
            CARTON: 'Carton',
            CONTAINERIZED: 'Containerized',
            DRUM: 'Drum',
            BAGGED: 'Bagged',
            OTHER: 'Other'
        }

        return labels[item.packagingType] ?? 'Unknown'
    }

    function formatOrientation(item: Cargo): string {
        switch (item.orientationPolicy) {
            case 'FIXED_UPRIGHT':
                return 'Fixed upright'
            case 'ROTATABLE_UPRIGHT':
                return 'Horizontally rotatable'
            default:
                return 'Unknown'
        }
    }

    function formatStackability(item: Cargo): string {

        if (item.stackable === false) {
            return 'Non-load-bearing'
        }

        if (item.stackable !== true) {
            return 'Stackability unknown'
        }

        if (item.maxSupportedWeightGrams == null) {
            return 'Support capacity unknown'
        }

        if (item.maxSupportedWeightGrams <= 0) {
            return 'No supported load'
        }

        return `Supports ${formatWeight(item.maxSupportedWeightGrams)}`
    }

    function formatFloorPlacement(item: Cargo): string {
        if (item.floorPlacementRequired === true) {
            return 'Floor required'
        }

        if (item.floorPlacementRequired === false) {
            return 'Elevation permitted'
        }

        return 'Elevation unverified'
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
            <h3 class="text-lg font-semibold text-white">
                {view ? viewLabels[view] : 'Cargo'}
            </h3>
            <p class="mt-1 text-sm text-content-secondary">
                Manage reusable cargo definitions, measurements, and handling characteristics.
            </p>
        </div>


        {#if !view && !showRegistrationForm}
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


    {#if !view && showRegistrationForm}
        <CargoRegistrationForm
                onSubmit={handleRegistration}
                onCancel={() => showRegistrationForm = false}
        />
    {/if}


    {#if !view && !loading && !error}

        <div class="grid grid-cols-2 gap-3 xl:grid-cols-4">

            {#each handlingSummary as item (item.category)}

                <div class="rounded-xl border border-border-default
                            bg-surface-panel p-4">

                    <p class="text-xs text-content-secondary">
                        {item.label}
                    </p>

                    <p class="mt-2 text-2xl font-semibold text-white">
                        {item.count}
                    </p>

                </div>

            {/each}

        </div>

        <p class="text-xs text-content-secondary">
            Cargo may appear in multiple handling views.
        </p>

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
        {visibleCargo.length} Items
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
        {:else if visibleCargo.length === 0}
            <div class="p-8 text-center text-content-secondary">
                {view
                    ? 'No cargo definitions match this handling view.'
                    : 'No cargo definitions registered yet.'}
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
                        <th class="px-6 py-4 font-medium">Packaging</th>
                        <th class="px-6 py-4 font-medium">Handling</th>
                    </tr>
                    </thead>

                    <tbody class="divide-y divide-slate-800">
                    {#each visibleCargo as item (item.id)}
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

                            <td class="px-6 py-4 align-top">
                                <div class="text-white">
                                    {formatPackaging(item)}
                                </div>

                                <div class="mt-1 text-xs text-content-secondary">
                                    {#if item.packagingPalletized === true}
                                        Palletized
                                    {:else if item.packagingPalletized === false}
                                        Not palletized
                                    {:else}
                                        Palletization unknown
                                    {/if}
                                </div>
                            </td>

                            <td class="min-w-56 px-6 py-4 align-top">
                                <div class="text-white">
                                    {formatStackability(item)}
                                </div>

                                <div class="mt-1 text-xs text-content-secondary">
                                    {formatFloorPlacement(item)}
                                </div>

                                <details class="mt-2">
                                    <summary
                                            class="cursor-pointer text-xs
                                            text-content-secondary hover:text-white"
                                    >
                                        Handling details
                                    </summary>

                                    <dl class="mt-3 space-y-2 rounded-lg
                                    border border-border-default
                                    bg-surface-base p-3 text-xs">

                                        {#each [
                                            {
                                                label: 'Packaging type',
                                                value: formatPackaging(item)
                                            },
                                            {
                                                label: 'Enclosed packaging',
                                                value: formatBoolean(item.packagingEnclosed)
                                            },
                                            {
                                                label: 'Palletized',
                                                value: formatBoolean(item.packagingPalletized)
                                            },
                                            {
                                                label: 'Can support cargo above',
                                                value: formatBoolean(item.stackable)
                                            },
                                            {
                                                label: 'Maximum supported weight',
                                                value: formatWeight(
                                                    item.maxSupportedWeightGrams ?? null
                                                )
                                            },
                                            {
                                                label: 'Requires floor placement',
                                                value: formatBoolean(
                                                    item.floorPlacementRequired
                                                )
                                            },
                                            {
                                                label: 'Orientation',
                                                value: formatOrientation(item)
                                            }
                                        ] as field}
                                            <div>
                                                <dt class="text-content-secondary">
                                                    {field.label}
                                                </dt>

                                                <dd class="mt-0.5 text-white">
                                                    {field.value}
                                                </dd>
                                            </div>
                                        {/each}

                                    </dl>
                                </details>
                            </td>
                        </tr>
                    {/each}
                    </tbody>
                </table>
            </div>
        {/if}
    </div>
</div>
