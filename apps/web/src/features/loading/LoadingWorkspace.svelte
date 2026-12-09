
<script lang="ts">
    import LoadingPreview3D from './LoadingPreview3D.svelte'
    import LoadingPlanControls from './LoadingPlanControls.svelte'

    interface Props {
        equipmentName: string
        cargoSpaceId: string
        cargoSpaceName: string
        lengthMm: number
        widthMm: number
        heightMm: number
        movementId?: string | null
        movementReference?: string | null
        equipmentId?: string | null
        onBack: () => void
    }

    let {
        equipmentName,
        cargoSpaceId,
        cargoSpaceName,
        lengthMm,
        widthMm,
        heightMm,
        movementId = null,
        movementReference = null,
        equipmentId = null,
        onBack
    }: Props = $props()
</script>

<div class="space-y-6">
    <div class="flex flex-wrap items-center justify-between gap-4">
        <div>
            <h3 class="text-xl font-semibold text-white">
                Loading Workspace
            </h3>

            <p class="mt-1 text-sm text-content-secondary">
                Plan cargo placement and inspect equipment
                loading arrangements.
            </p>

            {#if movementId}
                <p class="mt-2 text-sm text-emerald-400">
                    Movement-connected loading
                </p>
            {:else}
                <p class="mt-2 text-sm text-content-muted">
                    Independent loading preview
                </p>
            {/if}
        </div>

        <button
                type="button"
                onclick={onBack}
                class="rounded-lg border border-border-strong
                   px-4 py-2 text-sm text-content-secondary
                   hover:bg-surface-elevated"
        >
            Back
        </button>
    </div>

    <div class="grid gap-4 lg:grid-cols-3">

        <div
                class="rounded-xl border border-border-default
                   bg-surface-panel p-5 lg:col-span-1"
        >
            <h4 class="font-semibold text-white">
                Equipment Context
            </h4>

            <dl class="mt-4 space-y-3 text-sm">

                {#if movementId}
                    <div>
                        <dt class="text-content-secondary">
                            Movement
                        </dt>

                        <dd class="mt-1 text-white">
                            {movementReference ?? movementId}
                        </dd>
                    </div>
                {/if}

                <div>
                    <dt class="text-content-secondary">
                        Equipment
                    </dt>

                    <dd class="mt-1 text-white">
                        {equipmentName}
                    </dd>
                </div>

                <div>
                    <dt class="text-content-secondary">
                        Cargo Space
                    </dt>

                    <dd class="mt-1 text-white">
                        {cargoSpaceName}
                    </dd>
                </div>

                <div>
                    <dt class="text-content-secondary">
                        Usable Dimensions
                    </dt>

                    <dd class="mt-1 text-white">
                        {lengthMm} × {widthMm} × {heightMm} mm
                    </dd>
                </div>

            </dl>
        </div>

        <div
                class="min-w-0 rounded-xl border border-border-default
                   bg-surface-panel p-5 lg:col-span-2"
        >
            {#if movementId && equipmentId}
                {#key `${movementId}:${equipmentId}:${cargoSpaceId}`}
                    <LoadingPlanControls
                            {movementId}
                            {equipmentId}
                            {cargoSpaceId}
                    />
                {/key}
            {/if}

            {#key `${movementId ?? 'independent'}:${equipmentId ?? 'none'}:${cargoSpaceId}`}
                <LoadingPreview3D
                        {cargoSpaceId}
                        {lengthMm}
                        {widthMm}
                        {heightMm}
                        {movementId}
                        {equipmentId}
                />
            {/key}
        </div>

    </div>
</div>
