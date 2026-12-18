<script lang="ts">
    import { onMount } from 'svelte'

    import {
        getLocations,
        registerLocation,
        type OperationalLocation,
        type OperationalLocationRegistrationData
    } from '../../lib/api/locations'

    import LocationRegistrationForm
        from './LocationRegistrationForm.svelte'

    import HandlingDurationProfileSettings
        from './HandlingDurationProfileSettings.svelte'

    interface Props {
        canManage: boolean
        canManageHandlingProfiles: boolean
    }

    let {
        canManage,
        canManageHandlingProfiles
    }: Props = $props()

    const PAGE_SIZE = 50

    let locations = $state<OperationalLocation[]>([])
    let offset = $state(0)
    let hasNextPage = $state(false)

    let loading = $state(true)
    let error = $state<string | null>(null)
    let notice = $state<string | null>(null)

    let showRegistrationForm = $state(false)

    let showOrganizationDefaults = $state(false)

    let selectedLocationId = $state<string | null>(null)

    function toggleOrganizationDefaults(): void {

        showOrganizationDefaults = !showOrganizationDefaults

        if (showOrganizationDefaults) {
            selectedLocationId = null
        }
    }

    function toggleLocationProfile(locationId: string): void {

        showOrganizationDefaults = false

        selectedLocationId =
            selectedLocationId === locationId
                ? null
                : locationId
    }

    let request: AbortController | null = null
    let destroyed = false

    function formatEnum(value: string): string {

        return value
            .toLowerCase()
            .split('_')
            .map(word =>
                word.charAt(0).toUpperCase() + word.slice(1)
            )
            .join(' ')
    }

    function formatAddress(
        location: OperationalLocation
    ): string {

        return [
            location.streetAddress,
            location.streetAddressLine2,
            location.city,
            location.stateProvince,
            location.postalCode
        ].filter(Boolean).join(', ') || 'Not specified'
    }

    async function loadPage(
        requestedOffset: number
    ): Promise<void> {

        if (destroyed) return

        request?.abort()

        selectedLocationId = null

        const controller = new AbortController()

        request = controller

        loading = true
        error = null

        try {

            const result = await getLocations(
                PAGE_SIZE + 1,
                requestedOffset,
                controller.signal
            )

            if (destroyed || controller.signal.aborted) {
                return
            }

            locations = result.slice(0, PAGE_SIZE)
            hasNextPage = result.length > PAGE_SIZE
            offset = requestedOffset

        } catch (failure) {

            if (destroyed || controller.signal.aborted) {
                return
            }

            error = failure instanceof Error
                ? failure.message
                : 'Unable to retrieve operational locations.'

        } finally {

            if (!destroyed && request === controller) {
                loading = false
                request = null
            }
        }
    }

    async function handleRegistration(
        data: OperationalLocationRegistrationData
    ): Promise<void> {

        const created = await registerLocation(data)

        if (destroyed) return

        showRegistrationForm = false

        notice = `${created.name} registered successfully.`

        await loadPage(0)
    }

    function openRegistration(): void {

        notice = null
        showRegistrationForm = true
    }

    onMount(() => {

        void loadPage(0)

        return () => {

            destroyed = true
            request?.abort()
        }
    })
</script>

