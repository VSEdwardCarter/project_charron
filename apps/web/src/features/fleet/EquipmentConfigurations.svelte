
<script lang="ts">
    import { onMount } from 'svelte'

    import {
        getEquipmentConfigurations,
        createEquipmentConfiguration,
        updateEquipmentConfiguration,
        getConfigurationCapabilities,
        addConfigurationCapability,
        removeConfigurationCapability,
        getConfigurationOperatingWeights,
        type EquipmentOperatingWeights,
        EQUIPMENT_CAPABILITIES,
        type EquipmentConfiguration,
        type EquipmentCapability, updateConfigurationWeightAdjustment,
    } from '../../lib/api/equipmentConfigurations'


    interface Props {
        equipmentId: string
    }

    let { equipmentId }: Props = $props()

    let configurations: EquipmentConfiguration[] = $state([])
    let loading = $state(true)
    let error: string | null = $state(null)

    let expandedConfigurationId = $state<string | null>(null)
    let configurationCapabilities = $state<EquipmentCapability[]>([])
    let capabilitiesLoading = $state(false)
    let capabilitiesSaving = $state(false)
    let capabilitiesError = $state<string | null>(null)

    let editingWeightId = $state<string | null>(null)
    let weightAdjustmentKg = $state('')
    let weightSaving = $state(false)
    let weightError = $state<string | null>(null)


    let operatingWeightsId = $state<string | null>(null)
    let operatingWeights = $state<EquipmentOperatingWeights | null>(null)
    let operatingWeightsLoading = $state(false)
    let operatingWeightsError = $state<string | null>(null)

    async function toggleOperatingWeights(
        configuration: EquipmentConfiguration
    ): Promise<void> {
        if (operatingWeightsId === configuration.id) {
            operatingWeightsId = null
            operatingWeights = null
            operatingWeightsError = null
            operatingWeightsLoading = false
            return
        }

        operatingWeightsId = configuration.id
        operatingWeights = null
        operatingWeightsError = null
        operatingWeightsLoading = true

        try {
            const result = await getConfigurationOperatingWeights(
                equipmentId,
                configuration.id
            )

            if (operatingWeightsId === configuration.id) {
                operatingWeights = result
            }
        } catch (err) {
            if (operatingWeightsId === configuration.id) {
                operatingWeightsError = err instanceof Error
                    ? err.message
                    : 'Unable to calculate operating weights'
            }
        } finally {
            if (operatingWeightsId === configuration.id) {
                operatingWeightsLoading = false
            }
        }
    }


    function formatOperatingWeight(grams: number): string {
        const kilograms = Math.floor(grams / 1000)

        return `${kilograms.toLocaleString()} kg`
    }



    function startWeightEdit(configuration: EquipmentConfiguration): void {
        editingWeightId = configuration.id
        weightAdjustmentKg = configuration.weightAdjustmentGrams === null
            ? ''
            : String(configuration.weightAdjustmentGrams / 1000)
        weightError = null
    }

    function cancelWeightEdit(): void {
        editingWeightId = null
        weightAdjustmentKg = ''
        weightError = null
    }

    async function saveWeightAdjustment(
        configuration: EquipmentConfiguration
    ): Promise<void> {
        if (weightSaving) return


        const input = String(weightAdjustmentKg ?? '').trim()
        const kilograms = Number(input)

        if (input === '' || !Number.isFinite(kilograms)) {
            weightError = 'Enter a valid weight adjustment in kilograms.'
            return
        }


        const grams = Math.round(kilograms * 1000)

        if (!Number.isSafeInteger(grams)) {
            weightError = 'Weight adjustment is outside the supported range.'
            return
        }

        weightSaving = true
        weightError = null

        try {

            const updated = await updateConfigurationWeightAdjustment(
                equipmentId,
                configuration.id,
                grams
            )

            // Invalidate previously calculated operating weights
            operatingWeightsId = null
            operatingWeights = null
            operatingWeightsError = null
            operatingWeightsLoading = false

            configurations = configurations.map(item =>
                item.id === updated.id ? updated : item
            )


            cancelWeightEdit()
        } catch (err) {
            weightError = err instanceof Error
                ? err.message
                : 'Unable to save weight adjustment'
        } finally {
            weightSaving = false
        }
    }


    async function clearWeightAdjustment(
        configuration: EquipmentConfiguration
    ): Promise<void> {
        if (weightSaving) return

        weightSaving = true
        weightError = null

        try {
            const updated = await updateConfigurationWeightAdjustment(
                equipmentId,
                configuration.id,
                null
            )

            // Invalidate previously calculated operating weights
            operatingWeightsId = null
            operatingWeights = null
            operatingWeightsError = null
            operatingWeightsLoading = false

            configurations = configurations.map(item =>
                item.id === updated.id ? updated : item
            )

            cancelWeightEdit()
        } catch (err) {
            weightError = err instanceof Error
                ? err.message
                : 'Unable to clear weight adjustment'
        } finally {
            weightSaving = false
        }
    }



    async function toggleConfigurationCapabilities(
        configurationId: string
    ): Promise<void> {
        if (expandedConfigurationId === configurationId) {
            expandedConfigurationId = null
            return
        }

        expandedConfigurationId = configurationId
        configurationCapabilities = []
        capabilitiesLoading = true
        capabilitiesError = null

        try {
            const capabilities = await getConfigurationCapabilities(
                equipmentId,
                configurationId
            )

            if (expandedConfigurationId === configurationId) {
                configurationCapabilities = capabilities
            }
        } catch (err) {
            if (expandedConfigurationId === configurationId) {
                capabilitiesError = err instanceof Error
                    ? err.message
                    : 'Unable to retrieve configuration capabilities'
            }
        } finally {
            if (expandedConfigurationId === configurationId) {
                capabilitiesLoading = false
            }
        }
    }

    async function toggleCapability(
        configurationId: string,
        capability: EquipmentCapability
    ): Promise<void> {
        if (capabilitiesSaving) return

        capabilitiesSaving = true
        capabilitiesError = null

        const assigned = configurationCapabilities.includes(capability)

        try {
            if (assigned) {
                await removeConfigurationCapability(
                    equipmentId,
                    configurationId,
                    capability
                )
            } else {
                await addConfigurationCapability(
                    equipmentId,
                    configurationId,
                    capability
                )
            }

            configurationCapabilities = await getConfigurationCapabilities(
                equipmentId,
                configurationId
            )
        } catch (err) {
            capabilitiesError = err instanceof Error
                ? err.message
                : 'Unable to update configuration capabilities'
        } finally {
            capabilitiesSaving = false
        }
    }


    async function loadConfigurations(): Promise<void> {
        loading = true
        error = null

        try {
            configurations = await getEquipmentConfigurations(equipmentId)
        } catch (err) {
            error = err instanceof Error
                ? err.message
                : 'Unable to retrieve configurations'
        } finally {
            loading = false
        }
    }

    let showCreateForm = $state(false)
    let configurationName = $state('')
    let configurationActive = $state(true)
    let saving = $state(false)
    let saveError: string | null = $state(null)

    async function handleCreate(event: SubmitEvent): Promise<void> {
        event.preventDefault()

        const name = configurationName.trim()

        if (!name || saving) return

        saving = true
        saveError = null

        try {
            const created = await createEquipmentConfiguration(
                equipmentId,
                {
                    name,
                    active: configurationActive,
                }
            )

            configurations = [...configurations, created].sort(
                (a, b) => a.name.localeCompare(b.name)
            )

            configurationName = ''
            configurationActive = true
            showCreateForm = false
        } catch (err) {
            saveError = err instanceof Error
                ? err.message
                : 'Unable to create configuration'
        } finally {
            saving = false
        }
    }


    let editingConfigurationId = $state<string | null>(null)

    function handleEdit(configuration: EquipmentConfiguration): void {
        editingConfigurationId = configuration.id
        configurationName = configuration.name
        configurationActive = configuration.active
        saveError = null
        showCreateForm = false
    }

    function cancelEdit(): void {
        editingConfigurationId = null
        configurationName = ''
        configurationActive = true
        saveError = null
    }


    async function handleUpdate(event: SubmitEvent): Promise<void> {
        event.preventDefault()

        if (!editingConfigurationId || saving) return

        const name = configurationName.trim()
        if (!name) return

        saving = true
        saveError = null

        try {
            const updated = await updateEquipmentConfiguration(
                equipmentId,
                editingConfigurationId,
                {
                    name,
                    active: configurationActive,
                }
            )

            // Invalidate previously calculated operating weights
            operatingWeightsId = null
            operatingWeights = null
            operatingWeightsError = null
            operatingWeightsLoading = false

            configurations = configurations
                .map(configuration =>
                    configuration.id === updated.id
                        ? updated
                        : configuration
                )
                .sort((a, b) => a.name.localeCompare(b.name))

            cancelEdit()
        } catch (err) {
            saveError = err instanceof Error
                ? err.message
                : 'Unable to update configuration'
        } finally {
            saving = false
        }
    }




    onMount(() => {
        void loadConfigurations()
    })
