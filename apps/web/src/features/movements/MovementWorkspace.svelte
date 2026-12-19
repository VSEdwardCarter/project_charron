<script lang="ts">
    import type { Movement }
        from '../../lib/api/movements'

    import MovementEquipmentAssignment
        from './MovementEquipmentAssignment.svelte'

    import DispatchAssessmentPanel
        from './DispatchAssessmentPanel.svelte'

    import MovementLoadingSection
        from './MovementLoadingSection.svelte'

    import MovementManifestPanel
        from './MovementManifestPanel.svelte'

    import MovementQualityVerificationPanel
        from './MovementQualityVerificationPanel.svelte'

    import MovementDispatchAuthorizationPanel
        from './MovementDispatchAuthorizationPanel.svelte'

    import MovementLifecyclePanel
        from './MovementLifecyclePanel.svelte'

    // ========================================================
    // Workspace navigation
    // ========================================================

    type WorkspaceTab =
        | 'overview'
        | 'equipment'
        | 'loading'
        | 'manifests'
        | 'quality'
        | 'authorization'
        | 'execution'

    interface Props {

        movement: Movement

        dispatchMode?: boolean

        onBack: () => void

        onMovementUpdated: (updated: Movement) => void
    }

    let {
        movement,
        dispatchMode = false,
        onBack,
        onMovementUpdated
    }: Props = $props()

    let activeTab: WorkspaceTab = $state('overview')

    const allTabs: {
        id: WorkspaceTab
        label: string
    }[] = [
        {
            id: 'overview',
            label: 'Overview'
        },
        {
            id: 'equipment',
            label: 'Equipment'
        },
        {
            id: 'loading',
            label: 'Loading'
        },
        {
            id: 'manifests',
            label: 'Manifests'
        },
        {
            id: 'quality',
            label: 'Quality Review (QA/QC)'
        },
        {
            id: 'authorization',
            label: 'Dispatch Authorization'
        },
        {
            id: 'execution',
            label: 'Execution'
        }
    ]

    // ========================================================
    // Available workspace destinations
    // ========================================================

    const preparationTabs: WorkspaceTab[] = [
        'overview',
        'equipment',
        'loading',
        'manifests'
    ]

    const dispatchTabs: WorkspaceTab[] = [
        'overview',
        'quality',
        'authorization',
        'execution'
    ]

    let tabs = $derived(
        allTabs.filter(tab =>
            (dispatchMode ? dispatchTabs : preparationTabs)
                .includes(tab.id)
        )
    )

    // ========================================================
    // Movement state propagation
    // ========================================================

    function handleMovementUpdated(
        updated: Movement
    ): void {

        if (updated.id !== movement.id) {

            return
        }

        onMovementUpdated(updated)
    }

    // ========================================================
    // Formatting
    // ========================================================

    function formatDate(value: string): string {

        return new Date(value).toLocaleString()
    }
</script>

<div class="space-y-6">

    <!-- Workspace Header -->

    <div class="flex flex-wrap items-start
                justify-between gap-4">

        <div class="space-y-2">

            <button
                    type="button"
                    onclick={onBack}
                    class="text-sm text-action-accent
                       hover:text-brand-platinum"
            >
                {dispatchMode
                    ? '← Back to Dispatch'
                    : '← Back to Movements'}
            </button>

            <h2 class="text-2xl font-semibold text-white">

                {movement.reference}

            </h2>

            <p class="text-sm text-content-secondary">

                {movement.origin}
                →
                {movement.destination}

            </p>

        </div>

        <span class="rounded-lg border border-border-strong
                     bg-surface-panel px-3 py-1.5
                     text-xs font-medium text-content-primary">

            {movement.status.replaceAll('_', ' ')}

        </span>

    </div>

    <!-- Workspace Navigation -->

    <nav
            aria-label={dispatchMode
                ? 'Dispatch workspace'
                : 'Movement preparation workspace'}
            class="flex flex-wrap gap-2 border-b
               border-border-default pb-3"
    >

        {#each tabs as tab (tab.id)}

            <button
                    type="button"
                    onclick={() => activeTab = tab.id}
                    aria-current={
                    activeTab === tab.id
                        ? 'page'
                        : undefined
                }
                    class="rounded-lg px-4 py-2
                       text-sm font-medium transition-colors
                       {activeTab === tab.id
                           ? 'bg-action-primary text-action-text'
                           : 'bg-surface-panel text-content-secondary hover:bg-surface-elevated hover:text-action-text'}"
            >

                {tab.label}

            </button>

        {/each}

    </nav>

    <!-- Movement Overview -->

    {#if activeTab === 'overview'}

        <section class="space-y-5">

            <div class="rounded-xl border border-border-default
                        bg-surface-panel p-5">

                <h3 class="text-lg font-semibold text-white">

                    {dispatchMode
                        ? 'Dispatch Overview'
                        : 'Movement Overview'}

                </h3>

                <dl class="mt-4 grid gap-5
                           md:grid-cols-2">

                    <div>

                        <dt class="text-xs text-content-secondary">
                            Origin
                        </dt>

                        <dd class="mt-1 text-sm text-white">
                            {movement.origin}
                        </dd>

                    </div>

                    <div>

                        <dt class="text-xs text-content-secondary">
                            Destination
                        </dt>

                        <dd class="mt-1 text-sm text-white">
                            {movement.destination}
                        </dd>

                    </div>

                    <div>

                        <dt class="text-xs text-content-secondary">
                            Planned Departure
                        </dt>

                        <dd class="mt-1 text-sm text-white">
                            {formatDate(movement.plannedDeparture)}
                        </dd>

                    </div>

                    <div>

                        <dt class="text-xs text-content-secondary">
                            Planned Arrival
                        </dt>

                        <dd class="mt-1 text-sm text-white">
                            {formatDate(movement.plannedArrival)}
                        </dd>

                    </div>

                </dl>

            </div>

            {#if dispatchMode}

                {#key movement.id}

                    <DispatchAssessmentPanel
                            movementId={movement.id}
                            movementReference={movement.reference}
                    />

                {/key}

            {/if}

        </section>

    {:else if activeTab === 'equipment'}

        <!-- Equipment Assignments -->

        <section class="rounded-xl border border-border-default
                        bg-surface-panel p-5">

            {#key movement.id}

                <MovementEquipmentAssignment
                        movementId={movement.id}
                />

            {/key}

        </section>

    {:else if activeTab === 'loading'}

        <!-- Movement Loading -->

        <section class="space-y-5">

            {#key movement.id}

                <MovementLoadingSection
                        movementId={movement.id}
                        movementReference={movement.reference}
                />

            {/key}

        </section>

    {:else if activeTab === 'manifests'}

        <!-- Movement Manifests -->

        {#key movement.id}

            <MovementManifestPanel
                    movementId={movement.id}
                    movementReference={movement.reference}
            />

        {/key}

    {:else if activeTab === 'quality'}

        <!-- Operational QA/QC -->

        {#key movement.id}

            <MovementQualityVerificationPanel
                    movementId={movement.id}
            />

        {/key}

    {:else if activeTab === 'authorization'}

        <!-- Dispatch Authorization -->

        {#key movement.id}

            <MovementDispatchAuthorizationPanel
                    movementId={movement.id}
            />

        {/key}

    {:else if activeTab === 'execution'}

        <!-- Movement Lifecycle Execution -->

        {#key movement.id}

            <MovementLifecyclePanel
                    movement={movement}
                    onMovementUpdated={handleMovementUpdated}
            />

        {/key}

    {/if}

</div>