<script lang="ts">
    import { onMount } from 'svelte'

    import {
        operationalContext,
        type OperationalContext
    } from '../../lib/auth/session'

    import {
        interpretFreightDocument,
        FREIGHT_FIELD_LABELS,
        type FreightField,
        type FreightDocumentInterpretation
    } from '../../lib/document/freightDocumentInterpreter'

    import type {
        DocumentExtractionProgress,
        PdfExtractionMode
    } from '../../lib/document/documentExtraction'

    // ========================================================
    // Component contracts
    // ========================================================

    type ReviewedFields =
        Partial<Record<FreightField, string>>

    interface Props {

        onConfirm: (
            fields: ReviewedFields
        ) => void

        onCancel: () => void
    }

    let {
        onConfirm,
        onCancel
    }: Props = $props()

    // ========================================================
    // Review state
    // ========================================================

    let interpretation =
        $state<FreightDocumentInterpretation | null>(null)

    let reviewed =
        $state<ReviewedFields>({})

    let progress =
        $state<DocumentExtractionProgress | null>(null)

    let busy = $state(false)

    let cancelling = $state(false)

    let error = $state<string | null>(null)

    let workspaceInvalid = $state(false)

    let forceOcr = $state(false)

    type ReviewFilter =
        | 'IDENTIFIED'
        | 'NEEDS_REVIEW'
        | 'REVIEWED'
        | 'MISSING'
        | 'ALL'

    let reviewFilter = $state<ReviewFilter>('IDENTIFIED')

    let expandedEvidence = $state<FreightField | null>(null)

    let controller: AbortController | null = null

    let originalContext: OperationalContext | null = null

    let destroyed = false

    let selectedCount = $derived(
        Object.values(reviewed)
            .filter(value => value?.trim())
            .length
    )

    const fieldGroups: {
        label: string
        fields: FreightField[]
    }[] = [
        {
            label: 'Transportation demand',
            fields: [
                'REFERENCE',
                'PICKUP',
                'DELIVERY',
                'COMMODITY',
                'QUANTITY',
                'WEIGHT',
                'EQUIPMENT',
                'TEMPERATURE'
            ]
        },
        {
            label: 'Commercial parties',
            fields: [
                'BROKER',
                'CUSTOMER',
                'CARRIER',
                'SHIPPER',
                'CONSIGNEE',
                'BILL_TO'
            ]
        },
        {
            label: 'Company identifiers and contact information',
            fields: [
                'MC_NUMBER',
                'DOT_NUMBER',
                'CONTACT_NAME',
                'CONTACT_EMAIL',
                'CONTACT_PHONE'
            ]
        },
        {
            label: 'Compensation',
            fields: [
                'RATE',
                'LINEHAUL_RATE',
                'FUEL_SURCHARGE',
                'ACCESSORIAL'
            ]
        },
        {
            label: 'Commercial references and terms',
            fields: [
                'CONFIRMATION_REFERENCE',
                'PURCHASE_ORDER',
                'CONFIRMATION_DATE',
                'PAYMENT_TERMS',
                'DETENTION_TERMS',
                'LAYOVER_TERMS',
                'CANCELLATION_TERMS'
            ]
        }
    ]

    let visibleFields = $derived(
        interpretation?.fields.filter(field => {

            const accepted =
                Boolean(reviewed[field.field]?.trim())

            switch (reviewFilter) {

                case 'NEEDS_REVIEW':

                    return !accepted &&
                        field.status !== 'MISSING'

                case 'REVIEWED':

                    return accepted

                case 'MISSING':

                    return field.status === 'MISSING'

                case 'ALL':

                    return true

                default:

                    return field.status !== 'MISSING' ||
                        accepted
            }
        }) ?? []
    )

    let visibleGroups = $derived(
        fieldGroups.map(group => ({

            label: group.label,

            fields: visibleFields.filter(
                field => group.fields.includes(field.field)
            )

        })).filter(group => group.fields.length > 0)
    )

    let missingCount = $derived(
        interpretation?.fields.filter(
            field => field.status === 'MISSING'
        ).length ?? 0
    )

    let bulkSelectableCount = $derived(
        interpretation?.fields.filter(field =>
            field.status === 'CANDIDATE' &&
            field.candidates.length === 1 &&
            !reviewed[field.field]?.trim()
        ).length ?? 0
    )

    let unresolvedAmbiguousCount = $derived(
        interpretation?.fields.filter(field =>
            field.status === 'AMBIGUOUS' &&
            !reviewed[field.field]?.trim()
        ).length ?? 0
    )

    // ========================================================
    // Operational workspace protection
    // ========================================================

    function contextIsCurrent(): boolean {

        if (
            destroyed ||
            workspaceInvalid ||
            originalContext === null
        ) {

            return false
        }

        try {

            const current = operationalContext()

            if (current !== originalContext) {

                return false
            }

            if (
                current.mode === 'SANDBOX' &&
                Date.parse(current.workspace.expiresAt) <= Date.now()
            ) {

                return false
            }

            return true

        } catch {

            return false
        }
    }

    function invalidateWorkspace(): void {

        if (workspaceInvalid) return

        workspaceInvalid = true

        controller?.abort()

        interpretation = null
        reviewed = {}
        progress = null

        error =
            'The operational workspace has changed or expired. ' +
            'Document review information has been discarded.'
    }

    function requireCurrentContext(): boolean {

        if (contextIsCurrent()) {

            return true
        }

        invalidateWorkspace()

        return false
    }

    // ========================================================
    // Component lifecycle
    // ========================================================

    onMount(() => {

        try {

            originalContext = operationalContext()

        } catch {

            invalidateWorkspace()
        }

        const timer = window.setInterval(() => {

            if (!workspaceInvalid) {

                requireCurrentContext()
            }

        }, 1000)

        return () => {

            destroyed = true

            window.clearInterval(timer)

            controller?.abort()

            controller = null

            interpretation = null
            reviewed = {}
            progress = null

            originalContext = null
        }
    })

    // ========================================================
    // Local document processing
    // ========================================================

    async function handleFileSelection(
        event: Event
    ): Promise<void> {

        const input =
            event.currentTarget as HTMLInputElement

        const file = input.files?.[0]

        // Immediately release the input's reference.
        // This also permits selecting the same file again.

        input.value = ''

        if (
            !file ||
            busy ||
            !requireCurrentContext()
        ) {

            return
        }

        interpretation = null
        reviewed = {}
        progress = null
        error = null

        reviewFilter = 'IDENTIFIED'

        expandedEvidence = null

        const activeController =
            new AbortController()

        controller = activeController

        busy = true
        cancelling = false

        const pdfMode: PdfExtractionMode =
            forceOcr
                ? 'OCR_ALL_PAGES'
                : 'AUTO'

        try {

            // Load the processing implementation only when
            // a document is actually selected.

            const { extractDocument } = await import(
                '../../lib/document/documentExtraction'
                )

            if (
                activeController.signal.aborted ||
                !requireCurrentContext()
            ) {

                return
            }

            const extracted = await extractDocument(

                file,

                {
                    signal: activeController.signal,

                    pdfMode,

                    onProgress: update => {

                        if (
                            activeController.signal.aborted ||
                            destroyed
                        ) {

                            return
                        }

                        if (requireCurrentContext()) {

                            progress = update
                        }
                    }
                }
            )

            if (
                activeController.signal.aborted ||
                !requireCurrentContext()
            ) {

                return
            }

            const result =
                interpretFreightDocument(extracted)

            if (
                activeController.signal.aborted ||
                !requireCurrentContext()
            ) {

                return
            }

            // Keep candidate evidence for review, but do not
            // retain the complete extracted document in state.

            interpretation = result

            // No candidate is automatically accepted.

            reviewed = {}

        } catch (failure) {

            if (
                destroyed ||
                activeController.signal.aborted ||
                workspaceInvalid
            ) {

                return
            }

            error = failure instanceof Error
                ? failure.message
                : 'Unable to process the selected document.'

        } finally {

            if (
                !destroyed &&
                controller === activeController
            ) {

                controller = null

                busy = false
                cancelling = false

                progress = null
            }
        }
    }

    function cancelExtraction(): void {

        if (!controller) return

        cancelling = true

        controller.abort()

        interpretation = null
        reviewed = {}
        progress = null

        error = null
    }

    // ========================================================
    // Candidate review
    // ========================================================

    function updateReviewedField(
        field: FreightField,
        value: string
    ): void {

        if (!requireCurrentContext()) {

            return
        }

        reviewed[field] = value
    }

    function clearReviewedField(
        field: FreightField
    ): void {

        if (!requireCurrentContext()) {

            return
        }

        delete reviewed[field]
    }

    function toggleEvidence(field: FreightField): void {

        if (!requireCurrentContext()) {

            return
        }

        expandedEvidence =
            expandedEvidence === field
                ? null
                : field
    }

    function acceptAllUnambiguous(): void {

        if (
            busy ||
            !interpretation ||
            !requireCurrentContext()
        ) {

            return
        }

        const next: ReviewedFields = { ...reviewed }

        for (const field of interpretation.fields) {

            // Preserve existing reviewed or corrected values.

            if (next[field.field]?.trim()) {

                continue
            }

            // Never choose between competing candidates.

            if (
                field.status !== 'CANDIDATE' ||
                field.candidates.length !== 1
            ) {

                continue
            }

            const candidate = field.candidates[0]

            if (candidate?.value.trim()) {

                next[field.field] = candidate.value
            }
        }

        reviewed = next

        error = null
    }

    function clearAllReviewed(): void {

        if (!requireCurrentContext()) {

            return
        }

        reviewed = {}

        error = null
    }

    function confirmReview(): void {

        if (
            busy ||
            !interpretation ||
            !requireCurrentContext()
        ) {

            return
        }

        const result: ReviewedFields = {}

        for (const field of interpretation.fields) {

            const value =
                reviewed[field.field]?.trim()

            if (value) {

                result[field.field] = value
            }
        }

        if (Object.keys(result).length === 0) {

            error =
                'Select or enter at least one reviewed value.'

            return
        }

        // Transfer only reviewed field values.
        // No file, page text or candidate evidence is returned.

        interpretation = null
        reviewed = {}
        progress = null

        error = null

        onConfirm(result)
    }

    function cancelReview(): void {

        controller?.abort()

        interpretation = null
        reviewed = {}
        progress = null

        error = null

        onCancel()
    }

    // ========================================================
    // Progress and display formatting
    // ========================================================

    function progressLabel(
        value: DocumentExtractionProgress | null
    ): string {

        if (cancelling) {

            return 'Cancelling document processing…'
        }

        switch (value?.stage) {

            case 'VALIDATING':
                return 'Validating document…'

            case 'OPENING_PDF':
                return 'Opening PDF…'

            case 'READING_TEXT':
                return 'Extracting embedded text…'

            case 'RENDERING_PAGE':
                return 'Preparing page for OCR…'

            case 'INITIALIZING_OCR':
                return 'Initializing local OCR…'

            case 'RECOGNIZING':
                return 'Recognizing document text…'

            default:
                return 'Preparing document processing…'
        }
    }

    function progressPercentage(
        fraction: number | undefined
    ): number | null {

        if (
            fraction === undefined ||
            !Number.isFinite(fraction)
        ) {

            return null
        }

        return Math.round(
            Math.max(
                0,
                Math.min(1, fraction)
            ) * 100
        )
    }
