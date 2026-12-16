
<script lang="ts">
    import type {
        CargoRegistrationData,
        CargoPackagingType,
        CargoOrientationPolicy
    } from '../../lib/api/cargo'

    interface Props {
        onSubmit: (data: CargoRegistrationData) => Promise<void>
        onCancel: () => void
    }

    let { onSubmit, onCancel }: Props = $props()

    let name = $state('')
    let reference = $state('')
    let description = $state('')

    let weightKg = $state('')
    let lengthMm = $state('')
    let widthMm = $state('')
    let heightMm = $state('')

    type OptionalBoolean = 'UNKNOWN' | 'YES' | 'NO'

    let packagingType =
        $state<CargoPackagingType>('UNKNOWN')

    let packagingEnclosed =
        $state<OptionalBoolean>('UNKNOWN')

    let packagingPalletized =
        $state<OptionalBoolean>('UNKNOWN')

    let stackable =
        $state<OptionalBoolean>('UNKNOWN')

    let maxSupportedWeightKg = $state('')

    let floorPlacementRequired =
        $state<OptionalBoolean>('UNKNOWN')

    let orientationPolicy =
        $state<CargoOrientationPolicy>('UNKNOWN')

    const packagingOptions: {
        value: CargoPackagingType
        label: string
    }[] = [
        { value: 'UNKNOWN', label: 'Unknown' },
        { value: 'UNPACKAGED', label: 'Unpackaged' },
        { value: 'PALLETIZED', label: 'Palletized' },
        { value: 'CRATED', label: 'Crated' },
        { value: 'CARTON', label: 'Carton' },
        { value: 'CONTAINERIZED', label: 'Containerized' },
        { value: 'DRUM', label: 'Drum' },
        { value: 'BAGGED', label: 'Bagged' },
        { value: 'OTHER', label: 'Other' }
    ]

    const booleanOptions: {
        value: OptionalBoolean
        label: string
    }[] = [
        { value: 'UNKNOWN', label: 'Unknown' },
        { value: 'YES', label: 'Yes' },
        { value: 'NO', label: 'No' }
    ]

    let submitting = $state(false)
    let error = $state<string | null>(null)

    function optionalText(value: string): string | null {
        const normalized = value.trim()
        return normalized.length > 0 ? normalized : null
    }

    function optionalDimension(
        value: string,
        label: string
    ): number | null {
        const trimmed = value.trim()

        if (!trimmed) return null

        if (!/^\d+$/.test(trimmed)) {
            throw new Error(`${label} must be a whole number`)
        }

        const parsed = Number(trimmed)

        if (!Number.isSafeInteger(parsed) || parsed <= 0) {
            throw new Error(`${label} must be a positive integer`)
        }

        return parsed
    }

    function optionalWeightGrams(value: string): number | null {
        const trimmed = value.trim()

        if (!trimmed) return null

        if (!/^\d+(?:\.\d{1,3})?$/.test(trimmed)) {
            throw new Error(
                'Weight must be a positive number with at most 3 decimal places'
            )
        }

        const grams = Number(trimmed) * 1000
        const rounded = Math.round(grams)

        if (!Number.isSafeInteger(rounded) || rounded <= 0) {
            throw new Error('Weight must be greater than zero')
        }

        return rounded
    }

    function optionalBoolean(
        value: OptionalBoolean
    ): boolean | null {
        switch (value) {
            case 'YES': return true
            case 'NO': return false
            default: return null
        }
    }

    function supportedWeightGrams(): number | null {

        if (stackable === 'UNKNOWN') {
            return null
        }

        if (stackable === 'NO') {
            return 0
        }

        const trimmed = maxSupportedWeightKg.trim()

        if (!trimmed) {
            return null
        }

        if (!/^\d+(?:\.\d{1,3})?$/.test(trimmed)) {
            throw new Error(
                'Maximum supported weight must be a non-negative number with at most 3 decimal places'
            )
        }

        const grams = Math.round(Number(trimmed) * 1000)

        if (!Number.isSafeInteger(grams) || grams < 0) {
            throw new Error(
                'Maximum supported weight must be a valid non-negative weight'
            )
        }

        return grams
    }

    async function handleSubmit(event: SubmitEvent) {
        event.preventDefault()
        if (submitting) return

        error = null

        try {
            if (!name.trim()) {
                throw new Error('Cargo name is required')
            }

            const length = optionalDimension(lengthMm, 'Length')
            const width = optionalDimension(widthMm, 'Width')
            const height = optionalDimension(heightMm, 'Height')

            const dimensions = [length, width, height]
            const provided = dimensions.filter(
                value => value !== null
            ).length

            if (provided !== 0 && provided !== 3) {
                throw new Error(
                    'Length, width, and height must be provided together'
                )
            }

            const data: CargoRegistrationData = {
                name: name.trim(),
                reference: optionalText(reference),
                description: optionalText(description),
                weightGrams: optionalWeightGrams(weightKg),
                lengthMm: length,
                widthMm: width,
                heightMm: height,
                packagingType,
                packagingEnclosed:
                    optionalBoolean(packagingEnclosed),
                packagingPalletized:
                    optionalBoolean(packagingPalletized),
                stackable: optionalBoolean(stackable),
                maxSupportedWeightGrams:
                    supportedWeightGrams(),
                floorPlacementRequired:
                    optionalBoolean(floorPlacementRequired),
                orientationPolicy
            }

            submitting = true
            await onSubmit(data)
        } catch (err) {
            error = err instanceof Error
                ? err.message
                : 'Unable to register cargo'
        } finally {
            submitting = false
        }
    }
