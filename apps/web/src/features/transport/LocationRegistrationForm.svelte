<script lang="ts">
    import type {
        LocationType,
        OperationalLocationRegistrationData
    } from '../../lib/api/locations'

    interface Props {
        onSubmit: (
            data: OperationalLocationRegistrationData
        ) => Promise<void>

        onCancel: () => void
    }

    let {
        onSubmit,
        onCancel
    }: Props = $props()

    const locationTypes: {
        value: LocationType
        label: string
    }[] = [
        { value: 'WAREHOUSE', label: 'Warehouse' },
        { value: 'DISTRIBUTION_CENTER', label: 'Distribution center' },
        { value: 'RETAIL', label: 'Retail' },
        { value: 'MANUFACTURING', label: 'Manufacturing' },
        { value: 'TERMINAL', label: 'Terminal' },
        { value: 'PORT', label: 'Port' },
        { value: 'RAIL_TERMINAL', label: 'Rail terminal' },
        { value: 'AGRICULTURAL', label: 'Agricultural' },
        { value: 'CONSTRUCTION_SITE', label: 'Construction site' },
        { value: 'CUSTOMER_SITE', label: 'Customer site' },
        { value: 'STAGING_AREA', label: 'Staging area' },
        { value: 'OTHER', label: 'Other' }
    ]

    const inputClass =
        'mt-1 w-full rounded-lg border border-border-default ' +
        'bg-surface-base px-3 py-2.5 text-sm text-white ' +
        'focus:border-action-accent focus:outline-none'

    let name = $state('')
    let locationType = $state<LocationType | ''>('')

    let streetAddress = $state('')
    let streetAddressLine2 = $state('')
    let city = $state('')
    let stateProvince = $state('')
    let postalCode = $state('')
    let countryCode = $state('')

    let latitude = $state<number | undefined>(undefined)
    let longitude = $state<number | undefined>(undefined)

    let saving = $state(false)
    let error = $state<string | null>(null)

    function optionalText(value: string): string | null {

        const normalized = value.trim()

        return normalized.length > 0
            ? normalized
            : null
    }

    async function submit(event: SubmitEvent): Promise<void> {

        event.preventDefault()

        if (saving) return

        error = null

        if (!name.trim()) {
            error = 'Location name is required.'
            return
        }

        if (!locationType) {
            error = 'Select a location type.'
            return
        }

        const country = countryCode.trim().toUpperCase()

        if (!/^[A-Z]{2}$/.test(country)) {
            error = 'Enter a two-letter country code.'
            return
        }

        if (
            typeof latitude !== 'number' ||
            !Number.isFinite(latitude) ||
            latitude < -90 ||
            latitude > 90
        ) {
            error = 'Latitude must be between -90 and 90 degrees.'
            return
        }

        if (
            typeof longitude !== 'number' ||
            !Number.isFinite(longitude) ||
            longitude < -180 ||
            longitude > 180
        ) {
            error = 'Longitude must be between -180 and 180 degrees.'
            return
        }

        saving = true

        try {

            await onSubmit({
                name: name.trim(),
                locationType,
                streetAddress: optionalText(streetAddress),
                streetAddressLine2: optionalText(streetAddressLine2),
                city: optionalText(city),
                stateProvince: optionalText(stateProvince),
                postalCode: optionalText(postalCode),
                countryCode: country,
                latitude,
                longitude
            })

        } catch (failure) {

            error = failure instanceof Error
                ? failure.message
                : 'Unable to register operational location.'

        } finally {

            saving = false
        }
    }
</script>

