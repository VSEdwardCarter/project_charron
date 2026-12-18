<script lang="ts">
    import {
        navigation,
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
</script>

<aside
        class={drawer
            ? 'w-full bg-surface-panel p-4'
            : 'hidden w-60 shrink-0 border-r border-border-default bg-surface-panel p-4 lg:block'}
>
    <nav
            aria-label="Main navigation"
            class="space-y-2"
    >
        {#each navigation as item (item.id)}
            <button
                    type="button"
                    onclick={() => onNavigate(item.id)}
                    aria-current={
                    activeSection === item.id
                        ? 'page'
                        : undefined
                }
                    class={[
                    'flex w-full items-center justify-between',
                    'gap-2 rounded-lg px-4 py-3 text-left',
                    'text-sm font-medium transition-colors',
                    activeSection === item.id
                        ? 'bg-action-primary text-action-text'
                        : 'text-content-secondary hover:bg-surface-hover hover:text-content-primary'
                ].join(' ')}
            >
                <span>{item.label}</span>

                {#if item.badge}
                    <span
                            class={[
                            'rounded-md px-2 py-0.5',
                            'text-[10px] font-semibold tracking-wide',
                            activeSection === item.id
                                ? 'bg-brand-navy/20 text-action-text'
                                : 'bg-action-muted text-action-accent'
                        ].join(' ')}
                    >
                        {item.badge}
                    </span>
                {/if}

            </button>
        {/each}
    </nav>
</aside>