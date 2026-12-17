<script lang="ts">
    import { onMount } from 'svelte'

    import {
        getLocation,
        getLocations,
        type OperationalLocation
    } from '../../lib/api/locations'

    interface Props {
        label: string
        selectedId?: string
        disabled?: boolean
    }

    let {
        label,
        selectedId = $bindable(''),
        disabled = false
    }: Props = $props()

    const PAGE_SIZE = 50

    let locations = $state<OperationalLocation[]>([])

    let selectedLocation =
        $state<OperationalLocation | null>(null)

    let offset = $state(0)
    let hasNextPage = $state(false)

    let loading = $state(true)
    let error = $state<string | null>(null)

    let selectionError = $state<string | null>(null)

    let pageRequest: AbortController | null = null

    const selectionRequest = new AbortController()

    let destroyed = false

    let selectedOnPage = $derived(
        locations.some(location => location.id === selectedId)
    )

    function formatLocation(
        location: OperationalLocation
    ): string {

        const place = [
            location.city,
            location.stateProvince,
            location.countryCode
        ].filter(Boolean).join(', ')

        return `${location.name} — ${place}`
    }

    async function loadPage(
        requestedOffset: number
    ): Promise<void> {

        if (destroyed) return

        pageRequest?.abort()

        const controller = new AbortController()

        pageRequest = controller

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

            const match = locations.find(
                location => location.id === selectedId
            )

            if (match) {
                selectedLocation = match
                selectionError = null
            }

        } catch (failure) {

            if (destroyed || controller.signal.aborted) {
                return
            }

            error = failure instanceof Error
                ? failure.message
                : 'Unable to retrieve operational locations.'

        } finally {

            if (!destroyed && pageRequest === controller) {

                loading = false
                pageRequest = null
            }
        }
    }

    async function loadExistingSelection(): Promise<void> {

        const locationId = selectedId

        if (!locationId) return

        try {

            const location = await getLocation(
                locationId,
                selectionRequest.signal
            )

            if (
                !destroyed &&
                !selectionRequest.signal.aborted &&
                selectedId === locationId
            ) {

                selectedLocation = location
                selectionError = null
            }

        } catch (failure) {

            if (
                destroyed ||
                selectionRequest.signal.aborted ||
                selectedId !== locationId
            ) {
                return
            }

            selectionError = failure instanceof Error
                ? failure.message
                : 'Unable to retrieve the selected location.'
        }
    }

    function selectLocation(
        event: Event
    ): void {

        const value =
            (event.currentTarget as HTMLSelectElement).value

        selectedId = value

        selectionError = null

        if (!value) {

            selectedLocation = null
            return
        }

        const location = locations.find(
            item => item.id === value
        )

        if (location) {
            selectedLocation = location
        }
    }

    onMount(() => {

        void loadPage(0)

        void loadExistingSelection()

        return () => {

            destroyed = true

            pageRequest?.abort()
            selectionRequest.abort()
        }
    })
</script>

<div class="space-y-2">

    <label class="block text-sm text-content-secondary">

        {label}

        <select
                value={selectedId}
                onchange={selectLocation}
                disabled={disabled || (loading && locations.length === 0)}
                required
                class="mt-1 w-full rounded-lg border border-border-default
                   bg-surface-base px-3 py-2.5 text-sm text-white
                   focus:border-action-accent focus:outline-none
                   disabled:opacity-50"
        >

            <option value="">
                Select operational location
            </option>

            {#if selectedId && !selectedOnPage}

                <option value={selectedId}>

                    {selectedLocation?.id === selectedId
                        ? formatLocation(selectedLocation)
                        : 'Previously selected location'}

                </option>

            {/if}

            {#each locations as location (location.id)}

                <option value={location.id}>
                    {formatLocation(location)}
                </option>

            {/each}

        </select>

    </label>

    {#if loading}

        <p role="status" class="text-xs text-content-secondary">
            Loading locations...
        </p>

    {:else if error}

        <div class="space-y-2">

            <p role="alert" class="text-xs text-red-400">
                {error}
            </p>

            <button
                    type="button"
                    disabled={disabled}
                    onclick={() => loadPage(offset)}
                    class="rounded-md border border-border-default
                       px-3 py-1.5 text-xs text-content-secondary
                       hover:bg-surface-hover disabled:opacity-40"
            >
                Retry
            </button>

        </div>

    {:else}

        {#if locations.length === 0 && offset === 0}

            <p class="text-xs text-content-secondary">
                No operational locations registered.
            </p>

        {:else if locations.length > 0 || offset > 0}

            <div class="flex flex-wrap items-center
                        justify-between gap-2">

                <span class="text-xs text-content-secondary">

                    {#if locations.length > 0}
                        {offset + 1}–{offset + locations.length}
                    {:else}
                        No locations on this page
                    {/if}

                </span>

                <div class="flex gap-2">

                    <button
                            type="button"
                            disabled={disabled || offset === 0}
                            onclick={() => loadPage(
                            Math.max(0, offset - PAGE_SIZE)
                        )}
                            class="rounded-md border border-border-default
                               px-2.5 py-1 text-xs text-content-secondary
                               hover:bg-surface-hover disabled:opacity-40"
                    >
                        Previous
                    </button>

                    <button
                            type="button"
                            disabled={disabled || !hasNextPage}
                            onclick={() => loadPage(offset + PAGE_SIZE)}
                            class="rounded-md border border-border-default
                               px-2.5 py-1 text-xs text-content-secondary
                               hover:bg-surface-hover disabled:opacity-40"
                    >
                        Next
                    </button>

                </div>

            </div>

        {/if}

    {/if}

    {#if selectionError}

        <p role="alert" class="text-xs text-red-400">
            {selectionError}
        </p>

    {/if}

</div>