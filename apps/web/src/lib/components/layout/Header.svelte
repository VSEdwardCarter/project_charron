<script lang="ts">
    import type {
        Session,
        OrganizationAccess
    } from '../../auth/session'

    import CharronBrand from '../branding/CharronBrand.svelte'

    interface Props {
        session: Session
        organization: OrganizationAccess
        onSelectOrganization: (id: string) => void
        onLogout: () => void
        onCreateOrganization: () => void
    }

    let {
        session,
        organization,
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
                {organization.role}
            </p>
        </div>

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

        <button
                type="button"
                onclick={onLogout}
                class="rounded-lg border border-border-strong
                   px-3 py-2 text-sm text-content-primary
                   hover:bg-surface-hover"
        >
            Sign out
        </button>

    </div>
</header>