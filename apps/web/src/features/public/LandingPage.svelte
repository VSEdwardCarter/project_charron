
<script lang="ts">
    import CharronBrand from
            '../../lib/components/branding/CharronBrand.svelte'

    interface Props {
        onSignIn: () => void
        onRegister: () => void
        registrationEnabled: boolean
    }

    let {
        onSignIn,
        onRegister,
        registrationEnabled
    }: Props = $props()

    const capabilities = [
        {
            number: '01',
            title: 'Fleet & Equipment',
            description:
                'Manage vehicles, trailers, equipment specifications, configurations and operational capabilities.'
        },
        {
            number: '02',
            title: 'Cargo Management',
            description:
                'Register cargo, understand transportation requirements and organize the assets that need to move.'
        },
        {
            number: '03',
            title: 'Load Planning',
            description:
                'Develop loading plans, evaluate cargo placement and visualize loading arrangements in three dimensions.'
        },
        {
            number: '04',
            title: 'Movement Management',
            description:
                'Coordinate equipment assignments, loading, manifests, quality verification and dispatch workflows.'
        }
    ]

    const audiences = [
        {
            title: 'Independent Operators',
            description:
                'Understand equipment capacity and organize transportation activities.'
        },
        {
            title: 'Growing Businesses',
            description:
                'Connect fleet, cargo and movement information within a unified workspace.'
        },
        {
            title: 'Enterprise Operations',
            description:
                'Support complex logistics workflows through a scalable operational foundation.'
        }
    ]
</script>

