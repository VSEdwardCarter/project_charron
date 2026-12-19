<script lang="ts">
    import { untrack } from 'svelte'
    import {
        navigationGroups,
        type Section
    } from '../../navigation/sections'

    interface Props {
        activeSection: Section
        onNavigate: (section: Section) => void
        drawer?: boolean
    }

    let {
        activeSection,
        onNavigate,
        drawer = false
    }: Props = $props()

    let collapsedGroups = $state<number[]>([])
    let collapsedItems = $state<Section[]>(['fleet', 'cargo'])

    function toggleItem(section: Section): void {

        collapsedItems = collapsedItems.includes(section)
            ? collapsedItems.filter(item => item !== section)
            : [...collapsedItems, section]
    }


    function toggleGroup(index: number): void {

        collapsedGroups = collapsedGroups.includes(index)
            ? collapsedGroups.filter(item => item !== index)
            : [...collapsedGroups, index]
    }

    // Reveal the active destination when navigation occurs
    // from another part of the application.
    $effect(() => {

        const index = navigationGroups.findIndex(group =>
            group.items.some(item =>
                item.id === activeSection ||
                item.children?.some(child => child.id === activeSection)
            )
        )

        if (index >= 0) {

            const parent = navigationGroups[index]?.items.find(item =>
                item.children?.some(child => child.id === activeSection)
            )

            untrack(() => {

                if (parent) {
                    collapsedItems = collapsedItems.filter(
                        item => item !== parent.id
                    )
                }

                collapsedGroups = collapsedGroups.filter(
                    item => item !== index
                )
            })
        }
    })

</script>

<aside
        class={drawer
            ? 'w-full bg-surface-panel p-4'
            : 'hidden w-60 shrink-0 border-r border-border-default bg-surface-panel p-4 lg:block'}
>
    <nav
        aria-label="Main navigation"
        class="space-y-5"
>
    {#each navigationGroups as group, index (index)}

        <div class="space-y-1">

            {#if group.label}

                <button
                        type="button"
                        onclick={() => toggleGroup(index)}
                        aria-expanded={!collapsedGroups.includes(index)}
                        aria-controls={`${drawer ? 'mobile' : 'desktop'}-group-${index}`}
                        class="flex w-full items-center justify-between
                               gap-2 border-b border-border-strong
                               px-2 pb-2 text-left text-base font-bold
                               tracking-tight text-content-primary
                               hover:text-action-accent"
                >
                    <span>{group.label}</span>

                    <span
                        aria-hidden="true"
                        class="text-xs text-content-secondary"
                    >
                        {collapsedGroups.includes(index) ? '▸' : '▾'}
                    </span>

                </button>

                <div
                        id={`${drawer ? 'mobile' : 'desktop'}-group-${index}`}
                        hidden={collapsedGroups.includes(index)}
                        class="space-y-1 pt-1"
                >

                    {#each group.items as item (item.id)}

                        <div class="space-y-1">

                            <div class="flex items-center gap-1">

                                <button
                                        type="button"
                                        onclick={() => onNavigate(item.id)}
                                        aria-current={activeSection === item.id
                                            ? 'page'
                                            : undefined}
                                        class={[
                                            'min-w-0 flex-1 rounded-lg px-4 py-2.5',
                                            'text-left text-sm font-medium transition-colors',
                                            activeSection === item.id
                                                ? 'bg-action-primary text-action-text'
                                                : 'text-content-secondary hover:bg-surface-hover hover:text-content-primary'
                                        ].join(' ')}
                                >
                                    {item.label}
                                </button>

                                {#if item.children?.length}

                                    <button
                                            type="button"
                                            onclick={() => toggleItem(item.id)}
                                            aria-label={`${item.label} navigation`}
                                            aria-expanded={!collapsedItems.includes(item.id)}
                                            aria-controls={`${drawer ? 'mobile' : 'desktop'}-children-${item.id}`}
                                            class="shrink-0 rounded-lg px-3 py-2.5
                                                   text-content-secondary
                                                   hover:bg-surface-hover hover:text-white"
                                    >
                                        <span aria-hidden="true">
                                            {collapsedItems.includes(item.id) ? '▸' : '▾'}
                                        </span>
                                    </button>

                                {/if}

                            </div>

                            {#if item.children?.length}

                                <div
                                        id={`${drawer ? 'mobile' : 'desktop'}-children-${item.id}`}
                                        hidden={collapsedItems.includes(item.id)}
                                        class="ml-5 space-y-1 border-l
                                               border-border-strong pl-2"
                                >

                                    {#each item.children as child (child.id)}

                                        <button
                                                type="button"
                                                onclick={() => onNavigate(child.id)}
                                                aria-current={activeSection === child.id
                                                    ? 'page'
                                                    : undefined}
                                                class={[
                                                    'w-full rounded-lg px-3 py-2',
                                                    'text-left text-sm transition-colors',
                                                    activeSection === child.id
                                                        ? 'bg-action-primary text-action-text'
                                                        : 'text-content-secondary hover:bg-surface-hover hover:text-content-primary'
                                                ].join(' ')}
                                        >
                                            {child.label}
                                        </button>

                                    {/each}

                                </div>

                            {/if}

                        </div>

                    {/each}

                </div>

            {:else}

                {#each group.items as item (item.id)}

                    <button
                            type="button"
                            onclick={() => onNavigate(item.id)}
                            aria-current={activeSection === item.id
                                ? 'page'
                                : undefined}
                            class={[
                                'w-full border-b border-border-strong',
                                'px-2 pb-2 text-left text-base font-bold',
                                'tracking-tight transition-colors',
                                activeSection === item.id
                                    ? 'text-action-accent'
                                    : 'text-content-primary hover:text-action-accent'
                            ].join(' ')}
                    >
                        {item.label}
                    </button>

                {/each}

            {/if}

        </div>

    {/each}
</nav>
</aside>