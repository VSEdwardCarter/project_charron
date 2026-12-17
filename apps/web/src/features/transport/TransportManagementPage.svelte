<script lang="ts">

    import ShipmentsPage from './ShipmentsPage.svelte'
    import LocationsPage from './LocationsPage.svelte'

    interface Props {
        canManageShipments: boolean
        canManageLocations: boolean
    }

    type TransportSection =
        | 'shipments'
        | 'locations'

    let {
        canManageShipments,
        canManageLocations
    }: Props = $props()

    let activeSection =
        $state<TransportSection>('shipments')

    const sections: {
        id: TransportSection
        label: string
    }[] = [
        {
            id: 'shipments',
            label: 'Shipments'
        },
        {
            id: 'locations',
            label: 'Locations'
        }
    ]

</script>

<div class="space-y-6">

    <nav
            aria-label="Transport Management navigation"
            class="flex flex-wrap gap-2
               border-b border-border-default pb-4"
    >

        {#each sections as section (section.id)}

            <button
                    type="button"
                    onclick={() => activeSection = section.id}
                    aria-pressed={activeSection === section.id}
                    class={[
                    'rounded-lg px-4 py-2.5 text-sm',
                    'font-medium transition-colors',
                    activeSection === section.id
                        ? 'bg-action-primary text-action-text'
                        : 'text-content-secondary hover:bg-surface-hover hover:text-white'
                ].join(' ')}
            >
                {section.label}
            </button>

        {/each}

    </nav>

    {#if activeSection === 'shipments'}

        <ShipmentsPage
                canManage={canManageShipments}
        />

    {:else if activeSection === 'locations'}

        <LocationsPage
                canManage={canManageLocations}
        />

    {/if}

</div>