
<script lang="ts">
    import { onMount } from 'svelte'

    import {
        getEquipmentCargoSpaces,
        createEquipmentCargoSpace,
        cargoSpaceTypeLabels,
        type CargoSpaceType,
        type EquipmentCargoSpace,
        type CreateEquipmentCargoSpaceInput,
    } from '../../lib/api/equipmentCargoSpaces'
    import CargoSpace3D from '../loading/CargoSpace3D.svelte'
    import type { CargoPlacement3D } from '../../lib/models/cargoPlacement'
    import LoadingPreview3D from '../loading/LoadingPreview3D.svelte'
    interface Props {
        equipmentId: string
    }

    let { equipmentId }: Props = $props()

    const MM_PER_FOOT = 304.8

    let spaces = $state<EquipmentCargoSpace[]>([])
    let loading = $state(true)
    let saving = $state(false)
    let error = $state<string | null>(null)
    let formError = $state<string | null>(null)
    let showForm = $state(false)

    let name = $state('')
    let type = $state<CargoSpaceType>('ENCLOSED')
    let length = $state<number | undefined>(undefined)
    let width = $state<number | undefined>(undefined)
    let height = $state<number | undefined>(undefined)

    function createDemoPlacements(
        cargoSpaceId: string
    ): CargoPlacement3D[] {
        return [
            {
                cargoId: 'demo-generator',
                cargoSpaceId,
                unitIndex: 0,
                xMm: 0,
                yMm: 0,
                zMm: 0,
                orientation: 'ORIGINAL',
                lengthMm: 1200,
                widthMm: 800,
                heightMm: 1000,
                label: 'Demo Generator'
            },
            {
                cargoId: 'demo-generator',
                cargoSpaceId,
                unitIndex: 1,
                xMm: 1200,
                yMm: 0,
                zMm: 0,
                orientation: 'ORIGINAL',
                lengthMm: 1200,
                widthMm: 800,
                heightMm: 1000,
                label: 'Demo Generator'
            },
            {
                cargoId: 'demo-crate',
                cargoSpaceId,
                unitIndex: 0,
                xMm: 2400,
                yMm: 0,
                zMm: 0,
                orientation: 'ORIGINAL',
                lengthMm: 600,
                widthMm: 600,
                heightMm: 600,
                label: 'Demo Supply Crate'
            }
        ]
    }


    onMount(() => {
        void loadSpaces()
    })

    async function loadSpaces(): Promise<void> {
        loading = true
        error = null

        try {
            spaces = await getEquipmentCargoSpaces(equipmentId)
        } catch (err) {
            error = err instanceof Error
                ? err.message
                : 'Unable to load cargo spaces.'
        } finally {
            loading = false
        }
    }

    function feetToMm(
        value: number | undefined,
        field: string
    ): number {

        if (value === undefined ||
            !Number.isFinite(value) ||
            value <= 0) {

            throw new Error(
                `${field} must be greater than zero.`
            )
        }

        const millimeters = Math.round(value * MM_PER_FOOT)

        if (!Number.isSafeInteger(millimeters) ||
            millimeters <= 0) {

            throw new Error(
                `${field} is outside the supported range.`
            )
        }

        return millimeters
    }

    function formatFeet(mm: number): string {
        return (mm / MM_PER_FOOT).toFixed(2)
    }

    function formatVolume(space: EquipmentCargoSpace): string {
        if (space.usableHeightMm === null) {
            return 'Not defined'
        }

        const cubicMeters =
            (space.usableLengthMm / 1000) *
            (space.usableWidthMm / 1000) *
            (space.usableHeightMm / 1000)

        return `${cubicMeters.toFixed(2)} m³`
    }

    function resetForm(): void {
        name = ''
        type = 'ENCLOSED'
        length = undefined
        width = undefined
        height = undefined
        formError = null
    }

    async function handleSubmit(event: SubmitEvent): Promise<void> {
        event.preventDefault()

        if (saving) return

        formError = null

        try {
            if (!name.trim()) {
                throw new Error('Cargo space name is required.')
            }

            const usableLengthMm =
                feetToMm(length, 'Usable length')

            const usableWidthMm =
                feetToMm(width, 'Usable width')

            const usableHeightMm = height === undefined
                ? null
                : feetToMm(height, 'Usable height')
            
            if (type === 'ENCLOSED' &&
                usableHeightMm === null) {
                throw new Error(
                    'Enclosed cargo spaces require usable height.'
                )
            }

            const data: CreateEquipmentCargoSpaceInput = {
                name: name.trim(),
                type,
                usableLengthMm,
                usableWidthMm,
                usableHeightMm,
            }

            saving = true

            await createEquipmentCargoSpace(
                equipmentId,
                data
            )

            await loadSpaces()

            resetForm()
            showForm = false

        } catch (err) {
            formError = err instanceof Error
                ? err.message
                : 'Unable to save cargo space.'
        } finally {
            saving = false
        }
    }