</script>

<section
        class="rounded-xl border border-border-default
           bg-surface-panel p-5"
>
    <div class="flex flex-wrap items-start justify-between gap-3">
        <div>
            <h2 class="text-lg font-semibold text-white">
                Import freight document
            </h2>

            <p class="mt-1 text-sm text-content-secondary">
                Extract transportation and commercial information
                from a freight document.
            </p>
        </div>

        <button
                type="button"
                onclick={cancelReview}
                class="rounded-lg border border-border-default
                   px-3 py-2 text-sm text-content-secondary
                   hover:text-white"
        >
            Close
        </button>
    </div>

    <div
            class="mt-4 rounded-lg border border-emerald-500/20
               bg-emerald-500/5 p-3 text-sm text-emerald-400"
    >
        Document processing takes place in your browser.
        The original document is not uploaded to CHARRON.
    </div>

    {#if error}
        <div
                role="alert"
                class="mt-4 rounded-lg border border-red-500/30
                   bg-red-500/10 p-3 text-sm text-red-400"
        >
            {error}
        </div>
    {/if}

    {#if !workspaceInvalid}
        <div class="mt-5 space-y-3">

            <label
                    class="block text-sm font-medium text-white"
            >
                Freight document

                <input
                        type="file"
                        accept=".pdf,.png,.jpg,.jpeg,application/pdf,image/png,image/jpeg"
                        disabled={busy}
                        onchange={handleFileSelection}
                        class="mt-2 block w-full rounded-lg
                           border border-border-default
                           bg-surface-base p-3 text-sm
                           text-content-secondary
                           file:mr-4 file:rounded-md
                           file:border-0 file:bg-surface-elevated
                           file:px-4 file:py-2 file:text-white
                           disabled:opacity-50"
                />
            </label>

            <p class="text-xs text-content-secondary">
                PDF, PNG or JPEG. Maximum 15 MiB.
                PDFs may contain up to 10 pages.
            </p>

            <label
                    class="flex items-center gap-2 text-sm
                       text-content-secondary"
            >
                <input
                        type="checkbox"
                        bind:checked={forceOcr}
                        disabled={busy}
                />

                Use OCR for every PDF page
            </label>

            <p class="text-xs text-content-secondary">
                Enable this option for scanned PDFs or when
                embedded text omits visible information.
            </p>

        </div>

        {#if busy}
            <div
                    aria-live="polite"
                    class="mt-5 rounded-lg border border-border-default
                       bg-surface-base p-4"
            >
                <div
                        class="flex flex-wrap items-center
                           justify-between gap-3"
                >
                    <span class="text-sm font-medium text-white">
                        {progressLabel(progress)}
                    </span>

                    <button
                            type="button"
                            onclick={cancelExtraction}
                            disabled={cancelling}
                            class="rounded-lg border border-border-default
                               px-3 py-2 text-sm text-content-secondary
                               disabled:opacity-50"
                    >
                        Cancel extraction
                    </button>
                </div>

                {#if progress?.pageNumber}
                    <p class="mt-2 text-xs text-content-secondary">
                        Page {progress.pageNumber}

                        {#if progress.totalPages}
                            of {progress.totalPages}
                        {/if}
                    </p>
                {/if}

                {#if progressPercentage(progress?.fraction) !== null}
                    <progress
                            class="mt-3 h-2 w-full
                               accent-emerald-500"
                            max="100"
                            value={progressPercentage(progress?.fraction)}
                            aria-label="Current extraction stage progress"
                    ></progress>
                {:else}
                    <progress
                            class="mt-3 h-2 w-full
                               accent-emerald-500"
                            aria-label="Document processing"
                    ></progress>
                {/if}
            </div>
        {/if}

        {#if interpretation && !busy}
            <div class="mt-6">

                <div
                        class="flex flex-wrap items-center
                           justify-between gap-3"
                >
                    <div>
                        <h3 class="font-semibold text-white">
                            Review extracted information
                        </h3>

                        <p class="mt-1 text-sm text-content-secondary">
                            Select or correct values before continuing.
                            Unselected candidates will be discarded.
                        </p>
                    </div>

                    <span
                            class="rounded-full bg-surface-elevated
                               px-3 py-1 text-xs text-white"
                    >
                        {selectedCount} reviewed
                    </span>
                </div>

                <div
                    class="mt-4 flex flex-wrap items-center
                           gap-2 rounded-lg border
                           border-border-default
                           bg-surface-base p-3"
                >
                    <button
                        type="button"
                        onclick={acceptAllUnambiguous}
                        disabled={bulkSelectableCount === 0}
                        class="rounded-lg bg-action-primary
                               px-4 py-2 text-sm font-medium
                               text-action-text disabled:opacity-50"
                    >
                        Use all unambiguous values
                        ({bulkSelectableCount})
                    </button>

                    <button
                        type="button"
                        onclick={clearAllReviewed}
                        disabled={selectedCount === 0}
                        class="rounded-lg border border-border-default
                               px-4 py-2 text-sm text-content-secondary
                               hover:text-white disabled:opacity-50"
                    >
                        Clear reviewed values
                    </button>

                    <button
                        type="button"
                        onclick={confirmReview}
                        disabled={selectedCount === 0}
                        class="ml-auto rounded-lg bg-action-accent
                               px-4 py-2 text-sm font-medium
                               text-white disabled:opacity-50"
                    >
                        Continue with {selectedCount}
                        reviewed {selectedCount === 1
                            ? 'value'
                            : 'values'}
                    </button>
                </div>

                {#if unresolvedAmbiguousCount > 0}

                    <p class="mt-2 text-xs text-amber-400">
                        {unresolvedAmbiguousCount}
                        ambiguous {unresolvedAmbiguousCount === 1
                            ? 'field requires'
                            : 'fields require'}
                        individual review.
                    </p>

                {/if}

                <p class="mt-2 text-xs text-content-secondary">
                    Bulk acceptance selects only fields with one
                    extracted candidate. Review accepted values
                    for accuracy before continuing.
                </p>

                {#if interpretation.warnings.length > 0}
                    <div
                            class="mt-4 rounded-lg border border-amber-500/30
                               bg-amber-500/10 p-3"
                    >
                        <h4 class="text-sm font-medium text-amber-400">
                            Extraction warnings
                        </h4>

                        <ul
                                class="mt-2 list-disc space-y-1 pl-5
                                   text-xs text-amber-300"
                        >
                            {#each interpretation.warnings as warning}
                                <li>{warning}</li>
                            {/each}
                        </ul>
                    </div>
                {/if}

                <div
                    class="mt-4 flex flex-wrap items-center
                           justify-between gap-3"
                >
                    <label
                        class="flex items-center gap-3
                               text-xs text-content-secondary"
                    >
                        Show

                        <select
                            bind:value={reviewFilter}
                            class="rounded-md border border-border-default
                                   bg-surface-base px-3 py-2
                                   text-sm text-white"
                        >
                            <option value="IDENTIFIED">
                                Identified fields
                            </option>
                            <option value="NEEDS_REVIEW">
                                Needs review
                            </option>
                            <option value="REVIEWED">
                                Reviewed values
                            </option>
                            <option value="MISSING">
                                Not identified ({missingCount})
                            </option>
                            <option value="ALL">
                                All fields
                            </option>
                        </select>
                    </label>

                    <p class="text-xs text-content-secondary">
                        {visibleFields.length} fields displayed
                    </p>
                </div>

                {#if visibleGroups.length === 0}

                    <p
                        class="mt-4 p-4 text-sm
                               text-content-secondary"
                    >
                        No fields match the current review filter.
                    </p>

                {:else}

                    <div class="mt-4 overflow-x-auto">

                        <table
                            class="w-full min-w-[640px]
                                   border-collapse text-left text-sm"
                        >
                            <thead>
                                <tr
                                    class="border-b border-border-default
                                           text-xs text-content-secondary"
                                >
                                    <th
                                        scope="col"
                                        class="w-[32%] px-3 py-3 font-medium"
                                    >
                                        Field
                                    </th>

                                    <th
                                        scope="col"
                                        class="px-3 py-3 font-medium"
                                    >
                                        Value
                                    </th>

                                    <th
                                        scope="col"
                                        class="w-36 px-3 py-3
                                               text-right font-medium"
                                    >
                                        Review
                                    </th>
                                </tr>
                            </thead>

                            {#each visibleGroups as group (group.label)}
                                <tbody>

                                    <tr
                                        class="border-b border-border-default
                                               bg-surface-elevated"
                                    >
                                        <th
                                            colspan="3"
                                            scope="rowgroup"
                                            class="px-3 py-2.5
                                                   text-sm font-semibold
                                                   text-white"
                                        >
                                            {group.label}
                                        </th>
                                    </tr>

                                    {#each group.fields as field (field.field)}

                                        <tr
                                            class="border-b border-border-default
                                                   align-top
                                                   hover:bg-surface-hover/40"
                                        >

                                            <th
                                                scope="row"
                                                class="px-3 py-3
                                                       font-normal text-white"
                                            >
                                                <div>
                                                    {FREIGHT_FIELD_LABELS[field.field]}
                                                </div>

                                                {#if field.candidates.length > 0}

                                                    <button
                                                        type="button"
                                                        onclick={() =>
                                                            toggleEvidence(field.field)
                                                        }
                                                        aria-expanded={
                                                            expandedEvidence
                                                            === field.field
                                                        }
                                                        class="mt-1 text-xs
                                                               text-action-accent
                                                               underline
                                                               underline-offset-2"
                                                    >
                                                        {expandedEvidence === field.field
                                                            ? 'Hide evidence'
                                                            : 'View evidence'}
                                                    </button>

                                                {/if}

                                                {#if field.status === 'AMBIGUOUS'}

                                                    <span
                                                        class="ml-2 text-xs
                                                               text-amber-400"
                                                    >
                                                        Multiple candidates
                                                    </span>

                                                {/if}

                                            </th>

                                            <td class="px-3 py-2">

                                                <textarea
                                                    rows={
                                                        field.field.endsWith('_TERMS')
                                                            ? 2
                                                            : 1
                                                    }
                                                    aria-label={
                                                        FREIGHT_FIELD_LABELS[field.field]
                                                    }
                                                    value={
                                                        reviewed[field.field]
                                                        ?? (
                                                            field.candidates.length === 1
                                                                ? field.candidates[0]?.value
                                                                    ?? ''
                                                                : ''
                                                        )
                                                    }
                                                    oninput={event =>
                                                        updateReviewedField(
                                                            field.field,
                                                            event.currentTarget.value
                                                        )
                                                    }
                                                    placeholder={
                                                        field.status === 'AMBIGUOUS'
                                                            ? 'Choose candidate or enter value'
                                                            : 'Enter value'
                                                    }
                                                    class="block w-full resize-y
                                                           rounded-md border
                                                           border-transparent
                                                           bg-transparent
                                                           px-2 py-1.5
                                                           text-sm text-white
                                                           hover:border-border-default
                                                           focus:border-action-accent
                                                           focus:bg-surface-base
                                                           focus:outline-none"
                                                ></textarea>

                                            </td>

                                            <td class="px-3 py-3 text-right">

                                                {#if reviewed[field.field]?.trim()}

                                                    <button
                                                        type="button"
                                                        onclick={() =>
                                                            clearReviewedField(field.field)
                                                        }
                                                        aria-label={
                                                            'Clear reviewed '
                                                            + FREIGHT_FIELD_LABELS[field.field]
                                                        }
                                                        title="Remove from reviewed selection"
                                                        class="text-xs font-medium
                                                               text-emerald-400
                                                               hover:underline"
                                                    >
                                                        ✓ Reviewed
                                                    </button>

                                                {:else if field.status === 'AMBIGUOUS'}

                                                    <button
                                                        type="button"
                                                        onclick={() =>
                                                            toggleEvidence(field.field)
                                                        }
                                                        class="text-xs font-medium
                                                               text-amber-400
                                                               hover:underline"
                                                    >
                                                        Choose value
                                                    </button>

                                                {:else if field.candidates.length === 1}

                                                    <button
                                                        type="button"
                                                        onclick={() =>
                                                            updateReviewedField(
                                                                field.field,
                                                                field.candidates[0]!.value
                                                            )
                                                        }
                                                        class="text-xs font-medium
                                                               text-action-accent
                                                               hover:underline"
                                                    >
                                                        Accept
                                                    </button>

                                                {:else}

                                                    <span
                                                        class="text-xs
                                                               text-content-secondary"
                                                    >
                                                        Not identified
                                                    </span>

                                                {/if}

                                            </td>
                                        </tr>

                                        {#if expandedEvidence === field.field}

                                            <tr
                                                class="border-b
                                                       border-border-default
                                                       bg-surface-base"
                                            >
                                                <td
                                                    colspan="3"
                                                    class="px-5 py-3"
                                                >
                                                    <div class="space-y-3">

                                                        {#each field.candidates as candidate}

                                                            <div
                                                                class="border-l-2
                                                                       border-border-default
                                                                       pl-3"
                                                            >
                                                                <div
                                                                    class="flex flex-wrap
                                                                           items-start
                                                                           justify-between
                                                                           gap-3"
                                                                >
                                                                    <p
                                                                        class="whitespace-pre-wrap
                                                                               break-words
                                                                               text-sm text-white"
                                                                    >
                                                                        {candidate.value}
                                                                    </p>

                                                                    <button
                                                                        type="button"
                                                                        onclick={() =>
                                                                            updateReviewedField(
                                                                                field.field,
                                                                                candidate.value
                                                                            )
                                                                        }
                                                                        class="text-xs
                                                                               text-action-accent
                                                                               underline"
                                                                    >
                                                                        Use this value
                                                                    </button>
                                                                </div>

                                                                {#each candidate.evidence as evidence}

                                                                    <p
                                                                        class="mt-2 text-xs
                                                                               text-content-secondary"
                                                                    >
                                                                        Page {evidence.pageNumber}
                                                                        ·
                                                                        {evidence.method === 'OCR'
                                                                            ? 'OCR'
                                                                            : 'Embedded text'}

                                                                        {#if evidence.ocrConfidence !== null}
                                                                            · OCR confidence:
                                                                            {Math.round(evidence.ocrConfidence)}%
                                                                        {/if}
                                                                    </p>

                                                                    <p
                                                                        class="mt-1
                                                                               whitespace-pre-wrap
                                                                               break-words
                                                                               text-xs text-white"
                                                                    >
                                                                        {evidence.text}
                                                                    </p>

                                                                {/each}

                                                            </div>

                                                        {/each}

                                                    </div>
                                                </td>
                                            </tr>

                                        {/if}

                                    {/each}

                                </tbody>
                            {/each}

                        </table>

                    </div>

                {/if}

                <div
                        class="mt-5 flex flex-wrap items-center
                           justify-end gap-3
                           border-t border-border-default pt-4"
                >
                    <button
                            type="button"
                            onclick={cancelReview}
                            class="rounded-lg border border-border-default
                               px-4 py-2 text-sm
                               text-content-secondary hover:text-white"
                    >
                        Discard review
                    </button>

                    <button
                            type="button"
                            onclick={confirmReview}
                            disabled={selectedCount === 0}
                            class="rounded-lg bg-action-accent
                               px-4 py-2 text-sm font-medium
                               text-white disabled:opacity-50"
                    >
                        Continue with {selectedCount}
                        reviewed {selectedCount === 1
                        ? 'value'
                        : 'values'}
                    </button>
                </div>

            </div>
        {/if}
    {/if}
</section>