<script lang="ts">
    import { navigation, type Section } from '../../navigation/sections'

    interface Props {
        activeSection: Section
        onNavigate: (section: Section) => void
    }

    let { activeSection, onNavigate }: Props = $props()
</script>

<aside
        class="w-60 shrink-0 border-r border-slate-800 bg-slate-900 p-4"
>
    <nav aria-label="Main navigation" class="space-y-2">
        {#each navigation as item (item.id)}
            <button
                    type="button"
                    onclick={() => onNavigate(item.id)}
                    aria-current={activeSection === item.id ? 'page' : undefined}
                    class={[
                    'flex w-full items-center justify-between gap-2 rounded-lg px-4 py-3 text-left text-sm font-medium transition-colors',
                    activeSection === item.id
                        ? 'bg-emerald-600 text-white'
                        : 'text-slate-400 hover:bg-slate-800 hover:text-white',
                ].join(' ')}
            >
                <span>{item.label}</span>

                {#if item.badge}
                    <span
                            class={[
                            'rounded-md px-2 py-0.5 text-[10px] font-semibold tracking-wide',
                            activeSection === item.id
                                ? 'bg-white/20 text-white'
                                : 'bg-emerald-500/15 text-emerald-400',
                        ].join(' ')}
                    >
                        {item.badge}
                    </span>
                {/if}
            </button>
        {/each}
    </nav>
</aside>