</script>

<div class="space-y-6">

    <div class="flex flex-wrap items-center justify-between gap-4">
        <div>
            <h3 class="text-lg font-semibold text-white">
                Equipment Cargo Spaces
            </h3>

            <p class="mt-1 text-sm text-content-secondary">
                Usable loading dimensions, separate from
                exterior equipment specifications.
            </p>
        </div>

        {#if !showForm}
            <button
                    type="button"
                    onclick={() => showForm = true}
                    class="rounded-lg bg-action-primary px-4 py-2 text-sm
                       font-medium text-action-text hover:bg-action-accent"
            >
                + Add Cargo Space
            </button>
        {/if}
    </div>

    {#if loading}
        <p class="text-sm text-content-secondary">
            Loading cargo spaces...
        </p>

    {:else if error}
        <div role="alert" class="rounded-lg border border-red-800 p-4">
            <p class="text-sm text-red-400">{error}</p>

            <button
                    type="button"
                    onclick={loadSpaces}
                    class="mt-3 text-sm text-emerald-400"
            >
                Retry
            </button>
        </div>

    {:else if spaces.length === 0}
        <div class="rounded-lg border border-dashed
                    border-border-strong p-8 text-center">
            <p class="text-content-secondary">
                No cargo spaces recorded for this equipment.
            </p>

            <p class="mt-2 text-sm text-content-muted">
                Add usable cargo dimensions to support
                future load planning.
            </p>
        </div>


    {:else}
        <div class="grid min-w-0 grid-cols-1 gap-4">
            {#each spaces as space (space.id)}
                <div class="min-w-0 w-full overflow-hidden rounded-xl border border-border-strong bg-surface-base p-5">

                    <h4 class="font-semibold text-white">
                        {space.name}
                    </h4>

                    <p class="mt-1 text-sm text-emerald-400">
                        {cargoSpaceTypeLabels[space.type]}
                    </p>

                    <div class="mt-5 grid grid-cols-2 gap-4 text-sm">
                        <div>
                            <p class="text-content-muted">Usable length</p>
                            <p class="text-white">
                                {formatFeet(space.usableLengthMm)} ft
                            </p>
                        </div>

                        <div>
                            <p class="text-content-muted">Usable width</p>
                            <p class="text-white">
                                {formatFeet(space.usableWidthMm)} ft
                            </p>
                        </div>

                        <div>
                            <p class="text-content-muted">Usable height</p>
                            <p class="text-white">
                                {space.usableHeightMm === null
                                    ? 'Not defined'
                                    : `${formatFeet(space.usableHeightMm)} ft`}
                            </p>
                        </div>

                        <div>
                            <p class="text-content-muted">Nominal volume</p>
                            <p class="text-white">
                                {formatVolume(space)}
                            </p>
                        </div>
                    </div>

                    <!-- 3D visualization -->
                    {#if space.usableHeightMm !== null}
                        <div class="mt-6 border-t border-border-strong pt-4">
                            <h4 class="mb-3 font-semibold text-white">
                                3D Cargo Space
                            </h4>



                            <LoadingPreview3D
                                    cargoSpaceId={space.id}
                                    lengthMm={space.usableLengthMm}
                                    widthMm={space.usableWidthMm}
                                    heightMm={space.usableHeightMm}
                            />

                        </div>
                    {/if}

                </div>
            {/each}
        </div>
    {/if}


    {#if showForm}
        <form
                onsubmit={handleSubmit}
                class="rounded-xl border border-border-strong
                   bg-surface-base p-6"
        >
            <h4 class="mb-5 font-semibold text-white">
                Register Cargo Space
            </h4>

            <fieldset disabled={saving} class="space-y-5">
                <div>
                    <label
                            for="cargo-space-name"
                            class="mb-2 block text-sm text-content-secondary"
                    >
                        Name
                    </label>

                    <input
                            id="cargo-space-name"
                            type="text"
                            maxlength="150"
                            bind:value={name}
                            class="w-full rounded-lg border border-border-strong
                               bg-surface-panel px-3 py-2 text-white"
                            placeholder="Main Cargo Compartment"
                    />
                </div>

                <div>
                    <label
                            for="cargo-space-type"
                            class="mb-2 block text-sm text-content-secondary"
                    >
                        Cargo Space Type
                    </label>

                    <select
                            id="cargo-space-type"
                            bind:value={type}
                            class="w-full rounded-lg border border-border-strong
                               bg-surface-panel px-3 py-2 text-white"
                    >
                        <option value="ENCLOSED">Enclosed</option>
                        <option value="OPEN_DECK">Open Deck</option>
                    </select>
                </div>

                <div class="grid gap-4 sm:grid-cols-3">
                    <div>
                        <label
                                for="cargo-length"
                                class="mb-2 block text-sm text-content-secondary"
                        >
                            Usable Length (ft)
                        </label>

                        <input
                                id="cargo-length"
                                type="number"
                                min="0"
                                step="any"
                                bind:value={length}
                                class="w-full rounded-lg border border-border-strong
                                   bg-surface-panel px-3 py-2 text-white"
                        />
                    </div>

                    <div>
                        <label
                                for="cargo-width"
                                class="mb-2 block text-sm text-content-secondary"
                        >
                            Usable Width (ft)
                        </label>

                        <input
                                id="cargo-width"
                                type="number"
                                min="0"
                                step="any"
                                bind:value={width}
                                class="w-full rounded-lg border border-border-strong
                                   bg-surface-panel px-3 py-2 text-white"
                        />
                    </div>

                    <div>
                        <label
                                for="cargo-height"
                                class="mb-2 block text-sm text-content-secondary"
                        >
                            Usable Height (ft)
                        </label>

                        <input
                                id="cargo-height"
                                type="number"
                                min="0"
                                step="any"
                                bind:value={height}
                                class="w-full rounded-lg border border-border-strong
                                   bg-surface-panel px-3 py-2 text-white"
                        />
                    </div>
                </div>

                <p class="text-xs text-content-secondary">
                    Enclosed spaces require all three dimensions.
                    Open decks may leave height unspecified.
                    Measurements are stored in millimeters.
                </p>
            </fieldset>

            {#if formError}
                <p role="alert" class="mt-4 text-sm text-red-400">
                    {formError}
                </p>
            {/if}

            <div class="mt-6 flex justify-end gap-3">
                <button
                        type="button"
                        disabled={saving}
                        onclick={() => {
                        resetForm()
                        showForm = false
                    }}
                        class="rounded-lg border border-border-strong
                           px-4 py-2 text-sm text-content-secondary
                           hover:bg-surface-elevated"
                >
                    Cancel
                </button>

                <button
                        type="submit"
                        disabled={saving}
                        class="rounded-lg bg-action-primary px-4 py-2
                           text-sm font-medium text-action-text
                           hover:bg-action-accent disabled:opacity-50"
                >
                    {saving ? 'Saving...' : 'Save Cargo Space'}
                </button>
            </div>
        </form>
    {/if}
</div>