<div class="rounded-xl border border-border-default bg-surface-panel p-6">

    <h4 class="text-lg font-semibold text-white">
        Register operational location
    </h4>

    <form
            class="mt-6 space-y-6"
            onsubmit={submit}
    >

        <fieldset disabled={saving} class="space-y-6">

            <div class="grid gap-4 md:grid-cols-2">

                <label class="text-sm text-content-secondary">
                    Location name
                    <input
                            class={inputClass}
                            type="text"
                            bind:value={name}
                            maxlength={255}
                            required
                    />
                </label>

                <label class="text-sm text-content-secondary">
                    Location type
                    <select
                            class={inputClass}
                            bind:value={locationType}
                            required
                    >
                        <option value="">Select location type</option>

                        {#each locationTypes as type (type.value)}
                            <option value={type.value}>
                                {type.label}
                            </option>
                        {/each}
                    </select>
                </label>

            </div>

            <section class="space-y-4">

                <div>
                    <h5 class="font-medium text-white">
                        Physical address
                    </h5>

                    <p class="mt-1 text-xs text-content-secondary">
                        Address fields are optional except country code.
                    </p>
                </div>

                <div class="grid gap-4 md:grid-cols-2">

                    <label class="text-sm text-content-secondary">
                        Street address
                        <input
                                class={inputClass}
                                type="text"
                                bind:value={streetAddress}
                                maxlength={255}
                        />
                    </label>

                    <label class="text-sm text-content-secondary">
                        Address line 2
                        <input
                                class={inputClass}
                                type="text"
                                bind:value={streetAddressLine2}
                                maxlength={255}
                        />
                    </label>

                    <label class="text-sm text-content-secondary">
                        City
                        <input
                                class={inputClass}
                                type="text"
                                bind:value={city}
                                maxlength={150}
                        />
                    </label>

                    <label class="text-sm text-content-secondary">
                        State or province
                        <input
                                class={inputClass}
                                type="text"
                                bind:value={stateProvince}
                                maxlength={100}
                        />
                    </label>

                    <label class="text-sm text-content-secondary">
                        Postal code
                        <input
                                class={inputClass}
                                type="text"
                                bind:value={postalCode}
                                maxlength={30}
                        />
                    </label>

                    <label class="text-sm text-content-secondary">
                        Country code
                        <input
                                class={inputClass}
                                type="text"
                                bind:value={countryCode}
                                maxlength={2}
                                placeholder="US"
                                required
                        />
                    </label>

                </div>

            </section>

            <section class="space-y-4">

                <div>
                    <h5 class="font-medium text-white">
                        Geographic coordinates
                    </h5>

                    <p class="mt-1 text-xs text-content-secondary">
                        Enter the actual location coordinates in decimal degrees.
                    </p>
                </div>

                <div class="grid gap-4 md:grid-cols-2">

                    <label class="text-sm text-content-secondary">
                        Latitude
                        <input
                                class={inputClass}
                                type="number"
                                bind:value={latitude}
                                min={-90}
                                max={90}
                                step="any"
                                placeholder="39.7392"
                                required
                        />
                    </label>

                    <label class="text-sm text-content-secondary">
                        Longitude
                        <input
                                class={inputClass}
                                type="number"
                                bind:value={longitude}
                                min={-180}
                                max={180}
                                step="any"
                                placeholder="-104.9903"
                                required
                        />
                    </label>

                </div>

            </section>

        </fieldset>

        {#if error}
            <p role="alert" class="text-sm text-red-400">
                {error}
            </p>
        {/if}

        <div class="flex flex-wrap justify-end gap-3 border-t border-border-default pt-5">

            <button
                    type="button"
                    onclick={onCancel}
                    disabled={saving}
                    class="rounded-lg border border-border-default
                       px-4 py-2.5 text-sm text-content-secondary
                       hover:bg-surface-hover disabled:opacity-50"
            >
                Cancel
            </button>

            <button
                    type="submit"
                    disabled={saving}
                    class="rounded-lg bg-action-primary px-4 py-2.5
                       text-sm font-medium text-action-text
                       hover:bg-action-accent disabled:opacity-50"
            >
                {saving ? 'Registering...' : 'Register location'}
            </button>

        </div>

    </form>

</div>