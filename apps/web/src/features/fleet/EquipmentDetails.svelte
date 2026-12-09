
<script lang="ts">
    import { onMount } from 'svelte'

    import {
        categoryLabels,
        type Equipment,
    } from '../../lib/models/equipment'
    import EquipmentModifications from './EquipmentModifications.svelte'
    import {
        getEquipmentSpecifications,
        saveEquipmentSpecifications,
        type EquipmentSpecifications,
        type EquipmentSpecificationsInput,
    } from '../../lib/api/equipmentSpecifications'

    import {
        getLatestVinDecode,
        type VinDecodeSnapshot,
    } from '../../lib/api/equipmentVinDecodes'

    import EquipmentSpecificationsForm from './EquipmentSpecificationsForm.svelte'
    import EquipmentCapabilities from './EquipmentCapabilities.svelte'
    import EquipmentConfigurations from './EquipmentConfigurations.svelte'
    import EquipmentCargoSpaces from './EquipmentCargoSpaces.svelte'
    import EquipmentVinDetails from './EquipmentVinDetails.svelte'

    interface Props {
        equipment: Equipment
        onBack: () => void
    }

    type EquipmentTab =
        | 'Overview'
        | 'Specifications'
        | 'Cargo Spaces'
        | 'Capabilities'
        | 'Configurations'
        | 'Modifications'
        | 'VIN Decode'

    const tabs: EquipmentTab[] = [
        'Overview',
        'Specifications',
        'Cargo Spaces',
        'Capabilities',
        'Configurations',
        'Modifications',
        'VIN Decode',
    ]

    let { equipment, onBack }: Props = $props()

    let activeTab = $state<EquipmentTab>('Overview')

    let specifications = $state<EquipmentSpecifications | null>(null)
    let specificationsLoading = $state(true)
    let specificationsError = $state<string | null>(null)
    let editingSpecifications = $state(false)

    let vinSnapshot = $state<VinDecodeSnapshot | null>(null)
    let vinLoading = $state(true)
    let vinError = $state<string | null>(null)

    const vehicle = $derived(vinSnapshot?.decodedVehicle ?? null)

    onMount(() => {
        void loadSpecifications()
        void loadVinOverview()
    })

    async function loadSpecifications(): Promise<void> {
        specificationsLoading = true
        specificationsError = null

        try {
            specifications = await getEquipmentSpecifications(equipment.id)
        } catch (err) {
            specificationsError = err instanceof Error
                ? err.message
                : 'Unable to retrieve equipment specifications'
        } finally {
            specificationsLoading = false
        }
    }

    async function loadVinOverview(): Promise<void> {
        vinLoading = true
        vinError = null

        try {
            vinSnapshot = await getLatestVinDecode(equipment.id)
        } catch (err) {
            vinError = err instanceof Error
                ? err.message
                : 'Unable to retrieve vehicle information'
        } finally {
            vinLoading = false
        }
    }

    async function handleSaveSpecifications(
        data: EquipmentSpecificationsInput
    ): Promise<void> {
        const saved = await saveEquipmentSpecifications(
            equipment.id,
            data
        )

        specifications = saved
        specificationsError = null
        editingSpecifications = false
    }

    function formatMillimeters(value: number | null): string {
        return value === null
            ? 'Not recorded'
            : `${(value / 1000).toFixed(2)} m`
    }

    function formatGrams(value: number | null): string {
        return value === null
            ? 'Not recorded'
            : `${(value / 1000).toLocaleString()} kg`
    }

    function formatValue(
        value: string | number | null | undefined
    ): string {
        return value === null || value === undefined || value === ''
            ? 'Unknown'
            : String(value)
    }
</script>

