<script lang="ts">
    import type {
        BusinessReference
    } from '../../lib/api/businessDirectory'

    import type {
        OrganizationOnboardingData,
        OrganizationRegistrationData
    } from '../../lib/api/organizationOnboarding'

    import { untrack } from 'svelte'

    interface Props {
        reference: BusinessReference | null
        onSubmit: (
            data: OrganizationOnboardingData
        ) => Promise<void>
        onCancel: () => void
    }

    let { reference, onSubmit, onCancel }: Props = $props()

    function initialFields(
        selected: BusinessReference | null
    ) {

        return {
            organizationName:
                selected?.dbaName ?? selected?.legalName ?? '',
            legalName: selected?.legalName ?? '',
            dbaName: selected?.dbaName ?? '',
            businessStructure: selected?.businessStructure ?? '',
            countryCode: selected?.countryCode ?? '',
            streetAddress: selected?.streetAddress ?? '',
            streetAddressLine2: '',
            city: selected?.city ?? '',
            stateProvince: selected?.stateProvince ?? '',
            postalCode: selected?.postalCode ?? '',
            businessPhone: '',
            businessEmail: '',
            website: ''
        }
    }

    let fields = $state(
        initialFields(untrack(() => reference))
    )

    type FieldName = keyof typeof fields

    interface FieldDefinition {
        key: FieldName
        label: string
        maxLength: number
        required?: boolean
        type?: 'text' | 'email' | 'tel'
    }

    const identityFields: FieldDefinition[] = [
        {
            key: 'organizationName',
            label: 'Organization name',
            maxLength: 255,
            required: true
        },
        {
            key: 'legalName',
            label: 'Legal business name',
            maxLength: 255,
            required: true
        },
        {
            key: 'dbaName',
            label: 'Doing business as (DBA)',
            maxLength: 255
        },
        {
            key: 'businessStructure',
            label: 'Business structure',
            maxLength: 50
        },
        {
            key: 'countryCode',
            label: 'Country code',
            maxLength: 2,
            required: true
        }
    ]

    const addressFields: FieldDefinition[] = [
        {
            key: 'streetAddress',
            label: 'Street address',
            maxLength: 255
        },
        {
            key: 'streetAddressLine2',
            label: 'Address line 2',
            maxLength: 255
        },
        {
            key: 'city',
            label: 'City',
            maxLength: 120
        },
        {
            key: 'stateProvince',
            label: 'State or province',
            maxLength: 120
        },
        {
            key: 'postalCode',
            label: 'Postal code',
            maxLength: 30
        }
    ]

    const contactFields: FieldDefinition[] = [
        {
            key: 'businessPhone',
            label: 'Business phone',
            maxLength: 50,
            type: 'tel'
        },
        {
            key: 'businessEmail',
            label: 'Business email',
            maxLength: 254,
            type: 'email'
        },
        {
            key: 'website',
            label: 'Website',
            maxLength: 2048
        }
    ]

    interface EditableRegistration
        extends OrganizationRegistrationData {

        key: number
    }

    let nextRegistrationKey = 1

    function initialRegistrations(
        selected: BusinessReference | null
    ): EditableRegistration[] {

        return selected
            ? [{
                key: 0,
                registrationType: selected.registrationType,
                registrationValue: selected.registrationValue
            }]
            : []
    }

    let registrations = $state(
        initialRegistrations(untrack(() => reference))
    )

    let confirmed = $state(false)
    let submitting = $state(false)
    let error: string | null = $state(null)

    const inputClass =
        'mt-2 w-full rounded-lg border border-border-strong ' +
        'bg-surface-base px-3 py-2 text-sm text-white'

    function addRegistration(): void {

        registrations = [
            ...registrations,
            {
                key: nextRegistrationKey++,
                registrationType: '',
                registrationValue: ''
            }
        ]
    }

    function removeRegistration(key: number): void {

        registrations = registrations.filter(
            registration => registration.key !== key
        )
    }

    function optionalText(value: string): string | null {

        return value.trim() || null
    }

    function validatedRegistrations():
        OrganizationRegistrationData[] {

        const normalized =
            registrations.map(registration => {

                const registrationType =
                    registration.registrationType
                        .trim()
                        .toUpperCase()

                const registrationValue =
                    registration.registrationValue.trim()

                if (!registrationType || !registrationValue) {

                    throw new Error(
                        'Each registration requires a type and value.'
                    )
                }

                return {
                    registrationType,
                    registrationValue
                }
            })

        const keys = normalized.map(registration =>
            JSON.stringify([
                registration.registrationType,
                registration.registrationValue
            ])
        )

        if (new Set(keys).size !== keys.length) {

            throw new Error(
                'Duplicate business registrations are not permitted.'
            )
        }

        return normalized
    }

    async function handleSubmit(
        event: SubmitEvent
    ): Promise<void> {

        event.preventDefault()

        if (submitting) return

        error = null

        try {

            if (!fields.organizationName.trim()) {

                throw new Error(
                    'Organization name is required.'
                )
            }

            if (!fields.legalName.trim()) {

                throw new Error(
                    'Legal business name is required.'
                )
            }

            const countryCode =
                fields.countryCode.trim().toUpperCase()

            if (!/^[A-Z]{2}$/.test(countryCode)) {

                throw new Error(
                    'Enter a two-letter country code.'
                )
            }

            if (!confirmed) {

                throw new Error(
                    'Confirm your authority to establish this organization.'
                )
            }

            const data: OrganizationOnboardingData = {
                organizationName:
                    fields.organizationName.trim(),
                legalName:
                    fields.legalName.trim(),
                dbaName:
                    optionalText(fields.dbaName),
                businessStructure:
                    optionalText(fields.businessStructure),
                countryCode,
                streetAddress:
                    optionalText(fields.streetAddress),
                streetAddressLine2:
                    optionalText(fields.streetAddressLine2),
                city:
                    optionalText(fields.city),
                stateProvince:
                    optionalText(fields.stateProvince),
                postalCode:
                    optionalText(fields.postalCode),
                businessPhone:
                    optionalText(fields.businessPhone),
                businessEmail:
                    optionalText(fields.businessEmail),
                website:
                    optionalText(fields.website),
                registrations:
                    validatedRegistrations()
            }

            submitting = true

            await onSubmit(data)

        } catch (failure) {

            error = failure instanceof Error
                ? failure.message
                : 'Unable to create organization.'

        } finally {

            submitting = false
        }
    }
