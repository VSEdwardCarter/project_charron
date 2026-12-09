<script lang="ts">
    import { onMount } from 'svelte'

    import {
        getBusinessDirectoryAvailability,
        findBusinessByRegistration,
        searchBusinessesByName,
        type BusinessReference
    } from '../../lib/api/businessDirectory'

    import { ApiError } from '../../lib/api/apiError'

    interface Props {
        onSelect: (reference: BusinessReference) => void
        onManualEntry: () => void
    }

    let { onSelect, onManualEntry }: Props = $props()

    let mode: 'name' | 'registration' = $state('name')

    let businessName = $state('')
    let registrationValue = $state('')
    let countryCode = $state('')
    let stateProvince = $state('')

    let available = $state(false)
    let initializing = $state(true)
    let searching = $state(false)
    let searched = $state(false)

    let results: BusinessReference[] = $state([])
    let error: string | null = $state(null)

    const inputClass =
        'mt-2 w-full rounded-lg border border-border-strong ' +
        'bg-surface-base px-3 py-2 text-sm text-white'

    onMount(() => {
        void initialize()
    })

    async function initialize(): Promise<void> {

        initializing = true

        try {

            const response =
                await getBusinessDirectoryAvailability()

            available = response.available

        } catch {

            available = false

        } finally {

            initializing = false
        }
    }

    function changeMode(
        value: 'name' | 'registration'
    ): void {

        mode = value
        results = []
        searched = false
        error = null
    }

    async function search(event: SubmitEvent): Promise<void> {

        event.preventDefault()

        if (searching || !available) return

        error = null
        results = []
        searched = false

        try {

            searching = true

            if (mode === 'registration') {

                if (!/^\d{1,20}$/.test(registrationValue.trim())) {

                    throw new Error(
                        'Enter a valid USDOT number.'
                    )
                }

                const result =
                    await findBusinessByRegistration(
                        'USDOT',
                        registrationValue
                    )

                results = [result]

            } else {

                if (businessName.trim().length < 3) {

                    throw new Error(
                        'Enter at least three characters.'
                    )
                }

                results = await searchBusinessesByName(
                    businessName,
                    countryCode,
                    stateProvince
                )
            }

            searched = true

        } catch (failure) {

            if (
                failure instanceof ApiError &&
                failure.status === 404
            ) {

                searched = true

            } else {

                error = failure instanceof Error
                    ? failure.message
                    : 'Unable to search business directory.'
            }

        } finally {

            searching = false
        }
    }
</script>

<section class="space-y-5">

    <div>
        <h2 class="text-xl font-semibold">
            Find your business
        </h2>

        <p class="mt-2 text-sm text-content-secondary">
            Search existing business records or enter
            your business information manually.
        </p>
    </div>

    {#if initializing}

        <p role="status" class="text-sm text-content-secondary">
            Checking business directory availability…
        </p>

    {:else if !available}

        <div class="rounded-lg border border-border-strong
                    bg-surface-base p-4 text-sm text-content-secondary">

            Business reference lookup is unavailable.
            You can still establish your organization
            using manual entry.

        </div>

    {:else}

        <div class="flex gap-2">

            <button
                    type="button"
                    disabled={searching}
                    aria-pressed={mode === 'name'}
                    onclick={() => changeMode('name')}
                    class={[
                    'flex-1 rounded-lg px-4 py-2 text-sm',
                    mode === 'name'
                        ? 'bg-action-primary text-action-text'
                        : 'bg-surface-elevated text-content-secondary'
                ].join(' ')}
            >
                Business name
            </button>

            <button
                    type="button"
                    disabled={searching}
                    aria-pressed={mode === 'registration'}
                    onclick={() => changeMode('registration')}
                    class={[
                    'flex-1 rounded-lg px-4 py-2 text-sm',
                    mode === 'registration'
                        ? 'bg-action-primary text-action-text'
                        : 'bg-surface-elevated text-content-secondary'
                ].join(' ')}
            >
                USDOT number
            </button>

        </div>

        <form onsubmit={search} class="space-y-4">

            {#if mode === 'registration'}

                <label class="block text-sm text-content-secondary">
                    USDOT number

                    <input
                            type="text"
                            inputmode="numeric"
                            bind:value={registrationValue}
                            maxlength="20"
                            required
                            disabled={searching}
                            class={inputClass}
                    />
                </label>

            {:else}

                <label class="block text-sm text-content-secondary">
                    Business name

                    <input
                            type="text"
                            bind:value={businessName}
                            minlength="3"
                            maxlength="255"
                            required
                            disabled={searching}
                            class={inputClass}
                    />
                </label>

                <div class="grid gap-4 sm:grid-cols-2">

                    <label class="block text-sm text-content-secondary">
                        Country code (optional)

                        <input
                                type="text"
                                bind:value={countryCode}
                                maxlength="2"
                                placeholder="US"
                                disabled={searching}
                                class={inputClass}
                        />
                    </label>

                    <label class="block text-sm text-content-secondary">
                        State or province (optional)

                        <input
                                type="text"
                                bind:value={stateProvince}
                                maxlength="120"
                                placeholder="CO"
                                disabled={searching}
                                class={inputClass}
                        />
                    </label>

                </div>

            {/if}

            <button
                    type="submit"
                    disabled={searching}
                    class="w-full rounded-lg bg-action-primary
                       px-4 py-2 text-sm font-medium text-action-text
                       hover:bg-action-accent disabled:opacity-50"
            >
                {searching ? 'Searching…' : 'Search businesses'}
            </button>

        </form>

        {#if error}

            <div
                    role="alert"
                    class="rounded-lg border border-red-800
                       bg-red-950/40 p-3 text-sm text-red-300"
            >
                {error}
            </div>

        {/if}

        {#if searched && results.length === 0}

            <p role="status" class="text-sm text-content-secondary">
                No matching business records found.
                Try another search or continue manually.
            </p>

        {/if}

        {#if results.length > 0}

            <p role="status" class="text-sm text-content-secondary">
                {results.length} matching records
            </p>

            <div class="max-h-96 space-y-2 overflow-y-auto">

                {#each results as reference (
                reference.source +
                ':' +
                reference.registrationType +
                ':' +
                reference.registrationValue
                    )}

                    <button
                            type="button"
                            onclick={() => onSelect(reference)}
                            class="block w-full rounded-lg border
                               border-border-strong bg-surface-base
                               p-4 text-left
                               hover:border-action-primary"
                    >

                        <p class="font-medium text-white">
                            {reference.legalName ??
                            reference.dbaName ??
                            'Unnamed business'}
                        </p>

                        {#if reference.dbaName}

                            <p class="mt-1 text-sm text-content-secondary">
                                DBA: {reference.dbaName}
                            </p>

                        {/if}

                        <p class="mt-1 text-xs text-content-secondary">
                            {reference.registrationType}
                            {reference.registrationValue}
                            · {reference.source}
                        </p>

                        <p class="mt-1 text-xs text-content-secondary">
                            {[reference.city,
                                reference.stateProvince,
                                reference.countryCode]
                                .filter(Boolean)
                                .join(', ')}
                        </p>

                    </button>

                {/each}

            </div>

        {/if}

    {/if}

    <div class="border-t border-border-default pt-4">

        <button
                type="button"
                disabled={searching}
                onclick={onManualEntry}
                class="text-sm font-medium text-action-accent
                   hover:text-brand-platinum disabled:opacity-50"
        >
            Enter business information manually
        </button>

    </div>

</section>