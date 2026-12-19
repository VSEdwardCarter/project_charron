<script lang="ts">
    import HandlingDurationProfileSettings
        from './HandlingDurationProfileSettings.svelte'

    import LocationsPage
        from './LocationsPage.svelte'

    interface Props {
        canManage: boolean
    }

    let { canManage }: Props = $props()

    type Scope = 'organization' | 'location'

    let activeScope = $state<Scope>('organization')

    const scopes: {
        id: Scope
        label: string
    }[] = [
        {
            id: 'organization',
            label: 'Organization defaults'
        },
        {
            id: 'location',
            label: 'Location overrides'
        }
    ]
</script>

<div class="space-y-6">

    <nav
            aria-label="Handling duration configuration"
            class="flex flex-wrap gap-2
               border-b border-border-default pb-4"
    >

        {#each scopes as scope (scope.id)}

            <button
                    type="button"
                    onclick={() => activeScope = scope.id}
                    aria-pressed={activeScope === scope.id}
                    class={[
                    'rounded-lg px-4 py-2.5 text-sm',
                    'font-medium transition-colors',
                    activeScope === scope.id
                        ? 'bg-action-primary text-action-text'
                        : 'text-content-secondary hover:bg-surface-hover'
                ].join(' ')}
            >
                {scope.label}
            </button>

        {/each}

    </nav>

    {#if activeScope === 'organization'}

        <HandlingDurationProfileSettings
                {canManage}
        />

    {:else}

        <LocationsPage
                canManage={false}
                canManageHandlingProfiles={canManage}
                profileMode={true}
        />

    {/if}

</div>