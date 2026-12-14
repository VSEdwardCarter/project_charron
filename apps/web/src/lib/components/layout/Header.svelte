<script lang="ts">
    import type {
        Session,
        OrganizationAccess,
        SandboxWorkspace
    } from '../../auth/session'

    import CharronBrand from '../branding/CharronBrand.svelte'

    interface Props {
        session: Session
        organization: OrganizationAccess | null
        sandbox: SandboxWorkspace | null
        onExitSandbox: () => void
        exitingSandbox: boolean
        onSelectOrganization: (id: string) => void
        onLogout: () => void
        onCreateOrganization: () => void
    }

    let {
        session,
        organization,
        sandbox,
        onExitSandbox,
        exitingSandbox,
        onSelectOrganization,
        onCreateOrganization,
        onLogout
    }: Props = $props()
</script>

<header
        class="flex h-16 items-center justify-between
           border-b border-border-default
           bg-surface-panel px-6"
>
    <CharronBrand size="sm" />

    <div class="flex items-center gap-4">

        <div class="hidden text-right sm:block">
            <p class="text-sm font-medium text-content-primary">
                {session.displayName}
            </p>

            <p class="text-xs text-content-secondary">
                {sandbox
                    ? 'Demonstration workspace'
                    : organization?.role}
            </p>
        </div>

        {#if sandbox}

            <span
                    class="rounded-md border border-amber-500/40
                       bg-amber-500/10 px-3 py-1
                       text-xs font-semibold text-amber-300"
            >
                SANDBOX
            </span>

            <span class="hidden text-xs text-content-muted lg:block">
                Expires {new Date(sandbox.expiresAt).toLocaleString()}
            </span>

            <button
                    type="button"
                    onclick={onExitSandbox}
                    disabled={exitingSandbox}
                    class="rounded-lg border border-amber-500/40
                       px-3 py-2 text-sm text-amber-300
                       hover:bg-amber-500/10
                       disabled:opacity-50"
            >
                {exitingSandbox ? 'Exiting…' : 'Exit sandbox'}
            </button>

        {:else if organization}

        <label class="sr-only" for="active-organization">
            Active organization
        </label>

        <select
                id="active-organization"
                class="max-w-56 rounded-lg border border-border-strong
                   bg-surface-base px-3 py-2 text-sm
                   text-content-primary
                   focus:border-action-primary focus:outline-none"
                value={organization.id}
                onchange={(event) =>
                    onSelectOrganization(event.currentTarget.value)}
        >
            {#each session.organizations as org (org.id)}
                <option value={org.id}>{org.name}</option>
            {/each}
        </select>

        {#if session.canCreateOrganization === true}
            <button
                    type="button"
                    onclick={onCreateOrganization}
                    class="rounded-lg border border-action-primary
                       px-3 py-2 text-sm text-action-accent
                       hover:bg-action-muted"
            >
                + Organization
            </button>
        {/if}

        {/if}

        <button
                type="button"
                onclick={onLogout}
                disabled={exitingSandbox}
                class="rounded-lg border border-border-strong
                   px-3 py-2 text-sm text-content-primary
                   hover:bg-surface-hover"
        >
            Sign out
        </button>

    </div>
</header>