</script>

<form
        onsubmit={handleSubmit}
        class="space-y-6 rounded-xl border border-border-strong
         bg-surface-panel p-6"
>
    <div class="flex items-center justify-between">
        <h4 class="text-lg font-semibold text-white">
            Register Cargo
        </h4>

        <button
                type="button"
                onclick={onCancel}
                disabled={submitting}
                class="text-sm text-content-secondary hover:text-white"
        >
            Cancel
        </button>
    </div>

    {#if error}
        <div
                role="alert"
                class="rounded-lg border border-red-800
             bg-red-950/40 p-3 text-sm text-red-300"
        >
            {error}
        </div>
    {/if}

    <div class="grid gap-4 md:grid-cols-2">
        <label class="block">
      <span class="text-sm text-content-secondary">
        Cargo Name *
      </span>

            <input
                    type="text"
                    bind:value={name}
                    maxlength="255"
                    required
                    placeholder="Portable Generator"
                    class="mt-2 w-full rounded-lg border border-border-strong
               bg-surface-base px-3 py-2 text-sm text-white"
            />
        </label>

        <label class="block">
      <span class="text-sm text-content-secondary">
        Reference / SKU
      </span>

            <input
                    type="text"
                    bind:value={reference}
                    maxlength="255"
                    placeholder="GEN-001"
                    class="mt-2 w-full rounded-lg border border-border-strong
               bg-surface-base px-3 py-2 text-sm text-white"
            />
        </label>
    </div>

    <label class="block">
    <span class="text-sm text-content-secondary">
      Description
    </span>

        <textarea
                bind:value={description}
                rows="3"
                placeholder="Additional cargo information"
                class="mt-2 w-full rounded-lg border border-border-strong
             bg-surface-base px-3 py-2 text-sm text-white"
        ></textarea>
    </label>

    <div class="border-t border-border-default pt-5">
        <h5 class="font-medium text-white">
            Physical Measurements
        </h5>

        <p class="mt-1 text-xs text-content-secondary">
            Enter the gross weight and outer dimensions of one
            transportation handling unit, including its packaging.
            Measurements are optional. If dimensions are supplied,
            all three must be provided.
        </p>

        <div class="mt-4 grid gap-4 md:grid-cols-4">
            <label class="block">
        <span class="text-sm text-content-secondary">
          Gross Weight (kg)
        </span>

                <input
                        type="text"
                        inputmode="decimal"
                        bind:value={weightKg}
                        placeholder="150"
                        class="mt-2 w-full rounded-lg border border-border-strong
                 bg-surface-base px-3 py-2 text-sm text-white"
                />
            </label>

            <label class="block">
        <span class="text-sm text-content-secondary">
          Length (mm)
        </span>

                <input
                        type="text"
                        inputmode="numeric"
                        bind:value={lengthMm}
                        placeholder="1200"
                        class="mt-2 w-full rounded-lg border border-border-strong
                 bg-surface-base px-3 py-2 text-sm text-white"
                />
            </label>

            <label class="block">
        <span class="text-sm text-content-secondary">
          Width (mm)
        </span>

                <input
                        type="text"
                        inputmode="numeric"
                        bind:value={widthMm}
                        placeholder="800"
                        class="mt-2 w-full rounded-lg border border-border-strong
                 bg-surface-base px-3 py-2 text-sm text-white"
                />
            </label>

            <label class="block">
        <span class="text-sm text-content-secondary">
          Height (mm)
        </span>

                <input
                        type="text"
                        inputmode="numeric"
                        bind:value={heightMm}
                        placeholder="1000"
                        class="mt-2 w-full rounded-lg border border-border-strong
                 bg-surface-base px-3 py-2 text-sm text-white"
                />
            </label>
        </div>
    </div>

    <details class="rounded-lg border border-border-default">
        <summary class="cursor-pointer p-4 font-medium text-white">
            Packaging and Handling (Optional)
        </summary>

        <div class="space-y-6 border-t border-border-default p-4">

            <p class="text-xs text-content-secondary">
                These characteristics determine whether cargo may
                be rotated, elevated, or used to support other cargo.
                Leave unverified characteristics as Unknown.
            </p>

            <fieldset disabled={submitting} class="space-y-4">
                <legend class="font-medium text-white">
                    Packaging
                </legend>

                <div class="grid gap-4 md:grid-cols-3">

                    <label class="block">
                        <span class="text-sm text-content-secondary">
                            Packaging Type
                        </span>

                        <select
                                bind:value={packagingType}
                                class="mt-2 w-full rounded-lg border
                                border-border-strong bg-surface-base
                                px-3 py-2 text-sm text-white"
                        >
                            {#each packagingOptions as option}
                                <option value={option.value}>
                                    {option.label}
                                </option>
                            {/each}
                        </select>
                    </label>

                    <label class="block">
                        <span class="text-sm text-content-secondary">
                            Enclosed Packaging
                        </span>

                        <select
                                bind:value={packagingEnclosed}
                                class="mt-2 w-full rounded-lg border
                                border-border-strong bg-surface-base
                                px-3 py-2 text-sm text-white"
                        >
                            {#each booleanOptions as option}
                                <option value={option.value}>
                                    {option.label}
                                </option>
                            {/each}
                        </select>
                    </label>

                    <label class="block">
                        <span class="text-sm text-content-secondary">
                            Palletized
                        </span>

                        <select
                                bind:value={packagingPalletized}
                                class="mt-2 w-full rounded-lg border
                                border-border-strong bg-surface-base
                                px-3 py-2 text-sm text-white"
                        >
                            {#each booleanOptions as option}
                                <option value={option.value}>
                                    {option.label}
                                </option>
                            {/each}
                        </select>
                    </label>

                </div>
            </fieldset>

            <fieldset disabled={submitting} class="space-y-4">
                <legend class="font-medium text-white">
                    Handling Constraints
                </legend>

                <div class="grid gap-4 md:grid-cols-2">

                    <label class="block">
                        <span class="text-sm text-content-secondary">
                            Can Support Cargo Above
                        </span>

                        <select
                                bind:value={stackable}
                                onchange={(event) => {
                                    if (event.currentTarget.value !== 'YES') {
                                        maxSupportedWeightKg = ''
                                    }
                                }}
                                class="mt-2 w-full rounded-lg border
                                border-border-strong bg-surface-base
                                px-3 py-2 text-sm text-white"
                        >
                            {#each booleanOptions as option}
                                <option value={option.value}>
                                    {option.label}
                                </option>
                            {/each}
                        </select>

                        <span class="mt-1 block text-xs
                        text-content-secondary">
                            Whether this handling unit can bear
                            the weight of other cargo.
                        </span>
                    </label>

                    <label class="block">
                        <span class="text-sm text-content-secondary">
                            Maximum Supported Weight (kg)
                        </span>

                        <input
                                type="text"
                                inputmode="decimal"
                                bind:value={maxSupportedWeightKg}
                                disabled={stackable !== 'YES'}
                                placeholder="Not specified"
                                class="mt-2 w-full rounded-lg border
                                border-border-strong bg-surface-base
                                px-3 py-2 text-sm text-white
                                disabled:opacity-50"
                        />

                        <span class="mt-1 block text-xs
                        text-content-secondary">
                            Combined weight permitted above this
                            unit. Unknown capacity does not
                            authorize stacking.
                        </span>
                    </label>

                    <label class="block">
                        <span class="text-sm text-content-secondary">
                            Requires Floor Placement
                        </span>

                        <select
                                bind:value={floorPlacementRequired}
                                class="mt-2 w-full rounded-lg border
                                border-border-strong bg-surface-base
                                px-3 py-2 text-sm text-white"
                        >
                            {#each booleanOptions as option}
                                <option value={option.value}>
                                    {option.label}
                                </option>
                            {/each}
                        </select>

                        <span class="mt-1 block text-xs
                        text-content-secondary">
                            Select No only when elevated placement
                            is permitted.
                        </span>
                    </label>

                    <label class="block">
                        <span class="text-sm text-content-secondary">
                            Orientation
                        </span>

                        <select
                                bind:value={orientationPolicy}
                                class="mt-2 w-full rounded-lg border
                                border-border-strong bg-surface-base
                                px-3 py-2 text-sm text-white"
                        >
                            <option value="UNKNOWN">
                                Unknown
                            </option>

                            <option value="FIXED_UPRIGHT">
                                Fixed Upright
                            </option>

                            <option value="ROTATABLE_UPRIGHT">
                                Horizontally Rotatable
                            </option>
                        </select>

                        <span class="mt-1 block text-xs
                        text-content-secondary">
                            Horizontal rotation permits a
                            90-degree turn without tipping
                            the cargo onto its side.
                        </span>
                    </label>

                </div>
            </fieldset>

            <div class="rounded-lg border border-border-default
            bg-surface-base p-3 text-xs text-content-secondary">
                Packaging type alone does not establish structural
                strength. Use verified handling specifications
                when registering real cargo.
            </div>

        </div>
    </details>

    <div class="flex justify-end gap-3 border-t border-border-default pt-5">
        <button
                type="button"
                onclick={onCancel}
                disabled={submitting}
                class="rounded-lg bg-surface-elevated px-4 py-2
             text-sm text-white hover:bg-surface-hover"
        >
            Cancel
        </button>

        <button
                type="submit"
                disabled={submitting}
                class="rounded-lg bg-action-primary px-4 py-2
             text-sm font-medium text-action-text
             hover:bg-action-accent disabled:opacity-50"
        >
            {submitting ? 'Registering...' : 'Register Cargo'}
        </button>
    </div>
</form>
