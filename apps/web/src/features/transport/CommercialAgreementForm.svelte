<script lang="ts">
    import { untrack } from 'svelte'

    import type {
        CommercialAgreementData,
        CommercialTermsData,
        CommercialPartyData,
        CommercialPartyIdentity,
        CommercialPartyRole,
        CommercialCompensationData,
        CommercialSourceType,
        CommercialAgreementStatus,
        CompensationDirection,
        CompensationComponentType
    } from '../../lib/api/commercial'

    import {
        FREIGHT_FIELD_LABELS,
        type FreightField
    } from '../../lib/document/freightDocumentInterpreter'

    // ========================================================
    // Component contracts
    // ========================================================

    type ReviewedFields =
        Partial<Record<FreightField, string>>

    interface Props {

        reviewedFields?: ReviewedFields

        initialAgreement?: CommercialAgreementData | null

        onConfirm: (
            agreement: CommercialAgreementData
        ) => void

        onCancel: () => void
    }

    let {
        reviewedFields = {},
        initialAgreement = null,
        onConfirm,
        onCancel
    }: Props = $props()

    // Capture the original input when opening the editor.

    const initial = untrack(
        () => initialAgreement
    )

    const reviewed = untrack(
        () => ({ ...reviewedFields })
    )

    // ========================================================
    // Selection options
    // ========================================================

    const sourceTypes: {
        value: CommercialSourceType
        label: string
    }[] = [
        {
            value: 'RATE_CONFIRMATION',
            label: 'Rate confirmation'
        },
        {
            value: 'DIRECT_AGREEMENT',
            label: 'Direct agreement'
        },
        {
            value: 'CONTRACT',
            label: 'Contract'
        },
        {
            value: 'MANUAL',
            label: 'Manual entry'
        },
        {
            value: 'OTHER',
            label: 'Other'
        }
    ]

    const statuses: {
        value: CommercialAgreementStatus
        label: string
    }[] = [
        { value: 'DRAFT', label: 'Draft' },
        { value: 'OFFERED', label: 'Offered' },
        { value: 'AGREED', label: 'Agreed' },
        { value: 'VOIDED', label: 'Voided' }
    ]

    const directions: {
        value: CompensationDirection
        label: string
    }[] = [
        {
            value: 'UNDETERMINED',
            label: 'Not yet determined'
        },
        {
            value: 'RECEIVABLE',
            label: 'Receivable — compensation incoming'
        },
        {
            value: 'PAYABLE',
            label: 'Payable — compensation outgoing'
        }
    ]

    const partyRoles: {
        value: CommercialPartyRole
        label: string
    }[] = [
        { value: 'BROKER', label: 'Broker' },
        { value: 'CUSTOMER', label: 'Customer' },
        { value: 'CARRIER', label: 'Carrier' },
        { value: 'SHIPPER', label: 'Shipper' },
        { value: 'CONSIGNEE', label: 'Consignee' },
        { value: 'BILL_TO', label: 'Billing party' },
        {
            value: 'SUBCONTRACTOR',
            label: 'Subcontractor'
        },
        { value: 'OTHER', label: 'Other' }
    ]

    const componentTypes: {
        value: CompensationComponentType
        label: string
    }[] = [
        { value: 'LINEHAUL', label: 'Linehaul' },
        {
            value: 'FUEL_SURCHARGE',
            label: 'Fuel surcharge'
        },
        { value: 'ACCESSORIAL', label: 'Accessorial' },
        { value: 'ADJUSTMENT', label: 'Adjustment' },
        { value: 'OTHER', label: 'Other' }
    ]

    const inputClass =
        'mt-1 w-full rounded-lg border border-border-default ' +
        'bg-surface-base px-3 py-2.5 text-sm text-white ' +
        'focus:border-action-accent focus:outline-none'

    const sectionClass =
        'rounded-xl border border-border-default ' +
        'bg-surface-panel p-4'

    const MAX_PARTIES = 100

    const MAX_COMPONENTS = 100

    // ========================================================
    // Commercial terms
    // ========================================================

    function defaultTerms(): CommercialTermsData {

        return {

            sourceType: 'MANUAL',

            status: 'DRAFT',

            compensationDirection: 'UNDETERMINED',

            confirmationReference:
                reviewed.CONFIRMATION_REFERENCE ?? null,

            purchaseOrderReference:
                reviewed.PURCHASE_ORDER ?? null,

            // Do not assume the format of a document date.

            confirmationDate: null,

            // Do not infer currency or agreed total.

            currencyCode: null,

            agreedTotalAmount: null,

            paymentTerms:
                reviewed.PAYMENT_TERMS ?? null,

            detentionTerms:
                reviewed.DETENTION_TERMS ?? null,

            layoverTerms:
                reviewed.LAYOVER_TERMS ?? null,

            cancellationTerms:
                reviewed.CANCELLATION_TERMS ?? null,

            commercialNotes: null
        }
    }

    let terms = $state<CommercialTermsData>(
        initial
            ? { ...initial.terms }
            : defaultTerms()
    )

    // ========================================================
    // Commercial party drafts
    // ========================================================

    interface PartyDraft extends CommercialPartyData {

        key: number
    }

    let nextPartyKey = 0

    function emptyIdentity(
        companyName: string = ''
    ): CommercialPartyIdentity {

        return {

            companyName,

            countryCode: null,

            mcNumber: null,

            dotNumber: null,

            contactName: null,

            contactEmail: null,

            contactPhone: null,

            billingAddress: null
        }
    }

    function newParty(

        role: CommercialPartyRole = 'OTHER',

        companyName: string = ''

    ): PartyDraft {

        return {

            key: nextPartyKey++,

            role,

            counterpartyId: null,

            identity: emptyIdentity(companyName)
        }
    }

    function initialParties(): PartyDraft[] {

        if (initial) {

            return initial.parties.map(party => ({

                key: nextPartyKey++,

                role: party.role,

                counterpartyId: party.counterpartyId,

                identity: { ...party.identity }
            }))
        }

        const identifiedRoles: {
            field: FreightField
            role: CommercialPartyRole
        }[] = [
            { field: 'BROKER', role: 'BROKER' },
            { field: 'CUSTOMER', role: 'CUSTOMER' },
            { field: 'CARRIER', role: 'CARRIER' },
            { field: 'SHIPPER', role: 'SHIPPER' },
            { field: 'CONSIGNEE', role: 'CONSIGNEE' },
            { field: 'BILL_TO', role: 'BILL_TO' }
        ]

        return identifiedRoles.flatMap(item => {

            const name =
                reviewed[item.field]?.trim()

            return name

                ? [newParty(item.role, name)]

                : []
        })
    }

    let parties = $state<PartyDraft[]>(
        initialParties()
    )

    function addParty(): void {

        if (parties.length >= MAX_PARTIES) {

            return
        }

        parties = [...parties, newParty()]
    }

    function removeParty(key: number): void {

        parties = parties.filter(
            party => party.key !== key
        )
    }

    function detachCounterparty(
        party: PartyDraft
    ): void {

        // Explicitly remove the reusable counterparty
        // association before changing its identity.

        party.counterpartyId = null
    }

    // ========================================================
    // Compensation drafts
    // ========================================================

    interface CompensationDraft {

        key: number

        componentType: CompensationComponentType

        description: string

        amount: string
    }

    let nextComponentKey = 0

    let compensation = $state<CompensationDraft[]>(
        initial?.compensation.map(component => ({

            key: nextComponentKey++,

            componentType: component.componentType,

            description: component.description ?? '',

            amount: component.amount

        })) ?? []
    )

    function addComponent(): void {

        if (compensation.length >= MAX_COMPONENTS) {

            return
        }

        compensation = [

            ...compensation,

            {
                key: nextComponentKey++,

                componentType: 'LINEHAUL',

                description: '',

                amount: ''
            }
        ]
    }

    function removeComponent(key: number): void {

        compensation = compensation.filter(
            component => component.key !== key
        )
    }

    // ========================================================
    // Reviewed document reference values
    // ========================================================

    const financialHints: FreightField[] = [
        'CONFIRMATION_DATE',
        'RATE',
        'LINEHAUL_RATE',
        'FUEL_SURCHARGE',
        'ACCESSORIAL'
    ]

    const identityHints: FreightField[] = [
        'MC_NUMBER',
        'DOT_NUMBER',
        'CONTACT_NAME',
        'CONTACT_EMAIL',
        'CONTACT_PHONE'
    ]

    // ========================================================
    // Optional identity field definitions
    // ========================================================

    type OptionalIdentityField =
        Exclude<keyof CommercialPartyIdentity, 'companyName'>

    const identityFields: {
        key: OptionalIdentityField
        label: string
        maximumLength: number
    }[] = [
        {
            key: 'countryCode',
            label: 'Country code',
            maximumLength: 2
        },
        {
            key: 'mcNumber',
            label: 'MC number',
            maximumLength: 20
        },
        {
            key: 'dotNumber',
            label: 'USDOT number',
            maximumLength: 20
        },
        {
            key: 'contactName',
            label: 'Contact name',
            maximumLength: 200
        },
        {
            key: 'contactEmail',
            label: 'Contact email',
            maximumLength: 320
        },
        {
            key: 'contactPhone',
            label: 'Contact phone',
            maximumLength: 80
        }
    ]

    type TermsTextField =
        | 'paymentTerms'
        | 'detentionTerms'
        | 'layoverTerms'
        | 'cancellationTerms'
        | 'commercialNotes'

    const textFields: {
        key: TermsTextField
        label: string
        maximumLength: number
    }[] = [
        {
            key: 'paymentTerms',
            label: 'Payment terms',
            maximumLength: 2000
        },
        {
            key: 'detentionTerms',
            label: 'Detention terms',
            maximumLength: 2000
        },
        {
            key: 'layoverTerms',
            label: 'Layover terms',
            maximumLength: 2000
        },
        {
            key: 'cancellationTerms',
            label: 'Cancellation terms',
            maximumLength: 2000
        },
        {
            key: 'commercialNotes',
            label: 'Commercial notes',
            maximumLength: 4000
        }
    ]

    // ========================================================
    // Validation
    // ========================================================

    let error = $state<string | null>(null)

    const UNSIGNED_DECIMAL =
        /^[0-9]{1,15}(\.[0-9]{1,4})?$/

    const SIGNED_DECIMAL =
        /^-?[0-9]{1,15}(\.[0-9]{1,4})?$/

    function clean(
        value: string | null | undefined
    ): string | null {

        return value?.trim() || null
    }

    function boundedText(

        value: string | null | undefined,

        label: string,

        maximumLength: number

    ): string | null {

        const normalized = clean(value)

        if (
            normalized !== null &&
            normalized.length > maximumLength
        ) {

            throw new Error(
                `${label} must not exceed ` +
                `${maximumLength} characters.`
            )
        }

        return normalized
    }

    function requireAmount(

        value: string,

        allowNegative: boolean,

        label: string

    ): string {

        const amount = value.trim()

        const expression = allowNegative
            ? SIGNED_DECIMAL
            : UNSIGNED_DECIMAL

        if (!expression.test(amount)) {

            throw new Error(

                `${label} must be a valid decimal amount ` +
                'with no currency symbols or separators, ' +
                'up to 15 integer digits and 4 decimal places.' +

                (
                    allowNegative

                        ? ''

                        : ' Negative amounts are not permitted.'
                )
            )
        }

        // Preserve decimal precision.

        return amount
    }

    function normalizeIdentity(

        identity: CommercialPartyIdentity,

        partyNumber: number

    ): CommercialPartyIdentity {

        const companyName = boundedText(

            identity.companyName,

            `Party ${partyNumber} company name`,

            250
        )

        if (!companyName) {

            throw new Error(
                `Party ${partyNumber} requires a company name.`
            )
        }

        const countryCode =
            clean(identity.countryCode)?.toUpperCase() ?? null

        if (
            countryCode &&
            !/^[A-Z]{2}$/.test(countryCode)
        ) {

            throw new Error(
                `Party ${partyNumber} requires a two-letter country code.`
            )
        }

        const mcNumber = clean(identity.mcNumber)

        const dotNumber = clean(identity.dotNumber)

        if (
            mcNumber &&
            !/^[0-9]{1,20}$/.test(mcNumber)
        ) {

            throw new Error(
                `Party ${partyNumber} has an invalid MC number.`
            )
        }

        if (
            dotNumber &&
            !/^[0-9]{1,20}$/.test(dotNumber)
        ) {

            throw new Error(
                `Party ${partyNumber} has an invalid USDOT number.`
            )
        }

        return {

            companyName,

            countryCode,

            mcNumber,

            dotNumber,

            contactName: boundedText(

                identity.contactName,

                'Contact name',

                200
            ),

            contactEmail: boundedText(

                identity.contactEmail,

                'Contact email',

                320
            ),

            contactPhone: boundedText(

                identity.contactPhone,

                'Contact phone',

                80
            ),

            billingAddress: boundedText(

                identity.billingAddress,

                'Billing address',

                1000
            )
        }
    }

    function normalizeAgreement():
        CommercialAgreementData {

        const currencyCode =
            clean(terms.currencyCode)?.toUpperCase() ?? null

        if (
            currencyCode &&
            !/^[A-Z]{3}$/.test(currencyCode)
        ) {

            throw new Error(
                'Currency must be a three-letter currency code.'
            )
        }

        const total = clean(
            terms.agreedTotalAmount
        )

        const agreedTotalAmount = total === null

            ? null

            : requireAmount(

                total,

                false,

                'Agreed total'
            )

        if (
            !currencyCode &&
            (
                agreedTotalAmount !== null ||
                compensation.length > 0
            )
        ) {

            throw new Error(
                'Select an explicit currency for compensation.'
            )
        }

        if (terms.status === 'AGREED') {

            if (
                !currencyCode ||
                agreedTotalAmount === null
            ) {

                throw new Error(
                    'An agreed commercial arrangement requires ' +
                    'an explicit currency and agreed total.'
                )
            }

            if (
                terms.compensationDirection ===
                'UNDETERMINED'
            ) {

                throw new Error(
                    'An agreed commercial arrangement requires ' +
                    'a compensation direction.'
                )
            }
        }

        const confirmationDate =
            clean(terms.confirmationDate)

        if (
            confirmationDate &&
            !/^\d{4}-\d{2}-\d{2}$/.test(confirmationDate)
        ) {

            throw new Error(
                'Confirmation date must be a calendar date.'
            )
        }

        const normalizedTerms: CommercialTermsData = {

            sourceType: terms.sourceType,

            status: terms.status,

            compensationDirection:
            terms.compensationDirection,

            confirmationReference: boundedText(

                terms.confirmationReference,

                'Confirmation reference',

                100
            ),

            purchaseOrderReference: boundedText(

                terms.purchaseOrderReference,

                'Purchase order reference',

                100
            ),

            confirmationDate,

            currencyCode,

            agreedTotalAmount,

            paymentTerms: boundedText(

                terms.paymentTerms,

                'Payment terms',

                2000
            ),

            detentionTerms: boundedText(

                terms.detentionTerms,

                'Detention terms',

                2000
            ),

            layoverTerms: boundedText(

                terms.layoverTerms,

                'Layover terms',

                2000
            ),

            cancellationTerms: boundedText(

                terms.cancellationTerms,

                'Cancellation terms',

                2000
            ),

            commercialNotes: boundedText(

                terms.commercialNotes,

                'Commercial notes',

                4000
            )
        }

        const normalizedParties:
            CommercialPartyData[] = parties.map(

            (party, index) => ({

                role: party.role,

                counterpartyId:
                party.counterpartyId,

                identity: normalizeIdentity(

                    party.identity,

                    index + 1
                )
            })
        )

        const normalizedCompensation:
            CommercialCompensationData[] =
            compensation.map((component, index) => {

                if (!currencyCode) {

                    throw new Error(
                        'Compensation components require a currency.'
                    )
                }

                return {

                    componentType:
                    component.componentType,

                    description: boundedText(

                        component.description,

                        'Compensation description',

                        500
                    ),

                    currencyCode,

                    amount: requireAmount(

                        component.amount,

                        component.componentType ===
                        'ADJUSTMENT',

                        `Compensation component ${index + 1}`
                    )
                }
            })

        return {

            terms: normalizedTerms,

            parties: normalizedParties,

            compensation: normalizedCompensation
        }
    }

    // ========================================================
    // Confirm editor values
    // ========================================================

    function submit(event: SubmitEvent): void {

        event.preventDefault()

        error = null

        try {

            const agreement =
                normalizeAgreement()

            onConfirm(agreement)

        } catch (failure) {

            error = failure instanceof Error
                ? failure.message
                : 'Invalid commercial agreement.'
        }
    }
