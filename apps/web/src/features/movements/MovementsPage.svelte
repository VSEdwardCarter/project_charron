
<script lang="ts">
    import {
        type Movement
    } from '../../lib/api/movements'

    import MovementList
        from './MovementList.svelte'

    import MovementCreationForm
        from './MovementCreationForm.svelte'

    import MovementWorkspace
        from './MovementWorkspace.svelte'

    interface Props {
        dispatchMode?: boolean
    }

    let { dispatchMode = false }: Props = $props()

    let selectedMovement: Movement | null = $state(null)
    let movementRefreshKey = $state(0)

    function handleMovementCreated(): void {
        selectedMovement = null
        movementRefreshKey++
    }

    function openMovement(movement: Movement): void {
        selectedMovement = movement
    }

    function closeWorkspace(): void {
        selectedMovement = null

        // Refresh the movement list when returning.
        movementRefreshKey++
    }

    function handleMovementUpdated(
        updated: Movement
    ): void {

        if (
            selectedMovement === null ||
            selectedMovement.id !== updated.id
        ) {
            return
        }

        selectedMovement = updated
    }
</script>

{#if selectedMovement}

    <!-- Dedicated Movement Workspace -->

    {#key selectedMovement.id}
        <MovementWorkspace
                movement={selectedMovement}
                {dispatchMode}
                onBack={closeWorkspace}
                onMovementUpdated={handleMovementUpdated}
        />
    {/key}

{:else}

    <!-- Movement List and Creation -->

    <div class="space-y-6">

        <div>
            <h2 class="text-2xl font-semibold text-white">
                {dispatchMode
                    ? 'Dispatch Management'
                    : 'Movement Management'}
            </h2>

            <p class="mt-2 text-sm text-content-secondary">
                {dispatchMode
                    ? 'Review operational readiness and manage authorized movement execution.'
                    : 'Create movements and prepare equipment, loading plans, and manifests.'}
            </p>
        </div>

        <!-- Create Movement -->

        {#if !dispatchMode}

            <MovementCreationForm
                    onCreated={handleMovementCreated}
            />

            <hr class="border-border-default" />

        {/if}

        <!-- Browse Movements -->

        {#key movementRefreshKey}
            <MovementList
                    {dispatchMode}
                    onSelectMovement={openMovement}
            />
        {/key}

    </div>

{/if}
