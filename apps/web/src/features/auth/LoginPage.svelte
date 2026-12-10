<script lang="ts">

    import {
        login,
        type AuthenticationProviders
    } from '../../lib/auth/session'

    import CharronBrand from
            '../../lib/components/branding/CharronBrand.svelte'

    interface Props {
        providers: AuthenticationProviders
        onBack: () => void
        onRegister: () => void
    }

    let {
        providers,
        onBack,
        onRegister
    }: Props = $props()

    let identifier = $state('')
    let password = $state('')
    let busy = $state(false)
    let error = $state('')

    async function submit(
        event: SubmitEvent
    ): Promise<void> {

        event.preventDefault()

        if (busy) return

        busy = true
        error = ''

        try {

            await login(identifier, password)

            window.location.reload()

        } catch (failure) {

            error = failure instanceof Error
                ? failure.message
                : 'Sign-in failed.'

        } finally {

            password = ''
            busy = false
        }
    }

</script>

<main
        class="flex min-h-screen items-center
           justify-center bg-surface-base
           p-6 text-content-primary"
>

    <section
            class="w-full max-w-md rounded-2xl
               border border-border-default
               bg-surface-panel p-8 shadow-xl"
    >

        <button
                type="button"
                onclick={onBack}
                disabled={busy}
                class="mb-6 inline-flex items-center gap-2
                   text-sm text-action-accent
                   hover:text-brand-platinum
                   disabled:opacity-50"
        >
            <span aria-hidden="true">←</span>
            Back to CHARRON
        </button>

        <div class="mb-8">

            <CharronBrand
                    size="md"
                    showTagline={true}
            />

        </div>

        <h1 class="text-2xl font-semibold">
            Sign in
        </h1>

        <p class="mt-2 text-sm text-content-secondary">
            Access your CHARRON workspace.
        </p>

        {#if providers.nativeAuthentication}

            <form
                    class="mt-6 space-y-4"
                    onsubmit={submit}
            >

                <div>

                    <label
                            for="identifier"
                            class="mb-1 block text-sm font-medium"
                    >
                        Username or email address
                    </label>

                    <input
                            id="identifier"
                            type="text"
                            autocomplete="username"
                            autocapitalize="none"
                            spellcheck={false}
                            required
                            maxlength="254"
                            bind:value={identifier}
                            disabled={busy}
                            class="w-full rounded-lg
                               border border-border-strong
                               bg-surface-base p-3
                               focus:border-action-primary
                               focus:outline-none"
                    />

                </div>

                <div>

                    <label
                            for="password"
                            class="mb-1 block text-sm font-medium"
                    >
                        Password
                    </label>

                    <input
                            id="password"
                            type="password"
                            autocomplete="current-password"
                            required
                            maxlength="1024"
                            bind:value={password}
                            disabled={busy}
                            class="w-full rounded-lg
                               border border-border-strong
                               bg-surface-base p-3
                               focus:border-action-primary
                               focus:outline-none"
                    />

                </div>

                {#if error}

                    <p
                            role="alert"
                            class="text-sm text-red-300"
                    >
                        {error}
                    </p>

                {/if}

                <button
                        type="submit"
                        disabled={busy}
                        class="w-full rounded-lg
                           bg-action-primary p-3
                           font-semibold text-action-text
                           hover:bg-action-accent
                           disabled:opacity-50"
                >
                    {busy ? 'Signing in…' : 'Sign in'}
                </button>

            </form>

        {/if}

        {#if providers.google}

            <div
                    class="mt-6 border-t
                       border-border-default pt-6"
            >

                <button
                        type="button"
                        disabled={busy}
                        onclick={() =>
                        window.location.assign(
                            '/oauth2/authorization/google'
                        )}
                        class="w-full rounded-lg
                           border border-border-strong
                           bg-surface-base p-3 font-medium
                           hover:bg-surface-hover
                           disabled:opacity-50"
                >
                    Continue with Google
                </button>

            </div>

        {/if}

        {#if providers.registrationEnabled}

            <div
                    class="mt-6 border-t
                       border-border-default pt-6"
            >

                <p class="text-sm text-content-secondary">
                    New to CHARRON?
                </p>

                <button
                        type="button"
                        onclick={onRegister}
                        disabled={busy}
                        class="mt-3 w-full rounded-lg
                           border border-action-primary
                           bg-action-muted p-3 font-medium
                           text-action-accent
                           hover:bg-surface-hover
                           disabled:opacity-50"
                >
                    Create an individual account
                </button>

            </div>

        {:else}

            <p
                    class="mt-6 text-xs leading-relaxed
                       text-content-muted"
            >
                Access is restricted to authorized users.
                Contact your organization administrator
                for account assistance.
            </p>

        {/if}

        <div
                class="mt-6 border-t
                   border-border-default pt-4
                   text-center"
        >

            <p class="text-xs text-brand-gold">
                An Aelum Foundry Product
            </p>

        </div>

    </section>

</main>