</script>

<form onsubmit={handleSubmit} class="space-y-6">

    <div>
        <h2 class="text-xl font-semibold">
            Confirm business information
        </h2>

        <p class="mt-2 text-sm text-content-secondary">
            Review your business information before
            establishing your organization.
        </p>
    </div>

    {#if reference}

        <div class="rounded-lg border border-emerald-800
                    bg-emerald-950/30 p-4 text-sm
                    text-emerald-300">

            Business information populated from
            {reference.source}.

            Review and correct the information as necessary.
            Reference records do not verify business ownership.

        </div>

    {/if}

    {#if error}

        <div
                role="alert"
                class="rounded-lg border border-red-800
                   bg-red-950/40 p-3 text-sm text-red-300"
        >
            {error}
        </div>

    {/if}

    <fieldset disabled={submitting} class="space-y-6">

        {#each [
            {
                title: 'Business identity',
                definitions: identityFields
            },
            {
                title: 'Business address',
                definitions: addressFields
            },
            {
                title: 'Contact information',
                definitions: contactFields
            }
        ] as group}

            <section class="space-y-4 border-t
                            border-border-default pt-5">

                <h3 class="font-medium text-white">
                    {group.title}
                </h3>

                <div class="grid gap-4 md:grid-cols-2">

                    {#each group.definitions as field (field.key)}

                        <label class="block text-sm text-content-secondary">

                            {field.label}
                            {field.required ? '*' : ''}

                            <input
                                    type={field.type ?? 'text'}
                                    bind:value={fields[field.key]}
                                    maxlength={field.maxLength}
                                    required={field.required ?? false}
                                    class={inputClass}
                            />

                        </label>

                    {/each}

                </div>

            </section>

        {/each}

        <section class="space-y-4 border-t
                        border-border-default pt-5">

            <div class="flex items-center justify-between">

                <h3 class="font-medium text-white">
                    Business registrations
                </h3>

                <button
                        type="button"
                        onclick={addRegistration}
                        class="rounded-lg border border-border-strong
                           px-3 py-2 text-sm text-action-accent hover:bg-surface-hover"
                >
                    Add registration
                </button>

            </div>

            <p class="text-xs text-content-secondary">
                Registrations are optional and are recorded
                as self-reported business information.
            </p>

            {#each registrations as registration (registration.key)}

                <div class="grid items-end gap-3 rounded-lg
                            border border-border-default p-4
                            sm:grid-cols-[1fr_1fr_auto]">

                    <label class="block text-sm text-content-secondary">

                        Registration type

                        <input
                                type="text"
                                bind:value={registration.registrationType}
                                maxlength="50"
                                placeholder="USDOT"
                                required
                                class={inputClass}
                        />

                    </label>

                    <label class="block text-sm text-content-secondary">

                        Registration value

                        <input
                                type="text"
                                bind:value={registration.registrationValue}
                                maxlength="255"
                                required
                                class={inputClass}
                        />

                    </label>

                    <button
                            type="button"
                            onclick={() =>
                            removeRegistration(registration.key)}
                            class="rounded-lg border border-border-strong
                               px-3 py-2 text-sm text-content-secondary
                               hover:text-red-300"
                    >
                        Remove
                    </button>

                </div>

            {/each}

        </section>

        <label class="flex items-start gap-3 rounded-lg
                      border border-border-strong bg-surface-base p-4">

            <input
                    type="checkbox"
                    bind:checked={confirmed}
                    required
                    class="mt-1 accent-action-primary"
            />

            <span class="text-sm text-content-secondary">
                I confirm that I am authorized to establish
                this organization within CHARRON and that
                the information provided is accurate to
                the best of my knowledge.
            </span>

        </label>

    </fieldset>

    <div class="flex justify-end gap-3 border-t
                border-border-default pt-5">

        <button
                type="button"
                onclick={onCancel}
                disabled={submitting}
                class="rounded-lg bg-surface-elevated px-4 py-2
                   text-sm text-white hover:bg-surface-hover"
        >
            Back
        </button>

        <button
                type="submit"
                disabled={submitting || !confirmed}
                class="rounded-lg bg-action-primary px-4 py-2
                   text-sm font-medium text-action-text
                   hover:bg-action-accent disabled:opacity-50"
        >
            {submitting
                ? 'Creating organization…'
                : 'Create organization'}
        </button>

    </div>

</form>