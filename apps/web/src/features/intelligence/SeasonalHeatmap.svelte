<script lang="ts">

    type Observation = Record<string, unknown>

    let {
        records,
        identityField,
        labelField,
        title,
        description
    }: {
        records: Observation[]
        identityField: string
        labelField: string
        title: string
        description: string
    } = $props()

    const months = [
        'Jan', 'Feb', 'Mar', 'Apr',
        'May', 'Jun', 'Jul', 'Aug',
        'Sep', 'Oct', 'Nov', 'Dec'
    ]

    const legend = [
        { color: '#214c80', label: 'Below 80' },
        { color: '#4a83ae', label: '80–<100' },
        { color: '#64748b', label: '100–<110' },
        { color: '#b27832', label: '110–<120' },
        { color: '#ae511f', label: '120 or above' },
        { color: '#273449', label: 'Insufficient evidence' }
    ]

    let search = $state('')

    let groups = $derived.by(() => {

        const grouped = new globalThis.Map<
            string,
            {
                label: string
                observations: Record<number, Observation>
            }
        >()

        for (const observation of records) {

            const identity = String(
                observation[identityField]
            )

            if (!grouped.has(identity)) {

                grouped.set(identity, {
                    label: String(observation[labelField]),
                    observations: {}
                })
            }

            const group = grouped.get(identity)!

            group.observations[
                Number(observation.month)
                ] = observation
        }

        return Array.from(grouped.entries())
            .map(([identity, group]) => ({
                identity,
                ...group
            }))
            .filter(group =>
                group.label.toLowerCase()
                    .includes(search.toLowerCase().trim())
            )
            .sort((a, b) =>
                a.label.localeCompare(b.label)
            )
    })

    function qualified(
        observation: Observation | undefined
    ): boolean {

        if (!observation) return false

        if (observation.profile_qualified === false) {
            return false
        }

        if (
            typeof observation.historical_years === 'number' &&
            observation.historical_years < 3
        ) {
            return false
        }

        return typeof observation.median_index === 'number'
            && Number.isFinite(observation.median_index)
    }

    function color(
        observation: Observation | undefined
    ): string {

        if (!qualified(observation)) {
            return '#273449'
        }

        const index = Number(observation?.median_index)

        if (index < 80) return '#214c80'
        if (index < 100) return '#4a83ae'
        if (index < 110) return '#64748b'
        if (index < 120) return '#b27832'

        return '#ae511f'
    }

    function value(
        observation: Observation | undefined
    ): string {

        return qualified(observation)
            ? Number(observation?.median_index).toFixed(0)
            : '—'
    }

</script>

<section class="rounded-xl border border-border-default">

    <div class="p-4 space-y-3">

        <h2 class="font-semibold text-base">
            {title}
        </h2>

        <p class="text-sm text-content-secondary">
            {description}
        </p>

        <input
                type="search"
                bind:value={search}
                placeholder="Filter geographic areas"
                aria-label="Filter heatmap geographic areas"
                class="rounded-lg border border-border-default bg-transparent px-3 py-2 text-sm"
        />

    </div>

    <div class="overflow-auto max-h-[540px]">

        <table class="w-full text-xs border-separate border-spacing-1">

            <thead>

            <tr>

                <th scope="col" class="text-left px-2">
                    Geographic area
                </th>

                {#each months as month}

                    <th scope="col" class="p-2">
                        {month}
                    </th>

                {/each}

            </tr>

            </thead>

            <tbody>

            {#each groups as group (group.identity)}

                <tr>

                    <th
                            scope="row"
                            class="text-left font-normal px-2 whitespace-nowrap"
                    >
                        {group.label}
                    </th>

                    {#each months as month, index}

                        {@const observation =
                            group.observations[index + 1]}

                        <td
                                class="rounded-sm text-center text-white min-w-10 px-2 py-2 tabular-nums"
                                style={`background: ${color(observation)}`}
                                title={`${group.label} — ${month}: ${value(observation)}`}
                        >
                            {value(observation)}
                        </td>

                    {/each}

                </tr>

            {:else}

                <tr>
                    <td colspan="13" class="text-center p-4">
                        No matching geographic areas.
                    </td>
                </tr>

            {/each}

            </tbody>

        </table>

    </div>

    <div class="p-4 flex flex-wrap gap-4">

        {#each legend as item}

            <div class="flex items-center gap-2">

                <span
                        class="w-3 h-3 rounded-sm"
                        style={`background: ${item.color}`}
                ></span>

                <span class="text-xs text-content-secondary">
                    {item.label}
                </span>

            </div>

        {/each}

    </div>

    <p class="px-4 pb-4 text-xs text-content-secondary">
        Index 100 represents average daily annual activity.
        Missing or insufficient baseline evidence is not treated as zero.
    </p>

</section>