<div class="min-h-screen bg-surface-base text-content-primary">

    <!-- Public navigation -->

    <header class="border-b border-border-default
                   bg-surface-panel">

        <div class="mx-auto flex max-w-7xl
                    flex-wrap items-center justify-between
                    gap-4 px-6 py-4">

            <CharronBrand size="md" showTagline={true} />

            <nav aria-label="Public navigation"
                 class="flex flex-wrap items-center gap-4">

                <a href="#capabilities"
                   class="hidden text-sm text-content-secondary
                          hover:text-action-accent sm:block">
                    Capabilities
                </a>

                <a href="#about"
                   class="hidden text-sm text-content-secondary
                          hover:text-action-accent sm:block">
                    About
                </a>

                <button
                        type="button"
                        onclick={onSignIn}
                        class="rounded-lg border border-border-strong
                           px-4 py-2 text-sm font-medium
                           hover:border-action-primary
                           hover:text-action-accent"
                >
                    Sign In
                </button>

                {#if registrationEnabled}

                    <button
                            type="button"
                            onclick={onRegister}
                            class="rounded-lg bg-action-primary
               px-4 py-2 text-sm font-semibold
               text-action-text hover:bg-action-accent"
                    >
                        Get Started
                    </button>

                {:else}

                    <a
                            href="#get-started"
                            class="rounded-lg bg-action-primary
               px-4 py-2 text-sm font-semibold
               text-action-text hover:bg-action-accent"
                    >
                        Get Started
                    </a>

                {/if}

            </nav>

        </div>

    </header>

    <main>

        <!-- Product hero -->

        <section class="mx-auto max-w-7xl px-6 py-12 lg:py-20">

            <div class="max-w-4xl">

                <p class="text-xs font-semibold
                          tracking-[0.2em] text-brand-gold">
                    A UNIFIED LOGISTICS ORCHESTRATION PLATFORM
                </p>

                <h1 class="mt-5 text-4xl font-semibold
                           tracking-tight sm:text-5xl lg:text-6xl">
                    Your operation.
                    <span class="text-action-accent">
                        Connected.
                    </span>
                </h1>

                <p class="mt-6 max-w-3xl text-lg
                          leading-relaxed text-content-secondary">
                    Plan, coordinate, validate and manage the
                    movement of cargo through a single scalable
                    operational environment.
                </p>

            </div>

            <div class="mt-10 overflow-hidden rounded-2xl
                        border border-border-default shadow-2xl">

                <img
                        src="/branding/charron-hero.png"
                        alt="CHARRON — Track, Manage, Deliver"
                        class="block h-auto w-full"
                        fetchpriority="high"
                />

            </div>

            <div class="mt-8 flex flex-wrap gap-4">

                <a href="#capabilities"
                   class="rounded-lg bg-action-primary
                          px-6 py-3 font-semibold
                          text-action-text hover:bg-action-accent">
                    Explore CHARRON
                </a>

                <a href="#about"
                   class="rounded-lg border border-border-strong
                          px-6 py-3 font-medium
                          hover:bg-surface-hover">
                    Learn More
                </a>

            </div>

        </section>

        <!-- Existing product capabilities -->

        <section id="capabilities"
                 class="scroll-mt-8 border-y border-border-default
                        bg-surface-panel">

            <div class="mx-auto max-w-7xl px-6 py-16">

                <p class="text-xs font-semibold tracking-widest
                          text-brand-gold">
                    PLATFORM CAPABILITIES
                </p>

                <h2 class="mt-3 text-3xl font-semibold
                           tracking-tight">
                    One platform. Your entire operation.
                </h2>

                <p class="mt-4 max-w-3xl text-content-secondary">
                    Connect the equipment, cargo, loading plans
                    and operational workflows that support the
                    movement of goods.
                </p>

                <div class="mt-10 grid gap-5
                            sm:grid-cols-2 lg:grid-cols-4">

                    {#each capabilities as capability (capability.number)}

                        <article class="rounded-xl
                                        border border-border-default
                                        bg-surface-base p-6
                                        transition-colors
                                        hover:border-action-primary">

                            <span class="text-sm font-semibold
                                         tracking-widest
                                         text-brand-gold">
                                {capability.number}
                            </span>

                            <h3 class="mt-5 text-lg font-semibold">
                                {capability.title}
                            </h3>

                            <p class="mt-3 text-sm leading-relaxed
                                      text-content-secondary">
                                {capability.description}
                            </p>

                        </article>

                    {/each}

                </div>

            </div>

        </section>

        <!-- Target customers -->

        <section id="about"
                 class="mx-auto max-w-7xl scroll-mt-8
                        px-6 py-16">

            <p class="text-xs font-semibold tracking-widest
                      text-brand-gold">
                BUILT TO SCALE
            </p>

            <h2 class="mt-3 text-3xl font-semibold
                       tracking-tight">
                Logistics without unnecessary complexity.
            </h2>

            <p class="mt-4 max-w-3xl leading-relaxed
                      text-content-secondary">
                CHARRON is designed to support operations of
                different sizes and levels of complexity through
                a unified application.
            </p>

            <div class="mt-8 grid gap-5 md:grid-cols-3">

                {#each audiences as audience (audience.title)}

                    <article class="rounded-xl border
                                    border-border-default
                                    bg-surface-panel p-6">

                        <div class="mb-5 h-1 w-12 rounded-full
                                    bg-brand-gold"></div>

                        <h3 class="text-lg font-semibold">
                            {audience.title}
                        </h3>

                        <p class="mt-3 text-sm leading-relaxed
                                  text-content-secondary">
                            {audience.description}
                        </p>

                    </article>

                {/each}

            </div>

            <div class="mt-12 rounded-xl border
                        border-border-default
                        bg-surface-panel p-8">

                <h3 class="text-xl font-semibold
                           tracking-wide">
                    What is CHARRON?
                </h3>

                <p class="mt-4 font-medium text-brand-gold">
                    Cargo Handling, Allocation, Routing,
                    Resource Orchestration &amp; Networking
                </p>

                <p class="mt-4 max-w-4xl leading-relaxed
                          text-content-secondary">
                    CHARRON brings logistics information and
                    operational activities together within a
                    single environment. Its modular foundation
                    is designed to support progressively more
                    sophisticated workflows as organizations grow.
                </p>

            </div>

        </section>

        <!-- Customer entry point -->

        <section
                id="get-started"
                class="scroll-mt-8 border-y border-border-default
           bg-surface-panel"
        >

            <div class="mx-auto max-w-4xl px-6 py-16 text-center">

                <img
                        src="/branding/charron-mark.png"
                        alt=""
                        class="mx-auto h-20 w-20 rounded-xl"
                />

                <h2
                        class="mt-6 text-3xl font-semibold
                   tracking-tight"
                >
                    Experience CHARRON
                </h2>

                <p
                        class="mx-auto mt-4 max-w-xl
                   leading-relaxed text-content-secondary"
                >
                    Discover how a unified logistics workspace
                    can support your transportation operations.
                </p>

                <div
                        class="mt-8 flex flex-wrap
                   justify-center gap-4"
                >

                    {#if registrationEnabled}

                        <button
                                type="button"
                                onclick={onRegister}
                                class="rounded-lg bg-action-primary
                           px-6 py-3 font-semibold
                           text-action-text
                           hover:bg-action-accent"
                        >
                            Create an account
                        </button>

                        <button
                                type="button"
                                onclick={onSignIn}
                                class="rounded-lg border border-border-strong
                           px-6 py-3 font-medium
                           hover:bg-surface-hover"
                        >
                            Sign In
                        </button>

                    {:else}

                        <button
                                type="button"
                                onclick={onSignIn}
                                class="rounded-lg bg-action-primary
                           px-6 py-3 font-semibold
                           text-action-text
                           hover:bg-action-accent"
                        >
                            Sign In
                        </button>

                    {/if}

                </div>

                {#if registrationEnabled}

                    <p class="mt-5 text-sm text-content-muted">

                        Begin with an individual CHARRON account.
                        Organizational access is managed separately.

                    </p>

                {:else}

                    <p class="mt-5 text-sm text-content-muted">

                        CHARRON is currently available to
                        authorized beta participants.

                    </p>

                {/if}

            </div>

        </section>
    </main>
    <!-- Public footer -->

    <footer class="mx-auto flex max-w-7xl flex-wrap
                   items-center justify-between
                   gap-5 px-6 py-8">

        <div>
            <p class="text-sm font-medium text-brand-gold">
                An Aelum Foundry Product
            </p>

            <p class="mt-1 text-xs text-content-muted">
                © 2026 Aelum Foundry, LLC
            </p>
        </div>

        <nav aria-label="Footer navigation"
             class="flex gap-5 text-sm text-content-secondary">

            <a href="#capabilities"
               class="hover:text-action-accent">
                Capabilities
            </a>

            <a href="#about"
               class="hover:text-action-accent">
                About CHARRON
            </a>

            <button
                    type="button"
                    onclick={onSignIn}
                    class="hover:text-action-accent"
            >
                Sign In
            </button>

        </nav>

    </footer>

</div>