<div class="space-y-6">

    <div class="flex flex-wrap items-center justify-between gap-4">

        <div>
            <h3 class="text-lg font-semibold text-white">
                Operational locations
            </h3>

            <p class="mt-1 text-sm text-content-secondary">
                Manage physical origins, destinations, and logistics facilities.
            </p>
        </div>

        {#if canManage && !showRegistrationForm}
            <button
                    type="button"
                    onclick={openRegistration}
                    class="rounded-lg bg-action-primary px-4 py-2.5
                       text-sm font-medium text-action-text
                       hover:bg-action-accent"
            >
                + Register location
            </button>
        {/if}

    </div>

    <div class="space-y-4">

        <button
                type="button"
                onclick={toggleOrganizationDefaults}
                aria-expanded={showOrganizationDefaults}
                class="rounded-lg border border-border-strong
                       px-4 py-2.5 text-sm font-medium text-white
                       hover:bg-surface-hover"
        >
            {showOrganizationDefaults
                ? 'Close organization defaults'
                : 'Organization handling duration defaults'}
        </button>

        {#if showOrganizationDefaults}

            <HandlingDurationProfileSettings
                    canManage={canManageHandlingProfiles}
            />

        {/if}

    </div>

    {#if notice}
        <p
                role="status"
                class="rounded-lg border border-emerald-500/30
                   bg-emerald-500/10 p-3 text-sm text-emerald-400"
        >
            {notice}
        </p>
    {/if}

    {#if canManage && showRegistrationForm}
        <LocationRegistrationForm
                onSubmit={handleRegistration}
                onCancel={() => showRegistrationForm = false}
        />
    {/if}

    <div class="overflow-hidden rounded-xl
                border border-border-default bg-surface-panel">

        <div class="flex flex-wrap items-center justify-between
                    gap-3 border-b border-border-default p-5">

            <h4 class="font-semibold text-white">
                Location directory
            </h4>

            <button
                    type="button"
                    onclick={() => loadPage(offset)}
                    disabled={loading}
                    class="rounded-lg bg-surface-elevated px-3 py-2
                       text-sm text-content-secondary
                       hover:bg-surface-hover disabled:opacity-50"
            >
                Refresh
            </button>

        </div>

        {#if loading}

            <p role="status" class="p-8 text-center text-content-secondary">
                Loading operational locations...
            </p>

        {:else if error}

            <div class="p-8 text-center">

                <p role="alert" class="text-sm text-red-400">
                    {error}
                </p>

                <button
                        type="button"
                        onclick={() => loadPage(offset)}
                        class="mt-4 rounded-lg bg-surface-elevated
                           px-4 py-2 text-sm text-white
                           hover:bg-surface-hover"
                >
                    Retry
                </button>

            </div>

        {:else if locations.length === 0}

            <p class="p-8 text-center text-content-secondary">
                {offset === 0
                    ? 'No operational locations registered yet.'
                    : 'No locations on this page.'}
            </p>

        {:else}

            <div class="overflow-x-auto">

                <table class="w-full text-left text-sm">

                    <thead class="bg-surface-elevated/50
                                  text-xs uppercase text-content-secondary">

                    <tr>
                        <th scope="col" class="px-5 py-4 font-medium">
                            Name
                        </th>

                        <th scope="col" class="px-5 py-4 font-medium">
                            Type
                        </th>

                        <th scope="col" class="px-5 py-4 font-medium">
                            Address
                        </th>

                        <th scope="col" class="px-5 py-4 font-medium">
                            Country
                        </th>

                        <th scope="col" class="px-5 py-4 font-medium">
                            Coordinates
                        </th>

                        <th scope="col" class="px-5 py-4 font-medium">
                            Handling durations
                        </th>
                    </tr>

                    </thead>

                    <tbody class="divide-y divide-slate-800">

                    {#each locations as location (location.id)}

                        <tr class="hover:bg-surface-elevated/30">

                            <td class="px-5 py-4 font-medium text-white">
                                {location.name}
                            </td>

                            <td class="px-5 py-4 text-content-secondary">
                                {formatEnum(location.locationType)}
                            </td>

                            <td class="px-5 py-4 text-content-secondary">
                                {formatAddress(location)}
                            </td>

                            <td class="px-5 py-4 text-content-secondary">
                                {location.countryCode}
                            </td>

                            <td class="whitespace-nowrap px-5 py-4">

                                <div class="text-white">
                                    {location.latitude.toFixed(6)},
                                    {location.longitude.toFixed(6)}
                                </div>

                                <div class="mt-1 text-xs text-content-secondary">
                                    {formatEnum(location.coordinateSource)}
                                </div>

                            </td>

                            <td class="whitespace-nowrap px-5 py-4">

                                <button
                                        type="button"
                                        onclick={() =>
                                            toggleLocationProfile(location.id)}
                                        aria-expanded={
                                            selectedLocationId === location.id
                                        }
                                        class="rounded-lg border
                                               border-border-default
                                               px-3 py-2 text-xs
                                               text-content-secondary
                                               hover:bg-surface-hover
                                               hover:text-white"
                                >
                                    {selectedLocationId === location.id
                                        ? 'Close profile'
                                        : canManageHandlingProfiles
                                            ? 'Configure'
                                            : 'View profile'}
                                </button>

                            </td>

                        </tr>

                        {#if selectedLocationId === location.id}

                            <tr>
                                <td colspan={6} class="p-4">

                                    {#key location.id}

                                        <HandlingDurationProfileSettings
                                                canManage={canManageHandlingProfiles}
                                                locationId={location.id}
                                                locationName={location.name}
                                        />

                                    {/key}

                                </td>
                            </tr>

                        {/if}

                    {/each}

                    </tbody>

                </table>

            </div>

        {/if}

        {#if !loading && !error}

            <div class="flex flex-wrap items-center justify-between
                        gap-3 border-t border-border-default p-4">

                <span class="text-sm text-content-secondary">

                    {#if locations.length > 0}
                        Showing {offset + 1}–{offset + locations.length}
                    {:else}
                        No locations on this page
                    {/if}

                </span>

                <div class="flex gap-2">

                    <button
                            type="button"
                            disabled={offset === 0}
                            onclick={() => loadPage(
                            Math.max(0, offset - PAGE_SIZE)
                        )}
                            class="rounded-lg border border-border-default
                               px-3 py-2 text-sm text-content-secondary
                               hover:bg-surface-hover disabled:opacity-40"
                    >
                        Previous
                    </button>

                    <button
                            type="button"
                            disabled={!hasNextPage}
                            onclick={() => loadPage(offset + PAGE_SIZE)}
                            class="rounded-lg border border-border-default
                               px-3 py-2 text-sm text-content-secondary
                               hover:bg-surface-hover disabled:opacity-40"
                    >
                        Next
                    </button>

                </div>

            </div>

        {/if}

    </div>

</div>