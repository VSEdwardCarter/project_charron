<script lang="ts">
    import { onMount, untrack } from 'svelte'

    import SpatialDemandMap from './SpatialDemandMap.svelte'

    import {
        getSpatialDemand,
        DEFAULT_H3_RESOLUTION,
        type SpatialDemandQuery,
        type SpatialDemandSnapshot
    } from '../../lib/api/spatialDemand'

    import {
        defaultSpatialDemandFilters,
        buildSpatialDemandQuery,
        spatialResolutionForZoom
    } from '../../lib/models/spatialDemandQuery'

    interface Props {
        sandboxMode: boolean
    }

    let { sandboxMode }: Props = $props()

    // ========================================================
    // Workspace state
    // ========================================================

    let filters = $state(
        untrack(() => defaultSpatialDemandFilters(sandboxMode))
    )

    let snapshot: SpatialDemandSnapshot | null = $state(null)

    let loading = $state(false)

    let error = $state('')

    let requestController: AbortController | undefined

    let appliedQuery: SpatialDemandQuery | undefined

    let desiredResolution = DEFAULT_H3_RESOLUTION

    let zoomTimer: ReturnType<typeof setTimeout> | undefined

    const demandCache = new Map<number, SpatialDemandSnapshot>()

    // ========================================================
    // Request coordination
    // ========================================================

    function cancelZoomRefresh(): void {

        if (zoomTimer !== undefined) {

            clearTimeout(zoomTimer)

            zoomTimer = undefined
        }
    }

    async function retrieveDemand(
        query: SpatialDemandQuery
    ): Promise<void> {

        requestController?.abort()

        requestController = undefined

        error = ''

        const cached = demandCache.get(query.resolution)

        if (cached) {

            snapshot = cached
            loading = false

            return
        }

        const controller = new AbortController()

        requestController = controller

        loading = true

        try {

            const result = await getSpatialDemand(
                query,
                controller.signal
            )

            if (
                controller.signal.aborted ||
                requestController !== controller
            ) {

                return
            }

            demandCache.set(query.resolution, result)

            snapshot = result

        } catch (failure) {

            if (
                !controller.signal.aborted &&
                requestController === controller
            ) {

                error = failure instanceof Error
                    ? failure.message
                    : 'Unable to retrieve spatial demand.'
            }

        } finally {

            if (requestController === controller) {

                loading = false
                requestController = undefined
            }
        }
    }

    // ========================================================
    // Explicit delivery-window application
    // ========================================================

    async function loadDemand(): Promise<void> {

        cancelZoomRefresh()

        let query: SpatialDemandQuery

        try {

            query = buildSpatialDemandQuery({
                ...filters,
                resolution: desiredResolution
            })

        } catch (failure) {

            error = failure instanceof Error
                ? failure.message
                : 'Invalid delivery window.'

            return
        }

        demandCache.clear()

        appliedQuery = query

        await retrieveDemand(query)
    }

    function resetFilters(): void {

        filters = defaultSpatialDemandFilters(sandboxMode)

        void loadDemand()
    }

    // ========================================================
    // Adaptive geographic detail
    // ========================================================

    function handleMapZoom(zoom: number): void {

        const resolution = spatialResolutionForZoom(zoom)

        if (resolution === desiredResolution) {

            return
        }

        desiredResolution = resolution

        cancelZoomRefresh()

        if (!appliedQuery) {

            return
        }

        // Cancel obsolete in-flight aggregation requests.

        requestController?.abort()

        requestController = undefined

        loading = false

        zoomTimer = setTimeout(() => {

            zoomTimer = undefined

            if (!appliedQuery) {

                return
            }

            void retrieveDemand({
                ...appliedQuery,
                resolution: desiredResolution
            })

        }, 250)
    }

    // ========================================================
    // Component lifecycle
    // ========================================================

    onMount(() => {

        void loadDemand()

        return () => {

            cancelZoomRefresh()

            requestController?.abort()

            requestController = undefined

            demandCache.clear()

            appliedQuery = undefined
        }
    })
</script>

<section class="space-y-6" aria-busy={loading}>

    <!-- Workspace introduction -->

    <div class="space-y-2">

        <h3 class="text-xl font-semibold">
            Geographic Demand Analysis
        </h3>

        <p class="max-w-4xl text-sm text-content-secondary">
            Understand the geographic distribution of shipment
            demand, identify concentrations of delivery activity,
            and evaluate potential consolidation opportunities.
        </p>

        {#if sandboxMode}
            <p class="text-xs text-amber-300">
                Demonstration workspace
            </p>
        {/if}

    </div>

    <!-- Demand filters -->

    <form
            class="flex flex-wrap items-end gap-4
               rounded-xl border border-border-default
               bg-surface-base p-4"
            onsubmit={(event) => {
            event.preventDefault()
            void loadDemand()
        }}
    >

        <label class="space-y-2">

            <span class="block text-xs text-content-secondary">
                Delivery start (UTC)
            </span>

            <input
                    type="date"
                    required
                    disabled={loading}
                    bind:value={filters.startDate}
                    class="rounded-lg border border-border-strong
                       bg-surface-panel px-3 py-2 text-sm"
            />

        </label>

        <label class="space-y-2">

            <span class="block text-xs text-content-secondary">
                Delivery end (UTC)
            </span>

            <input
                    type="date"
                    required
                    disabled={loading}
                    bind:value={filters.endDate}
                    class="rounded-lg border border-border-strong
                       bg-surface-panel px-3 py-2 text-sm"
            />

        </label>

        <button
                type="submit"
                disabled={loading}
                class="rounded-lg bg-action-primary px-4 py-2
                   text-sm font-medium text-action-text
                   hover:bg-action-accent
                   disabled:cursor-not-allowed
                   disabled:opacity-50"
        >
            {loading ? 'Loading…' : 'Apply filters'}
        </button>

        <button
                type="button"
                disabled={loading}
                onclick={resetFilters}
                class="rounded-lg border border-border-strong
                   px-4 py-2 text-sm hover:bg-surface-hover
                   disabled:cursor-not-allowed
                   disabled:opacity-50"
        >
            Reset filters
        </button>

    </form>

    <!-- Request status -->

    {#if error}

        <div
                role="alert"
                class="rounded-lg border border-red-500/30
                   bg-red-500/10 p-4"
        >
            <p class="text-sm text-red-300">
                {error}
            </p>

            {#if snapshot}
                <p class="mt-2 text-xs text-content-secondary">
                    Showing the last successfully retrieved results.
                    Apply filters to retry.
                </p>
            {/if}
        </div>

    {/if}

    {#if loading}

        <p role="status" class="text-sm text-content-secondary">
            {snapshot
                ? 'Updating shipment demand…'
                : 'Retrieving shipment demand…'}
        </p>

    {/if}

    <!-- Demand summary -->

    {#if snapshot}

        {#if snapshot.totalShipments === 0}

            <p role="status" class="text-sm text-content-secondary">
                No pending shipment demand exists within
                the selected delivery window.
            </p>

        {/if}

        <SpatialDemandMap
            {snapshot}
            onZoomChange={handleMapZoom}
        />

    {/if}

</section>