<script lang="ts">
    import { login, type AuthenticationProviders } from '../../lib/auth/session'
    let { providers }: { providers: AuthenticationProviders } = $props()
    let email = $state('')
    let password = $state('')
    let busy = $state(false)
    let error = $state('')

    async function submit(event: SubmitEvent): Promise<void> {
        event.preventDefault()
        if (busy) return
        busy = true
        error = ''
        try {
            await login(email, password)
            window.location.reload()
        } catch (failure) {
            error = failure instanceof Error ? failure.message : 'Sign-in failed.'
        } finally {
            password = ''
            busy = false
        }
    }
</script>

<main class="flex min-h-screen items-center justify-center bg-slate-950 p-6 text-slate-100">
    <section class="w-full max-w-md rounded-2xl border border-slate-800 bg-slate-900 p-8 shadow-xl">
        <div class="mb-7 flex items-center gap-3">
            <div class="flex h-11 w-11 items-center justify-center rounded-lg bg-emerald-600 text-xl font-bold text-white">C</div>
            <div><h1 class="text-xl font-semibold tracking-wide">CHARRON</h1><p class="text-xs text-slate-400">Logistics Operations</p></div>
        </div>
        <h2 class="text-2xl font-semibold">Sign in</h2>
        <p class="mt-2 text-sm text-slate-400">Access your organization's operational workspace.</p>
        {#if providers.nativeAuthentication}
            <form class="mt-6 space-y-4" onsubmit={submit}>
                <div>
                    <label for="email" class="mb-1 block text-sm font-medium">Email address</label>
                    <input id="email" type="email" autocomplete="username" required maxlength="254" bind:value={email} disabled={busy}
                           class="w-full rounded-lg border border-slate-700 bg-slate-950 p-3 focus:border-emerald-500 focus:outline-none" />
                </div>
                <div>
                    <label for="password" class="mb-1 block text-sm font-medium">Password</label>
                    <input id="password" type="password" autocomplete="current-password" required maxlength="1024" bind:value={password} disabled={busy}
                           class="w-full rounded-lg border border-slate-700 bg-slate-950 p-3 focus:border-emerald-500 focus:outline-none" />
                </div>
                {#if error}<p role="alert" class="text-sm text-red-300">{error}</p>{/if}
                <button type="submit" disabled={busy} class="w-full rounded-lg bg-emerald-600 p-3 font-medium hover:bg-emerald-500 disabled:opacity-50">{busy ? 'Signing in…' : 'Sign in'}</button>
            </form>
        {/if}
        {#if providers.google}
            <div class="mt-6 border-t border-slate-800 pt-6">
                <button type="button" disabled={busy} onclick={() => window.location.assign('/oauth2/authorization/google')}
                        class="w-full rounded-lg border border-slate-700 bg-slate-950 p-3 font-medium hover:bg-slate-800 disabled:opacity-50">Continue with Google</button>
            </div>
        {/if}
        <p class="mt-6 text-xs leading-relaxed text-slate-500">Access is restricted to authorized users. Contact your organization administrator for account assistance.</p>
    </section>
</main>
