import type {
    ExtractedDocument,
    DocumentExtractionMethod
} from './documentExtraction'

// ============================================================
// Freight interpretation contracts
// ============================================================

export type FreightField =
    | 'REFERENCE'
    | 'PICKUP'
    | 'DELIVERY'
    | 'COMMODITY'
    | 'QUANTITY'
    | 'WEIGHT'
    | 'EQUIPMENT'
    | 'TEMPERATURE'
    | 'RATE'
    | 'BROKER'
    | 'CUSTOMER'
    | 'CARRIER'
    | 'SHIPPER'
    | 'CONSIGNEE'
    | 'BILL_TO'
    | 'MC_NUMBER'
    | 'DOT_NUMBER'
    | 'CONTACT_NAME'
    | 'CONTACT_EMAIL'
    | 'CONTACT_PHONE'
    | 'CONFIRMATION_REFERENCE'
    | 'PURCHASE_ORDER'
    | 'CONFIRMATION_DATE'
    | 'LINEHAUL_RATE'
    | 'FUEL_SURCHARGE'
    | 'ACCESSORIAL'
    | 'PAYMENT_TERMS'
    | 'DETENTION_TERMS'
    | 'LAYOVER_TERMS'
    | 'CANCELLATION_TERMS'

export type FreightFieldStatus =
    | 'MISSING'
    | 'CANDIDATE'
    | 'AMBIGUOUS'

export interface FreightEvidence {

    pageNumber: number

    method: DocumentExtractionMethod

    text: string

    ocrConfidence: number | null
}

export interface FreightCandidate {

    value: string

    evidence: FreightEvidence[]
}

export interface FreightFieldAssessment {

    field: FreightField

    status: FreightFieldStatus

    candidates: FreightCandidate[]
}

export interface FreightDocumentInterpretation {

    fields: FreightFieldAssessment[]

    warnings: string[]
}

export const FREIGHT_FIELD_LABELS: Record<FreightField, string> = {

    REFERENCE: 'Shipment reference',

    PICKUP: 'Pickup information',

    DELIVERY: 'Delivery information',

    COMMODITY: 'Commodity',

    QUANTITY: 'Cargo quantity and unit',

    WEIGHT: 'Weight — verify weight basis',

    EQUIPMENT: 'Equipment requirements',

    TEMPERATURE: 'Temperature requirements',

    RATE: 'Agreed freight rate — verify total',

    BROKER: 'Freight broker',

    CUSTOMER: 'Customer',

    CARRIER: 'Carrier',

    SHIPPER: 'Shipper',

    CONSIGNEE: 'Consignee',

    BILL_TO: 'Billing party',

    MC_NUMBER: 'MC number — confirm associated party',

    DOT_NUMBER: 'USDOT number — confirm associated party',

    CONTACT_NAME: 'Contact name — confirm associated party',

    CONTACT_EMAIL: 'Contact email — confirm associated party',

    CONTACT_PHONE: 'Contact phone — confirm associated party',

    CONFIRMATION_REFERENCE: 'Rate confirmation reference',

    PURCHASE_ORDER: 'Purchase order reference',

    CONFIRMATION_DATE: 'Confirmation date',

    LINEHAUL_RATE: 'Linehaul rate',

    FUEL_SURCHARGE: 'Fuel surcharge',

    ACCESSORIAL: 'Accessorial charges',

    PAYMENT_TERMS: 'Payment terms',

    DETENTION_TERMS: 'Detention terms',

    LAYOVER_TERMS: 'Layover terms',

    CANCELLATION_TERMS: 'Cancellation terms'
}

const MAXIMUM_CANDIDATES_PER_FIELD = 20

const MAXIMUM_VALUE_LENGTH = 300

// ============================================================
// Extraction rules
//
// Preserve values in their original units and notation.
// Do not infer dimensions, currency, weight basis, time zone,
// location identity or cargo catalog identity.
// ============================================================

interface ExtractionRule {

    field: FreightField

    pattern: RegExp

    valueGroup?: number

    append?: string
}

