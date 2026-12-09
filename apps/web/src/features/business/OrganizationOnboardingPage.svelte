<script lang="ts">
    import BusinessDirectorySearch
        from './BusinessDirectorySearch.svelte'

    import OrganizationOnboardingForm
        from './OrganizationOnboardingForm.svelte'

    import type {
        BusinessReference
    } from '../../lib/api/businessDirectory'

    import {
        createOrganization,
        type OrganizationOnboardingData
    } from '../../lib/api/organizationOnboarding'

    interface Props {
        displayName: string
        onCreated: (organizationId: string) => Promise<void>
        onCancel: () => void
        onLogout: () => void
    }

    let {
        displayName,
        canCancel,
        onCreated,
        onCancel,
        onLogout
    }: Props = $props()

    let step: 'search' | 'confirm' | 'complete' =
        $state('search')

    let reference: BusinessReference | null = $state(null)

    let createdOrganizationId: string | null = $state(null)

    let submitting = $state(false)
    let openingWorkspace = $state(false)
    let workspaceError: string | null = $state(null)

    function selectBusiness(
        selected: BusinessReference
    ): void {

        reference = selected
        step = 'confirm'
    }

    function manualEntry(): void {

        reference = null
        step = 'confirm'
    }

    function returnToSearch(): void {

        if (submitting) return

        reference = null
        step = 'search'
    }

    async function submit(
        data: OrganizationOnboardingData
    ): Promise<void> {

        if (submitting || createdOrganizationId) return

        submitting = true

        try {

            const response =
                await createOrganization(data)

            createdOrganizationId = response.organizationId

            step = 'complete'

        } finally {

            submitting = false
        }

        await openWorkspace()
    }

    async function openWorkspace(): Promise<void> {

        if (!createdOrganizationId || openingWorkspace) return

        workspaceError = null
        openingWorkspace = true

        try {

            await onCreated(createdOrganizationId)

        } catch (failure) {

            workspaceError = failure instanceof Error
                ? failure.message
                : 'Unable to open your organization workspace.'

        } finally {

            openingWorkspace = false
        }
    }
</script>

<main class="min-h-screen bg-slate-950 p-6 text-slate-100">

    <div class="mx-auto max-w-3xl">

        <header class="mb-6 flex flex-wrap items-center
                       justify-between gap-4">

            <div class="flex items-center gap-3">

                <div class="flex h-10 w-10 items-center
                            justify-center rounded-lg
                            bg-emerald-600 font-bold text-white">
                    C
                </div>

                <div>
                    <h1 class="text-lg font-semibold tracking-wide">
                        CHARRON
                    </h1>

                    <p class="text-xs text-slate-400">
                        Organization onboarding
                    </p>
                </div>

            </div>

            <div class="flex items-center gap-3">

                <span class="text-sm text-slate-400">
                    {displayName}
                </span>

                <button
                        type="button"
                        onclick={onLogout}
                        disabled={submitting || openingWorkspace}
                        class="rounded-lg border border-slate-700
                           px-3 py-2 text-sm hover:bg-slate-800"
                >
                    Sign out
                </button>

            </div>

        </header>

        <section class="rounded-xl border border-slate-800
                        bg-slate-900 p-6 sm:p-8">

            <div class="mb-6 flex items-center gap-3
                        text-xs text-slate-400">

                <span class={step === 'search'
                    ? 'font-medium text-emerald-400'
                    : ''}>
                    1. Identify business
                </span>

                <span aria-hidden="true">→</span>

                <span class={step === 'confirm'
                    ? 'font-medium text-emerald-400'
                    : ''}>
                    2. Confirm information
                </span>

                <span aria-hidden="true">→</span>

                <span class={step === 'complete'
                    ? 'font-medium text-emerald-400'
                    : ''}>
                    3. Workspace
                </span>

            </div>

            {#if step === 'search'}

                <BusinessDirectorySearch
                        onSelect={selectBusiness}
                        onManualEntry={manualEntry}
                />

                {#if canCancel}
                    <div class="mt-6 border-t border-slate-800 pt-4">

                        <button
                                type="button"
                                onclick={onCancel}
                                class="text-sm text-slate-400 hover:text-white"
                        >
                            Cancel onboarding
                        </button>

                    </div>
                {/if}

            {:else if step === 'confirm'}

                <OrganizationOnboardingForm
                        {reference}
                        onSubmit={submit}
                        onCancel={returnToSearch}
                />

            {:else}

                <div class="space-y-4">

                    <h2 class="text-xl font-semibold
                               text-emerald-400">
                        Organization created
                    </h2>

                    <p class="text-sm text-slate-300">
                        Your organization has been established
                        and your owner membership is active.
                    </p>

                    {#if workspaceError}

                        <p role="alert" class="text-sm text-red-300">
                            {workspaceError}
                        </p>

                    {/if}

                    <button
                            type="button"
                            onclick={openWorkspace}
                            disabled={openingWorkspace}
                            class="rounded-lg bg-emerald-600
                               px-4 py-2 text-sm text-white
                               hover:bg-emerald-500
                               disabled:opacity-50"
                    >
                        {openingWorkspace
                            ? 'Opening workspace…'
                            : 'Open workspace'}
                    </button>

                </div>

            {/if}

        </section>

    </div>

</main>