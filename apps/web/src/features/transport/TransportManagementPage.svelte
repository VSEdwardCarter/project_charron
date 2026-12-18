<script lang="ts">

    import ShipmentsPage from './ShipmentsPage.svelte'
    import LocationsPage from './LocationsPage.svelte'
    import GeographicCompatibilitySettings from './GeographicCompatibilitySettings.svelte'

    interface Props {
        canManageShipments: boolean
        canManageLocations: boolean
        canManageGeographicPolicy: boolean
        canManageHandlingProfiles: boolean
    }

    type TransportSection =
        | 'shipments'
        | 'locations'
        | 'geographic-compatibility'

    let {
        canManageShipments,
        canManageLocations,
        canManageGeographicPolicy,
        canManageHandlingProfiles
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
        },
        {
            id: 'geographic-compatibility',
            label: 'Geographic Compatibility'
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
                canManageHandlingProfiles={canManageHandlingProfiles}
        />

    {:else if activeSection === 'geographic-compatibility'}

        <GeographicCompatibilitySettings
                canManage={canManageGeographicPolicy}
        />

    {/if}

</div>