const RULES: ExtractionRule[] = [

    // ========================================================
    // Commercial counterparties
    // ========================================================

    {
        field: 'BROKER',
        pattern:
            /^\s*(?:freight broker|broker(?: name| company)?|brokerage(?: name)?)\s*[:=-]\s*(.+)$/gi
    },

    {
        field: 'CUSTOMER',
        pattern:
            /^\s*(?:customer|customer name|customer company)\s*[:=-]\s*(.+)$/gi
    },

    {
        field: 'CARRIER',
        pattern:
            /^\s*(?:carrier(?: name| company)?|motor carrier)\s*[:=-]\s*(.+)$/gi
    },

    {
        field: 'SHIPPER',
        pattern:
            /^\s*(?:shipper(?: name| company)?)\s*[:=-]\s*(.+)$/gi
    },

    {
        field: 'CONSIGNEE',
        pattern:
            /^\s*(?:consignee(?: name| company)?)\s*[:=-]\s*(.+)$/gi
    },

    {
        field: 'BILL_TO',
        pattern:
            /^\s*(?:bill to|billing party|billing company|invoice to)\s*[:=-]\s*(.+)$/gi
    },

    // ========================================================
    // Company identifiers
    //
    // Do not infer which party owns an identifier.
    // ========================================================

    {
        field: 'MC_NUMBER',
        pattern:
            /\bMC\s*(?:number|no\.?|#)?\s*[:#-]?\s*(\d{3,10})\b/gi
    },

    {
        field: 'DOT_NUMBER',
        pattern:
            /\b(?:USDOT|US DOT|DOT)\s*(?:number|no\.?|#)?\s*[:#-]?\s*(\d{3,10})\b/gi
    },

    // ========================================================
    // Commercial contact information
    // ========================================================

    {
        field: 'CONTACT_NAME',
        pattern:
            /^\s*(?:contact name|contact person|broker contact|dispatcher|contact)\s*[:=-]\s*(.+)$/gi
    },

    {
        field: 'CONTACT_EMAIL',
        pattern:
            /^\s*(?:email|e-mail|contact email|broker email|billing email)\s*[:=-]\s*([A-Z0-9._%+-]+@[A-Z0-9.-]+\.[A-Z]{2,})\b/gi
    },

    {
        field: 'CONTACT_PHONE',
        pattern:
            /^\s*(?:phone|telephone|contact phone|broker phone|dispatch phone)\s*[:=-]\s*(.+)$/gi
    },

    // ========================================================
    // Commercial document references
    // ========================================================

    {
        field: 'CONFIRMATION_REFERENCE',
        pattern:
            /^\s*(?:rate confirmation|confirmation)\s*(?:number|no\.?|reference|id|#)\s*[:#=-]?\s*([A-Z0-9_-]+)\b/gi
    },

    {
        field: 'PURCHASE_ORDER',
        pattern:
            /^\s*(?:purchase order|P\.?O\.?)\s*(?:number|no\.?|reference|#)?\s*[:#=-]\s*([A-Z0-9_-]+)\b/gi
    },

    {
        field: 'CONFIRMATION_DATE',
        pattern:
            /^\s*(?:confirmation date|rate confirmation date|agreement date|issued date)\s*[:=-]\s*(.+)$/gi
    },

    // ========================================================
    // Compensation components and commercial terms
    // ========================================================

    {
        field: 'LINEHAUL_RATE',
        pattern:
            /^\s*(?:linehaul|line haul|line-haul)(?:\s+rate|\s+charge|\s+amount)?\s*[:=-]\s*(.+)$/gi
    },

    {
        field: 'FUEL_SURCHARGE',
        pattern:
            /^\s*(?:fuel surcharge|fuel charge|FSC)\s*[:=-]\s*(.+)$/gi
    },

    {
        field: 'ACCESSORIAL',
        pattern:
            /^\s*(?:accessorials?|accessorial charge|accessorial charges|additional charges|lumper charge|stop charge)\s*[:=-]\s*(.+)$/gi
    },

    {
        field: 'PAYMENT_TERMS',
        pattern:
            /^\s*(?:payment terms|payment conditions|payment schedule)\s*[:=-]\s*(.+)$/gi
    },

    {
        field: 'DETENTION_TERMS',
        pattern:
            /^\s*(?:detention|detention terms|detention rate|detention pay)\s*[:=-]\s*(.+)$/gi
    },

    {
        field: 'LAYOVER_TERMS',
        pattern:
            /^\s*(?:layover|layover terms|layover rate|layover pay)\s*[:=-]\s*(.+)$/gi
    },

    {
        field: 'CANCELLATION_TERMS',
        pattern:
            /^\s*(?:cancellation|cancellation terms|cancellation fee|TONU)\s*[:=-]\s*(.+)$/gi
    },

    // ========================================================
    // Shipment references
    // ========================================================

    {

        field: 'REFERENCE',

        pattern:
            /\b(?:load|shipment)\s*(?:number|reference|no\.?|id|#)\s*[:#-]?\s*([A-Z0-9][A-Z0-9_-]{0,99})\b/gi
    },

    {

        field: 'REFERENCE',

        pattern:
            /^\s*load\s+(\d{5,})\b/gi
    },

    // ========================================================
    // Transportation stops and appointments
    // ========================================================

    {

        field: 'PICKUP',

        pattern:
            /^\s*(?:pick[\s-]?up|shipper|origin)(?:\s+(?:date(?:\s*\/\s*time)?|time|address|location|facility|appointment))?\s*[:=-]\s*(.+)$/gi
    },

    {

        field: 'DELIVERY',

        pattern:
            /^\s*(?:delivery|consignee|destination)(?:\s+(?:date(?:\s*\/\s*time)?|time|address|location|facility|appointment))?\s*[:=-]\s*(.+)$/gi
    },

    // ========================================================
    // Commodity
    // ========================================================

    {

        field: 'COMMODITY',

        pattern:
            /^\s*(?:commodity|cargo description|product description|freight description|product)\s*[:=-]\s*(.+)$/gi
    },

    // ========================================================
    // Cargo quantity
    // ========================================================

    {

        field: 'QUANTITY',

        pattern:
            /\b(\d[\d,]*\s+(?:pallets?|pieces?|cartons?|cases?|crates?|drums?|units?|bags?))\b/gi
    },

    {

        field: 'QUANTITY',

        pattern:
            /^\s*(?:pallet count|pallets)\s*[:=-]\s*(\d[\d,]*)\b/gi,

        append: ' pallets'
    },

    {

        field: 'QUANTITY',

        pattern:
            /^\s*(?:quantity|qty\.?)\s*[:=-]\s*(\d[\d,]*)\s*$/gi
    },

    // ========================================================
    // Weight
    //
    // The quantity is not treated as either total shipment
    // weight or individual cargo weight automatically.
    // ========================================================

    {

        field: 'WEIGHT',

        pattern:
            /^\s*(?:(?:total|gross|net|cargo|shipment|unit)\s+)?weight\s*[:=-]\s*(\d[\d,]*(?:\.\d+)?\s*(?:lbs?\.?|pounds?|kgs?\.?|kilograms?|grams?|metric tons?|tonnes?|tons?))\b/gi
    },

    {

        field: 'WEIGHT',

        pattern:
            /\b(\d[\d,]*(?:\.\d+)?\s*(?:lbs?\.?|pounds?|kgs?\.?|kilograms?|metric tons?|tonnes?|tons?))\b/gi
    },

    // ========================================================
    // Equipment
    // ========================================================

    {

        field: 'EQUIPMENT',

        pattern:
            /^\s*(?:required equipment|equipment type|equipment|trailer type|trailer)\s*[:=-]\s*(.+)$/gi
    },

    {

        field: 'EQUIPMENT',

        pattern:
            /\b(\d{2,3}\s*(?:ft\.?|feet|foot|'|′)\s*(?:reefer|refrigerated trailer|dry van|flatbed|step deck|trailer))\b/gi
    },

    // ========================================================
    // Temperature
    // ========================================================

    {

        field: 'TEMPERATURE',

        pattern:
            /^\s*(?:required temperature|temperature|setpoint|set point|temp\.?)\s*[:=-]\s*(.+)$/gi
    },

    {

        field: 'TEMPERATURE',

        pattern:
            /([+\-−]?\d+(?:\.\d+)?\s*°\s*[FC])\b/gi
    },

    // ========================================================
    // Commercial rate
    //
    // Preserve the stated amount and currency notation.
    // A dollar sign does not establish USD versus CAD.
    // ========================================================

    {

        field: 'RATE',

        pattern:
            /^\s*(?:total freight rate|total rate|freight rate|carrier rate|agreed rate|rate)\s*[:=-]\s*((?:(?:USD|CAD|MXN|EUR|GBP)\s*|\$\s*|€\s*|£\s*)?\d[\d,]*(?:\.\d+)?(?:\s*(?:USD|CAD|MXN|EUR|GBP))?)\b/gi
    }
]

// ============================================================
// Candidate normalization
// ============================================================

function normalizeValue(value: string): string {

    return value

        .replace(/\u00a0/g, ' ')

        .replace(/\s+/g, ' ')

        .trim()
}

function comparisonKey(value: string): string {

    return normalizeValue(value)
        .toLocaleLowerCase('en-US')
}

// ============================================================
// Document interpretation
// ============================================================

export function interpretFreightDocument(

    document: ExtractedDocument

): FreightDocumentInterpretation {

    const warnings = new Set<string>()

    const candidates =
        new Map<FreightField, Map<string, FreightCandidate>>()

    for (const field of Object.keys(
        FREIGHT_FIELD_LABELS
    ) as FreightField[]) {

        candidates.set(field, new Map())
    }

    function addCandidate(

        field: FreightField,

        rawValue: string,

        evidence: FreightEvidence

    ): void {

        const value = normalizeValue(rawValue)

        if (!value) return

        if (value.length > MAXIMUM_VALUE_LENGTH) {

            warnings.add(
                `${FREIGHT_FIELD_LABELS[field]} contains ` +
                'a value that requires manual review.'
            )

            return
        }

        const fieldCandidates = candidates.get(field)!

        const key = comparisonKey(value)

        const existing = fieldCandidates.get(key)

        if (existing) {

            if (!existing.evidence.some(item =>

                item.pageNumber === evidence.pageNumber &&

                item.text === evidence.text &&

                item.method === evidence.method

            )) {

                existing.evidence.push(evidence)
            }

            return
        }

        if (
            fieldCandidates.size >=
            MAXIMUM_CANDIDATES_PER_FIELD
        ) {

            warnings.add(
                `Too many candidates for ${FREIGHT_FIELD_LABELS[field]}. ` +
                'Review the source text manually.'
            )

            return
        }

        fieldCandidates.set(key, {

            value,

            evidence: [evidence]
        })
    }

    for (const page of document.pages) {

        if (
            page.method === 'OCR' &&
            page.ocrConfidence !== null &&
            page.ocrConfidence < 70
        ) {

            warnings.add(
                `Page ${page.pageNumber} has low OCR confidence. ` +
                'Review the extracted information carefully.'
            )
        }

        if (!page.text.trim()) {

            warnings.add(
                `No readable text was found on page ${page.pageNumber}.`
            )

            continue
        }

        const lines = page.text
            .split(/\r?\n/)
            .map(normalizeValue)
            .filter(Boolean)

        for (const line of lines) {

            const evidence: FreightEvidence = {

                pageNumber: page.pageNumber,

                method: page.method,

                text: line,

                ocrConfidence: page.ocrConfidence
            }

            for (const rule of RULES) {

                // Clone the global expression to avoid shared
                // lastIndex state between pages or documents.

                const pattern = new RegExp(

                    rule.pattern.source,

                    rule.pattern.flags
                )

                for (const match of line.matchAll(pattern)) {

                    const value =
                        match[rule.valueGroup ?? 1]

                    if (value === undefined) {
                        continue
                    }

                    addCandidate(

                        rule.field,

                        value + (rule.append ?? ''),

                        evidence
                    )
                }
            }
        }
    }

    const fields: FreightFieldAssessment[] = []

    for (const field of Object.keys(
        FREIGHT_FIELD_LABELS
    ) as FreightField[]) {

        const values = Array.from(
            candidates.get(field)!.values()
        )

        fields.push({

            field,

            status:
                values.length === 0
                    ? 'MISSING'
                    : values.length === 1
                        ? 'CANDIDATE'
                        : 'AMBIGUOUS',

            candidates: values
        })
    }

    return {

        fields,

        warnings: [...warnings]
    }
}