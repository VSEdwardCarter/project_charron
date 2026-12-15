<script lang="ts">
    import CharronBrand
        from '../../lib/components/branding/CharronBrand.svelte'

    import type { Session }
        from '../../lib/auth/session'

    interface Props {
        session: Session
        onLogout: () => void
        onCreateOrganization: () => void
        onRefreshSession: () => void
        onEnterSandbox: () => void
        openingSandbox: boolean
        sandboxError: string
        sandboxCleanupRemaining: number
    }

    let {
        session,
        onLogout,
        onCreateOrganization,
        onRefreshSession,
        onEnterSandbox,
        openingSandbox,
        sandboxError,
        sandboxCleanupRemaining
    }: Props = $props()
</script>

<div class="min-h-screen bg-surface-base text-content-primary">

    <header
            class="flex min-h-16 items-center justify-between
               gap-4 border-b border-border-default
               bg-surface-panel px-6 py-3"
    >
        <CharronBrand size="sm" />

        <div class="flex items-center gap-4">

            <div class="hidden text-right sm:block">
                <p class="text-sm font-medium">
                    {session.displayName}
                </p>

                <p class="text-xs text-content-secondary">
                    Individual account
                </p>
            </div>

            <button
                    type="button"
                    onclick={onLogout}
                    class="rounded-lg border border-border-strong
                       px-3 py-2 text-sm
                       hover:bg-surface-hover"
            >
                Sign out
            </button>

        </div>
    </header>

    <main class="mx-auto max-w-6xl px-6 py-12">

        <section class="mb-10">

            <p class="text-sm font-medium text-brand-gold">
                Individual workspace
            </p>

            <h1 class="mt-3 text-3xl font-semibold tracking-tight">
                Welcome, {session.displayName}
            </h1>

            <p class="mt-4 max-w-3xl leading-relaxed
                      text-content-secondary">
                Your individual CHARRON account provides
                a starting point for exploring logistics
                planning and resource orchestration.
            </p>

        </section>

        <div class="grid gap-6 md:grid-cols-2">

            <section
                    class="rounded-xl border border-border-default
                       bg-surface-panel p-6"
            >
                <p class="text-sm font-medium text-action-accent">
                    Explore CHARRON
                </p>

                <h2 class="mt-3 text-xl font-semibold">
                    Demonstration workspace
                </h2>

                <p class="mt-3 leading-relaxed
                          text-content-secondary">
                    Explore fleet management, cargo handling,
                    loading plans, and movement coordination
                    in an isolated demonstration environment.
                </p>

                <p class="mt-4 text-sm text-content-muted">
                    This workspace is temporary. Data entered here
                    will not become part of your business records.
                    Workspace data is removed when the session ends.
                </p>

                {#if sandboxError}
                    <p role="alert" class="mt-4 text-sm text-red-300">
                        {sandboxError}
                    </p>
                {/if}

                {#if sandboxCleanupRemaining > 0}

                    <div
                            class="mt-5 rounded-lg border
                                   border-amber-500/30
                                   bg-amber-500/10 p-4"
                    >
                        <p class="text-sm font-medium text-amber-200">
                            Workspace cleanup in progress
                        </p>

                        <p class="mt-2 text-sm text-content-secondary">
                            Your previous workspace may still be
                            undergoing cleanup. You can retry
                            when the countdown completes.
                        </p>

                        <div class="mt-4 flex items-center gap-4">

                            <div
                                    class="text-3xl font-semibold
                                           tabular-nums text-amber-200"
                                    role="timer"
                                    aria-label="Seconds until sandbox entry is available"
                            >
                                {sandboxCleanupRemaining}s
                            </div>

                            <progress
                                    max="30"
                                    value={30 - sandboxCleanupRemaining}
                                    aria-label="Sandbox cleanup cooldown"
                                    class="h-2 w-full accent-amber-500"
                            ></progress>

                        </div>
                    </div>

                {/if}

                <button
                        type="button"
                        onclick={onEnterSandbox}
                        disabled={
                            openingSandbox ||
                            sandboxCleanupRemaining > 0
                        }
                        class="mt-5 rounded-lg bg-action-primary
                           px-4 py-2 text-sm font-medium
                           text-action-text
                           hover:bg-action-primary-hover
                           disabled:cursor-not-allowed
                           disabled:opacity-50"
                >
                    {openingSandbox
                        ? 'Opening workspace…'
                        : sandboxCleanupRemaining > 0
                            ? `Available in ${sandboxCleanupRemaining}s`
                            : 'Enter sandbox'}
                </button>
            </section>

            <section
                    class="rounded-xl border border-border-default
                       bg-surface-panel p-6"
            >
                <p class="text-sm font-medium text-action-accent">
                    Organizational access
                </p>

                <h2 class="mt-3 text-xl font-semibold">
                    Establish your business workspace
                </h2>

                <p class="mt-3 leading-relaxed
                          text-content-secondary">
                    Organizational workspaces support
                    persistent logistics operations,
                    resource management, and collaboration.
                </p>

                {#if session.canCreateOrganization === true}

                    <p class="mt-4 text-sm text-status-success">
                        You are authorized to create an organization.
                    </p>

                    <button
                            type="button"
                            onclick={onCreateOrganization}
                            class="mt-5 rounded-lg bg-action-primary
                               px-4 py-2 text-sm font-medium
                               text-action-text
                               hover:bg-action-primary-hover"
                    >
                        Create organization
                    </button>

                {:else}

                    <p class="mt-4 text-sm text-content-muted">
                        Organizational onboarding requires
                        CHARRON approval. Self-service access
                        requests are coming soon.
                    </p>

                {/if}
            </section>

        </div>

        <section
                class="mt-8 rounded-xl border border-border-default
                   bg-surface-panel p-6"
        >
            <h2 class="text-lg font-semibold">
                Account information
            </h2>

            <dl class="mt-4 grid gap-4 sm:grid-cols-2">

                <div>
                    <dt class="text-xs text-content-muted">
                        Account name
                    </dt>

                    <dd class="mt-1 text-sm">
                        {session.displayName}
                    </dd>
                </div>

                <div>
                    <dt class="text-xs text-content-muted">
                        Email address
                    </dt>

                    <dd class="mt-1 break-all text-sm">
                        {session.email}
                    </dd>
                </div>

            </dl>

            <button
                    type="button"
                    onclick={onRefreshSession}
                    class="mt-6 rounded-lg border border-border-strong
                       px-4 py-2 text-sm text-content-secondary
                       hover:bg-surface-hover"
            >
                Refresh account access
            </button>

        </section>

        <footer
                class="mt-10 border-t border-border-default
                   pt-6 text-center"
        >
            <p class="text-xs text-brand-gold">
                An Aelum Foundry Product
            </p>
        </footer>

    </main>

</div>