</script>

<section class="mt-8 border-t border-border-default pt-6">

    <div class="mb-5 flex items-center justify-between gap-4">
        <h4 class="text-lg font-semibold text-white">
            Equipment Configurations
        </h4>

        {#if !showCreateForm && !editingConfigurationId}
            <button
                    type="button"
                    onclick={() => showCreateForm = true}
                    class="rounded-lg bg-action-primary px-4 py-2 text-sm font-medium text-action-text hover:bg-action-accent"
            >
                + Add Configuration
            </button>
        {/if}
    </div>

    {#if showCreateForm}
        <form
                onsubmit={handleCreate}
                class="mb-6 rounded-lg border border-border-strong bg-surface-elevated/50 p-5"
        >
            <div class="mb-5 flex items-center justify-between">
                <h5 class="font-medium text-white">
                    New Configuration
                </h5>

                <button
                        type="button"
                        onclick={() => {
                    showCreateForm = false
                    saveError = null
                }}
                        disabled={saving}
                        aria-label="Close configuration form"
                        class="text-content-secondary hover:text-white disabled:opacity-50"
                >
                    ✕
                </button>
            </div>

            <fieldset disabled={saving}>
                <label
                        for="configuration-name"
                        class="mb-2 block text-sm text-content-secondary"
                >
                    Configuration Name
                </label>

                <input
                        id="configuration-name"
                        type="text"
                        bind:value={configurationName}
                        required
                        maxlength="255"
                        placeholder="e.g. Heavy Cargo"
                        class="mb-5 w-full rounded-lg border border-border-strong bg-surface-base px-4 py-3 text-white"
                />

                <label class="flex items-center gap-3 text-sm text-content-primary">
                    <input
                            type="checkbox"
                            bind:checked={configurationActive}
                            class="h-4 w-4 accent-action-primary"
                    />
                    Active configuration
                </label>
            </fieldset>

            {#if saveError}
                <p role="alert" class="mt-4 text-sm text-red-400">
                    {saveError}
                </p>
            {/if}

            <div class="mt-6 flex justify-end gap-3">
                <button
                        type="button"
                        onclick={() => showCreateForm = false}
                        disabled={saving}
                        class="rounded-lg border border-border-strong px-4 py-2 text-sm text-content-secondary disabled:opacity-50"
                >
                    Cancel
                </button>

                <button
                        type="submit"
                        disabled={saving}
                        class="rounded-lg bg-action-primary px-4 py-2 text-sm font-medium text-action-text disabled:opacity-50"
                >
                    {saving ? 'Saving...' : 'Create Configuration'}
                </button>
            </div>
        </form>
    {/if}

    <p class="mb-5 text-sm text-content-secondary">
        Operational arrangements associated with this equipment.
    </p>

    {#if loading}
        <p class="text-sm text-content-secondary">
            Loading configurations...
        </p>
    {:else if error}
        <div>
            <p role="alert" class="text-sm text-red-400">{error}</p>
            <button
                    type="button"
                    onclick={loadConfigurations}
                    class="mt-2 text-sm text-action-accent hover:underline"
            >
                Retry
            </button>
        </div>
    {:else if configurations.length === 0}
        <p class="text-sm text-content-secondary">
            No configurations registered for this equipment.
        </p>

    {:else}
        <div class="space-y-3">
            {#each configurations as configuration (configuration.id)}
                <div class="rounded-lg border border-border-strong bg-surface-elevated/50 p-4">
                    <div class="flex items-center justify-between gap-4">
                        <p class="font-medium text-white">
                            {configuration.name}
                        </p>

                        <div class="flex flex-wrap items-center gap-3">
                        <span
                                class={configuration.active
                                ? 'rounded-full bg-emerald-900/50 px-3 py-1 text-xs text-emerald-300'
                                : 'rounded-full bg-surface-hover px-3 py-1 text-xs text-content-secondary'}
                        >
                            {configuration.active ? 'Active' : 'Inactive'}
                        </span>

                            <button
                                    type="button"
                                    onclick={() => toggleConfigurationCapabilities(configuration.id)}
                                    class="rounded-full border border-slate-600 px-3 py-1.5 text-xs text-content-primary hover:bg-surface-hover"
                            >
                                {expandedConfigurationId === configuration.id
                                    ? 'Hide Capabilities'
                                    : 'Capabilities'}
                            </button>

                            <button
                                    type="button"
                                    onclick={() => handleEdit(configuration)}
                                    class="text-sm text-action-accent hover:underline"
                            >
                                Edit
                            </button>
                        </div>
                    </div>

                    {#if expandedConfigurationId === configuration.id}
                        <div class="mt-4 border-t border-border-strong pt-4">
                            <h5 class="mb-3 text-sm font-medium text-white">
                                Configuration Capabilities
                            </h5>

                            {#if capabilitiesLoading}
                                <p class="text-sm text-content-secondary">
                                    Loading capabilities...
                                </p>
                            {:else}
                                <div class="flex flex-wrap gap-2">
                                    {#each EQUIPMENT_CAPABILITIES as capability}
                                        <button
                                                type="button"
                                                onclick={() => toggleCapability(configuration.id, capability)}
                                                disabled={capabilitiesSaving}
                                                aria-pressed={configurationCapabilities.includes(capability)}
                                                class={configurationCapabilities.includes(capability)
                                            ? 'rounded-full border border-action-primary bg-action-muted px-3 py-1.5 text-xs text-action-accent disabled:opacity-50'
                                            : 'rounded-full border border-slate-600 px-3 py-1.5 text-xs text-content-secondary hover:bg-surface-hover disabled:opacity-50'}
                                        >
                                            {capability.replaceAll('_', ' ')}
                                        </button>
                                    {/each}
                                </div>

                                <p class="mt-3 text-xs text-content-secondary">
                                    Select a capability to assign it.
                                    Select it again to remove it.
                                </p>
                            {/if}

                            {#if capabilitiesError}
                                <p role="alert" class="mt-3 text-sm text-red-400">
                                    {capabilitiesError}
                                </p>
                            {/if}
                        </div>
                    {/if}
                        <div class="mt-4 border-t border-border-strong pt-4">
                            <div class="flex flex-wrap items-center justify-between gap-3">
                                <div>
                                    <p class="text-sm font-medium text-white">
                                        Weight Adjustment
                                    </p>
                                    <p class="mt-1 text-xs text-content-secondary">
                                        {configuration.weightAdjustmentGrams === null
                                            ? 'Not configured'
                                            : `${configuration.weightAdjustmentGrams / 1000} kg`}
                                    </p>
                                </div>

                                <div class="mt-4 border-t border-border-strong pt-4">
                                    <div class="flex flex-wrap items-center justify-between gap-3">
                                        <div>
                                            <p class="text-sm font-medium text-white">
                                                Calculated Operating Weights
                                            </p>
                                            <p class="mt-1 text-xs text-content-secondary">
                                                Effective empty weight and available payload
                                            </p>
                                        </div>

                                        {#if configuration.active}
                                            <button
                                                    type="button"
                                                    onclick={() => toggleOperatingWeights(configuration)}
                                                    class="rounded-full border border-slate-600 px-3 py-1.5 text-xs text-content-primary hover:bg-surface-hover"
                                            >
                                                {operatingWeightsId === configuration.id
                                                    ? 'Hide Weights'
                                                    : 'View Weights'}
                                            </button>
                                        {:else}
            <span class="text-xs text-content-secondary">
                Activate configuration to calculate
            </span>
                                        {/if}
                                    </div>

                                    {#if operatingWeightsId === configuration.id && configuration.active}
                                        <div class="mt-4 rounded-lg bg-surface-base/60 p-4">
                                            {#if operatingWeightsLoading}
                                                <p class="text-sm text-content-secondary">
                                                    Calculating operating weights...
                                                </p>
                                            {:else if operatingWeightsError}
                                                <p role="alert" class="text-sm text-amber-400">
                                                    {operatingWeightsError}
                                                </p>
                                            {:else if operatingWeights}
                                                <div class="grid gap-4 sm:grid-cols-2">
                                                    <div>
                                                        <p class="text-xs text-content-secondary">
                                                            Effective Empty Weight
                                                        </p>
                                                        <p class="mt-1 text-lg font-semibold text-white">
                                                            {formatOperatingWeight(
                                                                operatingWeights.effectiveEmptyWeightGrams
                                                            )}
                                                        </p>
                                                    </div>

                                                    <div>
                                                        <p class="text-xs text-content-secondary">
                                                            Available Payload
                                                        </p>
                                                        <p class="mt-1 text-lg font-semibold text-emerald-300">
                                                            {formatOperatingWeight(
                                                                operatingWeights.availablePayloadGrams
                                                            )}
                                                        </p>
                                                    </div>
                                                </div>

                                                <p class="mt-3 text-xs text-content-muted">
                                                    Calculated values. Baseline specifications remain unchanged.
                                                </p>
                                            {/if}
                                        </div>
                                    {/if}
                                </div>
                                {#if editingWeightId !== configuration.id}
                                    <button
                                            type="button"
                                            onclick={() => startWeightEdit(configuration)}
                                            class="rounded-full border border-slate-600 px-3 py-1.5 text-xs text-content-primary hover:bg-surface-hover"
                                    >
                                        {configuration.weightAdjustmentGrams === null
                                            ? 'Set Adjustment'
                                            : 'Edit Adjustment'}
                                    </button>
                                {/if}
                            </div>

                            {#if editingWeightId === configuration.id}
                                <div class="mt-4 space-y-3">
                                    <label
                                            for="configuration-weight-kg"
                                            class="block text-sm text-content-secondary"
                                    >
                                        Adjustment (kg)
                                    </label>

                                    <input
                                            id="configuration-weight-kg"
                                            type="number"
                                            step="0.001"
                                            bind:value={weightAdjustmentKg}
                                            placeholder="e.g. 25 or -10"
                                            class="w-full rounded-lg border border-border-strong bg-surface-base px-4 py-3 text-white"
                                    />

                                    <p class="text-xs text-content-secondary">
                                        Positive values add weight; negative values reduce weight.
                                        This does not change the equipment's baseline specifications.
                                    </p>

                                    {#if weightError}
                                        <p role="alert" class="text-sm text-red-400">
                                            {weightError}
                                        </p>
                                    {/if}

                                    <div class="flex flex-wrap gap-2">
                                        <button
                                                type="button"
                                                onclick={() => saveWeightAdjustment(configuration)}
                                                disabled={weightSaving}
                                                class="rounded-full bg-action-primary px-4 py-2 text-sm font-medium text-action-text disabled:opacity-50"
                                        >
                                            {weightSaving ? 'Saving...' : 'Save Adjustment'}
                                        </button>

                                        {#if configuration.weightAdjustmentGrams !== null}
                                            <button
                                                    type="button"
                                                    onclick={() => clearWeightAdjustment(configuration)}
                                                    disabled={weightSaving}
                                                    class="rounded-full border border-amber-700 px-4 py-2 text-sm text-amber-400 disabled:opacity-50"
                                            >
                                                Clear Adjustment
                                            </button>
                                        {/if}

                                        <button
                                                type="button"
                                                onclick={cancelWeightEdit}
                                                disabled={weightSaving}
                                                class="rounded-full border border-border-strong px-4 py-2 text-sm text-content-secondary disabled:opacity-50"
                                        >
                                            Cancel
                                        </button>
                                    </div>
                                </div>
                            {/if}
                        </div>


                </div>
            {/each}
        </div>
    {/if}


    {#if editingConfigurationId}
        <form
                onsubmit={handleUpdate}
                class="mb-6 rounded-lg border border-border-strong bg-surface-elevated/50 p-5"
        >
            <div class="mb-5 flex items-center justify-between">
                <h5 class="font-medium text-white">
                    Edit Configuration
                </h5>

                <button
                        type="button"
                        onclick={cancelEdit}
                        disabled={saving}
                        aria-label="Close edit form"
                        class="text-content-secondary hover:text-white disabled:opacity-50"
                >
                    ✕
                </button>
            </div>

            <fieldset disabled={saving}>
                <label
                        for="edit-configuration-name"
                        class="mb-2 block text-sm text-content-secondary"
                >
                    Configuration Name
                </label>

                <input
                        id="edit-configuration-name"
                        type="text"
                        bind:value={configurationName}
                        required
                        maxlength="255"
                        class="mb-5 w-full rounded-lg border border-border-strong bg-surface-base px-4 py-3 text-white"
                />

                <label class="flex items-center gap-3 text-sm text-content-primary">
                    <input
                            type="checkbox"
                            bind:checked={configurationActive}
                            class="h-4 w-4 accent-action-primary"
                    />
                    Active configuration
                </label>
            </fieldset>

            {#if saveError}
                <p role="alert" class="mt-4 text-sm text-red-400">
                    {saveError}
                </p>
            {/if}

            <div class="mt-6 flex justify-end gap-3">
                <button
                        type="button"
                        onclick={cancelEdit}
                        disabled={saving}
                        class="rounded-lg border border-border-strong px-4 py-2 text-sm text-content-secondary disabled:opacity-50"
                >
                    Cancel
                </button>

                <button
                        type="submit"
                        disabled={saving}
                        class="rounded-lg bg-action-primary px-4 py-2 text-sm font-medium text-action-text disabled:opacity-50"
                >
                    {saving ? 'Saving...' : 'Save Changes'}
                </button>
            </div>
        </form>
    {/if}

</section>
