<script lang="ts">

    import type {
        FuelObservation
    } from '../../lib/api/fuelIntelligence'

    let {
        observations,
        label
    }: {
        observations: FuelObservation[]
        label: string
    } = $props()

    let canvas: HTMLCanvasElement | undefined =
        $state()

    let validPrices = $derived(
        observations
            .map(item => item[1])
            .filter(
                (value): value is number =>
                    value !== null &&
                    Number.isFinite(value)
            )
    )

    let minimum = $derived(
        validPrices.length > 0
            ? Math.min(...validPrices)
            : null
    )

    let maximum = $derived(
        validPrices.length > 0
            ? Math.max(...validPrices)
            : null
    )

    function formatPrice(value: number): string {

        return `$${value.toFixed(3)}`
    }

    $effect(() => {

        const element = canvas

        const records = observations

        if (!element) return

        const context = element.getContext('2d')

        if (!context) return

        const width = element.width

        const height = element.height

        context.clearRect(
            0,
            0,
            width,
            height
        )

        const values = records
            .map(item => item[1])
            .filter(
                (value): value is number =>
                    value !== null &&
                    Number.isFinite(value)
            )

        if (values.length === 0) return

        const left = 72

        const right = width - 24

        const top = 20

        const bottom = height - 38

        const minimumValue = Math.min(...values)

        const maximumValue = Math.max(...values)

        const padding = Math.max(
            0.15,
            (maximumValue - minimumValue) * 0.1
        )

        const lower = Math.max(
            0,
            minimumValue - padding
        )

        const upper = maximumValue + padding

        const textColor =
            getComputedStyle(element).color

        function positionX(index: number): number {

            return left +
                index /
                Math.max(1, records.length - 1) *
                (right - left)
        }

        function positionY(value: number): number {

            return bottom -
                (value - lower) /
                (upper - lower) *
                (bottom - top)
        }

        context.font = '12px system-ui'

        context.lineWidth = 1

        context.textBaseline = 'middle'

        for (let index = 0; index <= 4; index++) {

            const price =
                lower + (upper - lower) * index / 4

            const y = positionY(price)

            context.strokeStyle =
                'rgba(148, 163, 184, 0.22)'

            context.beginPath()

            context.moveTo(left, y)

            context.lineTo(right, y)

            context.stroke()

            context.fillStyle = textColor

            context.textAlign = 'right'

            context.fillText(
                `$${price.toFixed(2)}`,
                left - 10,
                y
            )
        }

        context.strokeStyle = '#4296d2'

        context.lineWidth = 2.5

        context.lineJoin = 'round'

        context.beginPath()

        let drawing = false

        records.forEach((record, index) => {

            const price = record[1]

            if (
                price === null ||
                !Number.isFinite(price)
            ) {

                drawing = false

                return
            }

            const x = positionX(index)

            const y = positionY(price)

            if (drawing) {

                context.lineTo(x, y)

            } else {

                context.moveTo(x, y)

                drawing = true
            }
        })

        context.stroke()

        const tickCount = Math.min(
            5,
            records.length
        )

        for (let index = 0; index < tickCount; index++) {

            const recordIndex = Math.round(
                index *
                (records.length - 1) /
                Math.max(1, tickCount - 1)
            )

            context.fillStyle = textColor

            context.textAlign =
                index === 0
                    ? 'left'
                    : index === tickCount - 1
                        ? 'right'
                        : 'center'

            context.fillText(
                records[recordIndex][0],
                positionX(recordIndex),
                bottom + 22
            )
        }
    })

</script>

<section
        class="rounded-xl border border-border-default p-4 space-y-4"
>

    <div class="flex flex-wrap items-start justify-between gap-3">

        <div>

            <h2 class="font-semibold text-base">
                Historical fuel prices
            </h2>

            <p class="text-xs text-content-secondary mt-1">
                {label} · USD per gallon
            </p>

        </div>

        {#if minimum !== null && maximum !== null}

            <div class="text-right text-sm">

                <p class="text-content-secondary text-xs">
                    Selected period range
                </p>

                <p class="font-semibold tabular-nums">
                    {formatPrice(minimum)}
                    –
                    {formatPrice(maximum)}
                </p>

            </div>

        {/if}

    </div>

    {#if validPrices.length > 0}

        <div class="overflow-x-auto">

            <canvas
                    bind:this={canvas}
                    width="1000"
                    height="280"
                    class="w-full min-w-[600px] text-content-secondary"
                    aria-label={`Historical fuel price chart for ${label}`}
            >
                Historical weekly fuel prices.
            </canvas>

        </div>

    {:else}

        <p class="text-sm text-content-secondary">
            No reported prices are available for this period.
        </p>

    {/if}

</section>