</script>

<form
        onsubmit={submit}
        class="space-y-5"
>
    <div>
        <h2 class="text-lg font-semibold text-white">
            Commercial agreement
        </h2>

        <p class="mt-1 text-sm text-content-secondary">
            Record the commercial arrangement associated
            with the transportation demand.
        </p>
    </div>

    <!-- ===================================================
         Agreement classification
         =================================================== -->

    <section class={sectionClass}>
        <h3 class="font-semibold text-white">
            Agreement details
        </h3>

        <div class="mt-4 grid gap-4 md:grid-cols-2">

            <label class="text-sm text-content-secondary">
                Agreement source

                <select
                        bind:value={terms.sourceType}
                        class={inputClass}
                >
                    {#each sourceTypes as option}
                        <option value={option.value}>
                            {option.label}
                        </option>
                    {/each}
                </select>
            </label>

            <label class="text-sm text-content-secondary">
                Commercial status

                <select
                        bind:value={terms.status}
                        class={inputClass}
                >
                    {#each statuses as option}
                        <option value={option.value}>
                            {option.label}
                        </option>
                    {/each}
                </select>
            </label>

            <label class="text-sm text-content-secondary">
                Compensation direction

                <select
                        bind:value={terms.compensationDirection}
                        class={inputClass}
                >
                    {#each directions as option}
                        <option value={option.value}>
                            {option.label}
                        </option>
                    {/each}
                </select>
            </label>

            <label class="text-sm text-content-secondary">
                Confirmation date

                <input
                        type="date"
                        bind:value={terms.confirmationDate}
                        class={inputClass}
                />
            </label>

            <label class="text-sm text-content-secondary">
                Confirmation reference

                <input
                        type="text"
                        maxlength="100"
                        bind:value={terms.confirmationReference}
                        class={inputClass}
                />
            </label>

            <label class="text-sm text-content-secondary">
                Purchase order reference

                <input
                        type="text"
                        maxlength="100"
                        bind:value={terms.purchaseOrderReference}
                        class={inputClass}
                />
            </label>

        </div>
    </section>

    <!-- ===================================================
         Agreed compensation
         =================================================== -->

    <section class={sectionClass}>
        <h3 class="font-semibold text-white">
            Agreed compensation
        </h3>

        <p class="mt-1 text-sm text-content-secondary">
            Amounts represent expected commercial obligations,
            not invoiced or collected revenue.
        </p>

        {#if financialHints.some(field => reviewed[field])}
            <div
                    class="mt-3 rounded-lg border border-border-default
                       bg-surface-base p-3"
            >
                <h4 class="text-xs font-medium text-content-secondary">
                    Reviewed document values
                </h4>

                <dl class="mt-2 grid gap-2 text-sm">
                    {#each financialHints as field}
                        {#if reviewed[field]}
                            <div>
                                <dt class="text-xs text-content-secondary">
                                    {FREIGHT_FIELD_LABELS[field]}
                                </dt>

                                <dd class="break-words text-white">
                                    {reviewed[field]}
                                </dd>
                            </div>
                        {/if}
                    {/each}
                </dl>
            </div>
        {/if}

        <div class="mt-4 grid gap-4 md:grid-cols-2">

            <label class="text-sm text-content-secondary">
                Currency code

                <input
                        type="text"
                        maxlength="3"
                        placeholder="USD, CAD, EUR..."
                        bind:value={terms.currencyCode}
                        class={inputClass}
                />
            </label>

            <label class="text-sm text-content-secondary">
                Agreed total

                <input
                        type="text"
                        inputmode="decimal"
                        maxlength="20"
                        placeholder="1850.00"
                        bind:value={terms.agreedTotalAmount}
                        class={inputClass}
                />
            </label>

        </div>

        <div
                class="mt-5 flex flex-wrap items-center
                   justify-between gap-3"
        >
            <h4 class="text-sm font-medium text-white">
                Compensation components
            </h4>

            <button
                    type="button"
                    onclick={addComponent}
                    disabled={compensation.length >= MAX_COMPONENTS}
                    class="rounded-lg border border-border-default
                       px-3 py-2 text-xs text-white
                       disabled:opacity-50"
            >
                Add component
            </button>
        </div>

        {#if compensation.length === 0}
            <p class="mt-3 text-sm text-content-secondary">
                No individual compensation components recorded.
            </p>
        {/if}

        <div class="mt-3 space-y-3">
            {#each compensation as component (component.key)}
                <div
                        class="rounded-lg border border-border-default
                           bg-surface-base p-3"
                >
                    <div class="grid gap-3 md:grid-cols-2">

                        <label class="text-sm text-content-secondary">
                            Component type

                            <select
                                    bind:value={component.componentType}
                                    class={inputClass}
                            >
                                {#each componentTypes as option}
                                    <option value={option.value}>
                                        {option.label}
                                    </option>
                                {/each}
                            </select>
                        </label>

                        <label class="text-sm text-content-secondary">
                            Amount

                            <input
                                    type="text"
                                    inputmode="decimal"
                                    maxlength="21"
                                    bind:value={component.amount}
                                    class={inputClass}
                            />
                        </label>

                        <label
                                class="text-sm text-content-secondary
                                   md:col-span-2"
                        >
                            Description

                            <input
                                    type="text"
                                    maxlength="500"
                                    bind:value={component.description}
                                    class={inputClass}
                            />
                        </label>

                    </div>

                    <button
                            type="button"
                            onclick={() =>
                            removeComponent(component.key)
                        }
                            class="mt-3 text-xs text-red-400"
                    >
                        Remove component
                    </button>
                </div>
            {/each}
        </div>

        <p class="mt-3 text-xs text-content-secondary">
            Compensation components do not automatically
            establish or change the agreed total.
        </p>
    </section>

    <!-- ===================================================
         Commercial parties
         =================================================== -->

    <section class={sectionClass}>
        <div
                class="flex flex-wrap items-center
                   justify-between gap-3"
        >
            <h3 class="font-semibold text-white">
                Commercial parties
            </h3>

            <button
                    type="button"
                    onclick={addParty}
                    disabled={parties.length >= MAX_PARTIES}
                    class="rounded-lg border border-border-default
                       px-3 py-2 text-xs text-white
                       disabled:opacity-50"
            >
                Add party
            </button>
        </div>

        {#if identityHints.some(field => reviewed[field])}
            <div
                    class="mt-3 rounded-lg border border-amber-500/30
                       bg-amber-500/5 p-3"
            >
                <p class="text-sm text-amber-400">
                    Confirm which company owns the following
                    identifiers or contact information.
                </p>

                <dl class="mt-2 grid gap-2 text-sm">
                    {#each identityHints as field}
                        {#if reviewed[field]}
                            <div>
                                <dt class="text-xs text-content-secondary">
                                    {FREIGHT_FIELD_LABELS[field]}
                                </dt>

                                <dd class="break-words text-white">
                                    {reviewed[field]}
                                </dd>
                            </div>
                        {/if}
                    {/each}
                </dl>
            </div>
        {/if}

        {#if parties.length === 0}
            <p class="mt-3 text-sm text-content-secondary">
                No commercial parties recorded.
            </p>
        {/if}

        <div class="mt-4 space-y-4">
            {#each parties as party (party.key)}
                <article
                        class="rounded-lg border border-border-default
                           bg-surface-base p-4"
                >
                    <div
                            class="flex flex-wrap items-center
                               justify-between gap-2"
                    >
                        <h4 class="text-sm font-medium text-white">
                            {party.identity.companyName.trim()
                            || 'New commercial party'}
                        </h4>

                        <button
                                type="button"
                                onclick={() => removeParty(party.key)}
                                class="text-xs text-red-400"
                        >
                            Remove party
                        </button>
                    </div>

                    {#if party.counterpartyId}
                        <div
                                class="mt-3 rounded-md
                                   bg-surface-elevated p-3"
                        >
                            <p class="text-xs text-content-secondary">
                                Linked to a registered counterparty.
                            </p>

                            <button
                                    type="button"
                                    onclick={() => detachCounterparty(party)}
                                    class="mt-2 text-xs text-white"
                            >
                                Remove association and edit identity
                            </button>
                        </div>
                    {/if}

                    <label
                            class="mt-3 block text-sm
                               text-content-secondary"
                    >
                        Party role

                        <select
                                bind:value={party.role}
                                class={inputClass}
                        >
                            {#each partyRoles as option}
                                <option value={option.value}>
                                    {option.label}
                                </option>
                            {/each}
                        </select>
                    </label>

                    <fieldset
                            disabled={party.counterpartyId !== null}
                            class="mt-3 space-y-3 disabled:opacity-60"
                    >
                        <label class="block text-sm text-content-secondary">
                            Company name

                            <input
                                    type="text"
                                    maxlength="250"
                                    required
                                    bind:value={party.identity.companyName}
                                    class={inputClass}
                            />
                        </label>

                        <div class="grid gap-3 md:grid-cols-2">
                            {#each identityFields as field}
                                <label class="text-sm text-content-secondary">
                                    {field.label}

                                    <input
                                            type="text"
                                            maxlength={field.maximumLength}
                                            bind:value={party.identity[field.key]}
                                            class={inputClass}
                                    />
                                </label>
                            {/each}
                        </div>

                        <label class="block text-sm text-content-secondary">
                            Billing address

                            <textarea
                                    rows="3"
                                    maxlength="1000"
                                    bind:value={party.identity.billingAddress}
                                    class={inputClass}
                            ></textarea>
                        </label>
                    </fieldset>
                </article>
            {/each}
        </div>
    </section>

    <!-- ===================================================
         Additional commercial terms
         =================================================== -->

    <section class={sectionClass}>
        <h3 class="font-semibold text-white">
            Additional commercial terms
        </h3>

        <div class="mt-4 grid gap-4">
            {#each textFields as field}
                <label class="text-sm text-content-secondary">
                    {field.label}

                    <textarea
                            rows="3"
                            maxlength={field.maximumLength}
                            bind:value={terms[field.key]}
                            class={inputClass}
                    ></textarea>
                </label>
            {/each}
        </div>
    </section>

    {#if error}
        <div
                role="alert"
                class="rounded-lg border border-red-500/30
                   bg-red-500/10 p-3 text-sm text-red-400"
        >
            {error}
        </div>
    {/if}

    <div
            class="flex flex-wrap items-center justify-end gap-3
               border-t border-border-default pt-4"
    >
        <button
                type="button"
                onclick={onCancel}
                class="rounded-lg border border-border-default
                   px-4 py-2 text-sm text-content-secondary"
        >
            Cancel
        </button>

        <button
                type="submit"
                class="rounded-lg bg-action-accent
                   px-4 py-2 text-sm font-medium text-white"
        >
            Confirm commercial agreement
        </button>
    </div>
</form>