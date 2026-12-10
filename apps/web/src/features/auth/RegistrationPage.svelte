<script lang="ts">

    import {
        registerIndividual
    } from '../../lib/auth/session'

    import CharronBrand from
            '../../lib/components/branding/CharronBrand.svelte'

    interface Props {
        onBack: () => void
        onSignIn: () => void
    }

    let { onBack, onSignIn }: Props = $props()

    let firstName = $state('')
    let lastName = $state('')
    let email = $state('')
    let username = $state('')
    let password = $state('')
    let passwordConfirmation = $state('')

    let busy = $state(false)
    let completed = $state(false)
    let error = $state('')

    const inputClass =
        'w-full rounded-lg border border-border-strong ' +
        'bg-surface-base p-3 focus:border-action-primary ' +
        'focus:outline-none disabled:opacity-50'

    async function submit(
        event: SubmitEvent
    ): Promise<void> {

        event.preventDefault()

        if (busy || completed) return

        error = ''

        if (password !== passwordConfirmation) {

            error = 'Passwords do not match.'

            return
        }

        if (password.length < 15 || password.length > 1024) {

            error = 'Password must contain 15–1024 characters.'

            return
        }

        busy = true

        try {

            await registerIndividual({

                firstName: firstName.trim(),

                lastName: lastName.trim(),

                email: email.trim().toLowerCase(),

                username: username.trim().toLowerCase(),

                password,

                passwordConfirmation
            })

            completed = true

        } catch (failure) {

            error = failure instanceof Error
                ? failure.message
                : 'Account registration failed.'

        } finally {

            password = ''
            passwordConfirmation = ''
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
            class="w-full max-w-xl rounded-2xl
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

        {#if completed}

            <div role="status">

                <div
                        class="mb-5 inline-flex h-12 w-12
                           items-center justify-center
                           rounded-full bg-status-success/10
                           text-2xl text-status-success"
                        aria-hidden="true"
                >
                    ✓
                </div>

                <h1 class="text-2xl font-semibold">
                    Account created
                </h1>

                <p
                        class="mt-4 leading-relaxed
                           text-content-secondary"
                >
                    Welcome to CHARRON, {firstName.trim()}.
                    Your individual account has been created.
                </p>

                <div
                        class="mt-6 space-y-3 rounded-lg
                           border border-border-default
                           bg-surface-base p-4"
                >

                    <div>

                        <p class="text-xs text-content-muted">
                            Username
                        </p>

                        <p class="break-all font-medium">
                            {username.trim().toLowerCase()}
                        </p>

                    </div>

                    <div>

                        <p class="text-xs text-content-muted">
                            Email address
                        </p>

                        <p class="break-all font-medium">
                            {email.trim().toLowerCase()}
                        </p>

                    </div>

                </div>

                <p
                        class="mt-5 text-sm leading-relaxed
                           text-content-secondary"
                >
                    Sign in using your username or email address
                    and the password you selected.
                </p>

                <button
                        type="button"
                        onclick={onSignIn}
                        class="mt-6 w-full rounded-lg
                           bg-action-primary p-3
                           font-semibold text-action-text
                           hover:bg-action-accent"
                >
                    Continue to sign in
                </button>

            </div>

        {:else}

            <h1 class="text-2xl font-semibold">
                Create your account
            </h1>

            <p class="mt-2 text-sm text-content-secondary">
                Establish your individual CHARRON identity.
            </p>

            <form
                    class="mt-6 space-y-5"
                    onsubmit={submit}
            >

                <div class="grid gap-4 sm:grid-cols-2">

                    <div>

                        <label
                                for="first-name"
                                class="mb-1 block text-sm font-medium"
                        >
                            First name
                        </label>

                        <input
                                id="first-name"
                                type="text"
                                name="firstName"
                                autocomplete="given-name"
                                required
                                maxlength="100"
                                bind:value={firstName}
                                disabled={busy}
                                class={inputClass}
                        />

                    </div>

                    <div>

                        <label
                                for="last-name"
                                class="mb-1 block text-sm font-medium"
                        >
                            Last name
                        </label>

                        <input
                                id="last-name"
                                type="text"
                                name="lastName"
                                autocomplete="family-name"
                                required
                                maxlength="100"
                                bind:value={lastName}
                                disabled={busy}
                                class={inputClass}
                        />

                    </div>

                </div>

                <div>

                    <label
                            for="registration-email"
                            class="mb-1 block text-sm font-medium"
                    >
                        Email address
                    </label>

                    <input
                            id="registration-email"
                            type="email"
                            name="email"
                            autocomplete="email"
                            required
                            maxlength="254"
                            bind:value={email}
                            disabled={busy}
                            class={inputClass}
                    />

                </div>

                <div>

                    <label
                            for="registration-username"
                            class="mb-1 block text-sm font-medium"
                    >
                        Username
                    </label>

                    <input
                            id="registration-username"
                            type="text"
                            name="username"
                            autocomplete="username"
                            autocapitalize="none"
                            spellcheck={false}
                            required
                            minlength="3"
                            maxlength="64"
                            bind:value={username}
                            disabled={busy}
                            aria-describedby="username-requirements"
                            class={inputClass}
                    />

                    <p
                            id="username-requirements"
                            class="mt-2 text-xs text-content-muted"
                    >
                        3–64 characters. Start with a letter
                        or number. Periods, underscores and
                        hyphens are also permitted.
                    </p>

                </div>

                <div>

                    <label
                            for="registration-password"
                            class="mb-1 block text-sm font-medium"
                    >
                        Password
                    </label>

                    <input
                            id="registration-password"
                            type="password"
                            name="password"
                            autocomplete="new-password"
                            required
                            minlength="15"
                            maxlength="1024"
                            bind:value={password}
                            disabled={busy}
                            aria-describedby="password-requirements"
                            class={inputClass}
                    />

                    <p
                            id="password-requirements"
                            class="mt-2 text-xs text-content-muted"
                    >
                        Use at least 15 characters.
                        A strong passphrase is recommended.
                    </p>

                </div>

                <div>

                    <label
                            for="confirm-password"
                            class="mb-1 block text-sm font-medium"
                    >
                        Confirm password
                    </label>

                    <input
                            id="confirm-password"
                            type="password"
                            name="passwordConfirmation"
                            autocomplete="new-password"
                            required
                            minlength="15"
                            maxlength="1024"
                            bind:value={passwordConfirmation}
                            disabled={busy}
                            class={inputClass}
                    />

                </div>

                <div
                        class="rounded-lg border
                           border-border-default
                           bg-surface-base p-4"
                >

                    <p class="text-sm font-medium">
                        Individual account
                    </p>

                    <p
                            class="mt-2 text-xs leading-relaxed
                               text-content-secondary"
                    >
                        Creating an individual account does not
                        establish a business organization or
                        grant access to an existing organization's
                        operational information.
                    </p>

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
                    {busy ? 'Creating account…' : 'Create account'}
                </button>

            </form>

            <div
                    class="mt-6 border-t border-border-default
                       pt-6 text-center"
            >

                <p class="text-sm text-content-secondary">

                    Already have an account?

                    <button
                            type="button"
                            onclick={onSignIn}
                            disabled={busy}
                            class="ml-1 font-medium text-action-accent
                               hover:text-brand-platinum
                               disabled:opacity-50"
                    >
                        Sign in
                    </button>

                </p>

            </div>

        {/if}

        <div
                class="mt-6 border-t border-border-default
                   pt-4 text-center"
        >

            <p class="text-xs text-brand-gold">
                An Aelum Foundry Product
            </p>

        </div>

    </section>

</main>