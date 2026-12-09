<script lang="ts">
    interface Props {
        size?: 'sm' | 'md' | 'lg'
        showTagline?: boolean
    }

    let {
        size = 'md',
        showTagline = false
    }: Props = $props()

    const dimensions = {
        sm: {
            icon: 'h-9 w-9',
            title: 'text-lg',
            subtitle: 'text-xs'
        },
        md: {
            icon: 'h-12 w-12',
            title: 'text-xl',
            subtitle: 'text-xs'
        },
        lg: {
            icon: 'h-20 w-20',
            title: 'text-3xl',
            subtitle: 'text-sm'
        }
    }

    let appearance = $derived(dimensions[size])
</script>

<div class="flex items-center gap-3">
    <img
            src="/branding/charron-mark.png"
            alt=""
            aria-hidden="true"
            class={`${appearance.icon} shrink-0`}
    />

    <div>
        <div
                class={`${appearance.title}
                font-semibold tracking-[0.16em]
                text-brand-platinum`}
        >
            CHARRON
        </div>

        {#if showTagline}
            <p
                    class={`${appearance.subtitle}
                    tracking-wider text-brand-gold`}
            >
                TRACK · MANAGE · DELIVER
            </p>
        {:else}
            <p
                    class={`${appearance.subtitle}
                    text-content-secondary`}
            >
                Logistics Operations
            </p>
        {/if}
    </div>
</div>