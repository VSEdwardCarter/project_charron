<script lang="ts">
    import CharronBrand from
            '../../lib/components/branding/CharronBrand.svelte'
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
        canCancel?: boolean
    }

    let {
        displayName,
        canCancel = true,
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

<main class="min-h-screen bg-surface-base p-6 text-content-primary">

    <div class="mx-auto max-w-3xl">

        <header class="mb-6 flex flex-wrap items-center
                       justify-between gap-4">

            <div>
                <CharronBrand size="md" showTagline={true} />

                <p class="mt-2 text-xs text-content-secondary">
                    Organization onboarding
                </p>
            </div>


            <div class="flex items-center gap-3">

                <span class="text-sm text-content-secondary">
                    {displayName}
                </span>

                <button
                        type="button"
                        onclick={onLogout}
                        disabled={submitting || openingWorkspace}
                        class="rounded-lg border border-border-strong
                           px-3 py-2 text-sm hover:bg-surface-elevated"
                >
                    Sign out
                </button>

            </div>

        </header>

        <section class="rounded-xl border border-border-default
                        bg-surface-panel p-6 sm:p-8">

            <div class="mb-6 flex items-center gap-3
                        text-xs text-content-secondary">

                <span class={step === 'search'
                    ? 'font-medium text-action-accent'
                    : ''}>
                    1. Identify business
                </span>

                <span aria-hidden="true">→</span>

                <span class={step === 'confirm'
                    ? 'font-medium text-action-accent'
                    : ''}>
                    2. Confirm information
                </span>

                <span aria-hidden="true">→</span>

                <span class={step === 'complete'
                    ? 'font-medium text-action-accent'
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
                    <div class="mt-6 border-t border-border-default pt-4">

                        <button
                                type="button"
                                onclick={onCancel}
                                class="text-sm text-content-secondary hover:text-white"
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

                    <p class="text-sm text-content-secondary">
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
                            class="rounded-lg bg-action-primary
                               px-4 py-2 text-sm text-action-text
                               hover:bg-action-accent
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