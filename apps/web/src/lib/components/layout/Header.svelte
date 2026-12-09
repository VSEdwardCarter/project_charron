<script lang="ts">
    import type { Session, OrganizationAccess } from '../../auth/session'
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
        class="flex h-16 items-center justify-between border-b border-slate-800 bg-slate-900 px-6"
>
    <div class="flex items-center gap-3">
        <div
                class="flex h-9 w-9 items-center justify-center rounded-lg bg-emerald-600 font-bold text-white"
        >
            C
        </div>

        <div>
            <h1 class="text-lg font-semibold tracking-wide">
                CHARRON
            </h1>

            <p class="text-xs text-slate-400">
                Logistics Operations
            </p>
        </div>
    </div>

    <div class="flex items-center gap-4">
        <div class="hidden text-right sm:block">
            <p class="text-sm font-medium">{session.displayName}</p>
            <p class="text-xs text-slate-400">{organization.role}</p>
        </div>
        <label class="sr-only" for="active-organization">Active organization</label>
        <select id="active-organization" class="max-w-56 rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-sm"
                value={organization.id} onchange={(event) => onSelectOrganization(event.currentTarget.value)}>
            {#each session.organizations as org (org.id)}
                <option value={org.id}>{org.name}</option>
            {/each}
        </select>
        <button
                type="button"
                onclick={onCreateOrganization}
                class="rounded-lg border border-emerald-700
           px-3 py-2 text-sm text-emerald-400
           hover:bg-emerald-950"
        >
            + Organization
        </button>
        <button type="button" onclick={onLogout} class="rounded-lg border border-slate-700 px-3 py-2 text-sm hover:bg-slate-800">Sign out</button>
    </div>
</header>