<div class="space-y-6">

    <!-- Equipment target card header -->
    <header class="rounded-xl border border-border-default bg-surface-panel p-6">

        <button
                type="button"
                onclick={onBack}
                class="mb-6 inline-flex items-center gap-2 text-sm text-action-accent hover:text-brand-platinum"
        >
            <span aria-hidden="true">←</span>
            Back to Fleet
        </button>

        <div class="flex flex-wrap items-start justify-between gap-4">

            <div class="flex items-start gap-4">

                <div class="flex h-14 w-14 shrink-0 items-center justify-center rounded-xl bg-surface-elevated text-2xl">
                    🚛
                </div>

                <div>
                    <p class="mb-1 text-xs font-semibold uppercase tracking-wider text-content-muted">
                        Equipment Profile
                    </p>

                    <h2 class="text-2xl font-semibold text-white">
                        {equipment.name}
                    </h2>

                    <p class="mt-2 break-all text-sm text-content-secondary">
                        VIN: {equipment.vin ?? 'Not recorded'}
                    </p>

                    {#if vehicle}
                        <p class="mt-2 text-sm text-content-secondary">
                            {formatValue(vehicle.modelYear)}
                            {formatValue(vehicle.make)}
                            {formatValue(vehicle.model)}
                            {vehicle.trim ?? ''}
                        </p>
                    {/if}
                </div>
            </div>

            <span class="rounded-lg border border-border-strong bg-surface-elevated px-3 py-2 text-xs font-medium text-content-primary">
                {categoryLabels[equipment.category]}
            </span>
        </div>

        <!-- Workspace navigation -->
        <nav
                aria-label="Equipment sections"
                class="mt-7 flex flex-wrap gap-2 border-t border-border-default pt-5"
        >
            {#each tabs as tab}
                <button
                        type="button"
                        onclick={() => activeTab = tab}
                        aria-pressed={activeTab === tab}
                        class={activeTab === tab
                        ? 'rounded-full bg-action-primary px-3 py-1.5 text-xs font-medium text-action-text'
                        : 'rounded-full border border-border-strong bg-surface-base px-3 py-1.5 text-xs text-content-secondary hover:bg-surface-elevated hover:text-action-text'}
                >
                    {tab}
                </button>
            {/each}
        </nav>
    </header>

    <!-- Selected equipment section -->
    <main class="rounded-xl border border-border-default bg-surface-panel p-6">

        {#if activeTab === 'Overview'}

            <div class="mb-6">
                <h3 class="text-lg font-semibold text-white">
                    Equipment Overview
                </h3>
                <p class="mt-1 text-sm text-content-secondary">
                    Identity and currently recorded equipment information.
                </p>
            </div>

            <div class="grid gap-4 md:grid-cols-2">

                <section class="rounded-lg border border-border-default bg-surface-base p-5">
                    <h4 class="mb-4 font-medium text-white">
                        Asset Identity
                    </h4>

                    <dl class="space-y-4 text-sm">
                        <div>
                            <dt class="text-content-secondary">Equipment Name</dt>
                            <dd class="mt-1 text-white">{equipment.name}</dd>
                        </div>
                        <div>
                            <dt class="text-content-secondary">Category</dt>
                            <dd class="mt-1 text-white">
                                {categoryLabels[equipment.category]}
                            </dd>
                        </div>
                        <div>
                            <dt class="text-content-secondary">VIN</dt>
                            <dd class="mt-1 break-all text-white">
                                {equipment.vin ?? 'Not recorded'}
                            </dd>
                        </div>
                    </dl>
                </section>

                <section class="rounded-lg border border-border-default bg-surface-base p-5">
                    <h4 class="mb-4 font-medium text-white">
                        Vehicle Summary
                    </h4>

                    {#if vinLoading}
                        <p class="text-sm text-content-secondary">
                            Loading vehicle information...
                        </p>
                    {:else if vinError}
                        <p class="text-sm text-red-400">{vinError}</p>
                        <button
                                type="button"
                                onclick={loadVinOverview}
                                class="mt-3 text-sm text-action-accent hover:underline"
                        >
                            Retry
                        </button>
                    {:else if vehicle}
                        <dl class="space-y-4 text-sm">
                            <div>
                                <dt class="text-content-secondary">Manufacturer</dt>
                                <dd class="mt-1 text-white">
                                    {formatValue(vehicle.manufacturer)}
                                </dd>
                            </div>
                            <div>
                                <dt class="text-content-secondary">Year / Make / Model</dt>
                                <dd class="mt-1 text-white">
                                    {formatValue(vehicle.modelYear)}
                                    {formatValue(vehicle.make)}
                                    {formatValue(vehicle.model)}
                                </dd>
                            </div>
                            <div>
                                <dt class="text-content-secondary">Engine</dt>
                                <dd class="mt-1 text-white">
                                    {formatValue(vehicle.displacementLiters)} L
                                    /
                                    {formatValue(vehicle.engineCylinders)} cylinders
                                </dd>
                            </div>
                            <div>
                                <dt class="text-content-secondary">Fuel / Drive Type</dt>
                                <dd class="mt-1 text-white">
                                    {formatValue(vehicle.fuelType)}
                                    /
                                    {formatValue(vehicle.driveType)}
                                </dd>
                            </div>
                        </dl>

                        <button
                                type="button"
                                onclick={() => activeTab = 'VIN Decode'}
                                class="mt-5 text-sm font-medium text-action-accent hover:underline"
                        >
                            View VIN Information →
                        </button>
                    {:else}
                        <p class="text-sm text-content-secondary">
                            No VIN decoding information recorded.
                        </p>
                    {/if}
                </section>

                <section class="rounded-lg border border-border-default bg-surface-base p-5 md:col-span-2">
                    <div class="flex flex-wrap items-center justify-between gap-3">
                        <div>
                            <h4 class="font-medium text-white">
                                Operational Specifications
                            </h4>

                            <p class="mt-2 text-sm text-content-secondary">
                                {specificationsLoading
                                    ? 'Loading specifications...'
                                    : specificationsError
                                        ? 'Unable to load specifications.'
                                        : specifications
                                            ? 'Equipment specifications are recorded.'
                                            : 'No physical specifications recorded yet.'}
                            </p>
                        </div>

                        <button
                                type="button"
                                onclick={() => activeTab = 'Specifications'}
                                class="rounded-lg border border-border-strong px-4 py-2 text-sm text-action-accent hover:bg-surface-elevated"
                        >
                            View Specifications →
                        </button>
                    </div>
                </section>

            </div>

        {:else if activeTab === 'Specifications'}

            <div class="mb-6 flex flex-wrap items-center justify-between gap-4">
                <h3 class="text-lg font-semibold text-white">
                    Equipment Specifications
                </h3>

                {#if !editingSpecifications && !specificationsLoading && !specificationsError}
                    <button
                            type="button"
                            onclick={() => editingSpecifications = true}
                            class="rounded-lg bg-action-primary px-4 py-2.5 text-sm font-medium text-action-text hover:bg-action-accent"
                    >
                        {specifications
                            ? 'Edit Specifications'
                            : '+ Add Specifications'}
                    </button>
                {/if}
            </div>

            {#if editingSpecifications}
                <EquipmentSpecificationsForm
                        {specifications}
                        onCancel={() => editingSpecifications = false}
                        onSave={handleSaveSpecifications}
                />

            {:else if specificationsLoading}
                <p class="text-sm text-content-secondary">
                    Loading specifications...
                </p>

            {:else if specificationsError}
                <p class="text-sm text-red-400">
                    {specificationsError}
                </p>
                <button
                        type="button"
                        onclick={loadSpecifications}
                        class="mt-3 text-sm text-action-accent hover:underline"
                >
                    Retry
                </button>

            {:else if specifications === null}
                <p class="text-sm text-content-secondary">
                    No specifications recorded for this equipment.
                </p>

            {:else}
                <div class="grid gap-8 md:grid-cols-2">

                    <section>
                        <h4 class="mb-4 font-medium text-content-primary">
                            Exterior Dimensions
                        </h4>

                        <dl class="space-y-4 text-sm">
                            <div>
                                <dt class="text-content-secondary">Length</dt>
                                <dd class="text-white">
                                    {formatMillimeters(specifications.lengthMm)}
                                </dd>
                            </div>
                            <div>
                                <dt class="text-content-secondary">Width</dt>
                                <dd class="text-white">
                                    {formatMillimeters(specifications.widthMm)}
                                </dd>
                            </div>
                            <div>
                                <dt class="text-content-secondary">Height</dt>
                                <dd class="text-white">
                                    {formatMillimeters(specifications.heightMm)}
                                </dd>
                            </div>
                        </dl>
                    </section>

                    <section>
                        <h4 class="mb-4 font-medium text-content-primary">
                            Weight Specifications
                        </h4>

                        {#if !specifications.weightSpecificationsPresent}
                            <p class="text-sm text-content-secondary">
                                Weight specifications not recorded.
                            </p>
                        {:else}
                            <dl class="space-y-4 text-sm">
                                <div>
                                    <dt class="text-content-secondary">Empty Weight</dt>
                                    <dd class="text-white">
                                        {formatGrams(specifications.emptyWeightGrams)}
                                    </dd>
                                </div>
                                <div>
                                    <dt class="text-content-secondary">Gross Weight Rating</dt>
                                    <dd class="text-white">
                                        {formatGrams(specifications.grossWeightRatingGrams)}
                                    </dd>
                                </div>
                                <div>
                                    <dt class="text-content-secondary">Rated Payload Capacity</dt>
                                    <dd class="text-white">
                                        {formatGrams(specifications.ratedPayloadCapacityGrams)}
                                    </dd>
                                </div>
                            </dl>
                        {/if}
                    </section>

                </div>
            {/if}
        {:else if activeTab === 'Cargo Spaces'}
            <EquipmentCargoSpaces equipmentId={equipment.id} />
        {:else if activeTab === 'Capabilities'}

            <h3 class="mb-6 text-lg font-semibold text-white">
                Equipment Capabilities
            </h3>

            <EquipmentCapabilities equipmentId={equipment.id} />

        {:else if activeTab === 'Configurations'}

            <h3 class="mb-6 text-lg font-semibold text-white">
                Equipment Configurations
            </h3>

            <EquipmentConfigurations equipmentId={equipment.id} />


        {:else if activeTab === 'Modifications'}

            <EquipmentModifications equipmentId={equipment.id} />


        {:else if activeTab === 'VIN Decode'}

            <EquipmentVinDetails equipmentId={equipment.id} />

        {/if}

    </main>
</div>
