import assert from 'node:assert/strict'

import { test } from 'node:test'

import {
    interpretFreightDocument
} from '../src/lib/document/freightDocumentInterpreter.ts'

function document(text, method = 'EMBEDDED_TEXT', confidence = null) {

    return {

        format: 'PDF',

        pages: [
            {
                pageNumber: 1,
                method,
                text,
                ocrConfidence: confidence
            }
        ]
    }
}

function field(result, name) {

    const assessment = result.fields.find(
        item => item.field === name
    )

    assert.ok(assessment)

    return assessment
}

test('extracts explicitly stated freight information', () => {

    const result = interpretFreightDocument(
        document(`
            LOAD NUMBER: 133347918
            Pickup: Elizabeth, NJ
            Delivery: Wood-Ridge, NJ
            Commodity: Frozen vegetables
            Pallets: 26
            Total Weight: 26,820 lbs
            Equipment: 53 ft reefer
            Temperature: -10°F
            Rate: $550
        `)
    )

    const expected = {
        REFERENCE: '133347918',
        PICKUP: 'Elizabeth, NJ',
        DELIVERY: 'Wood-Ridge, NJ',
        COMMODITY: 'Frozen vegetables',
        QUANTITY: '26 pallets',
        WEIGHT: '26,820 lbs',
        EQUIPMENT: '53 ft reefer',
        TEMPERATURE: '-10°F',
        RATE: '$550'
    }

    for (const [name, value] of Object.entries(expected)) {

        const assessment = field(result, name)

        assert.equal(assessment.status, 'CANDIDATE')

        assert.equal(assessment.candidates.length, 1)

        assert.equal(
            assessment.candidates[0].value,
            value
        )

        assert.equal(
            assessment.candidates[0].evidence[0].pageNumber,
            1
        )
    }
})

test('preserves conflicting shipment references', () => {

    const result = interpretFreightDocument(
        document(`
            Load number: 123456
            Shipment reference: ABC-001
        `)
    )

    const reference = field(result, 'REFERENCE')

    assert.equal(reference.status, 'AMBIGUOUS')

    assert.equal(reference.candidates.length, 2)
})

test('deduplicates repeated values while retaining evidence', () => {

    const result = interpretFreightDocument({

        format: 'PDF',

        pages: [

            {
                pageNumber: 1,
                method: 'EMBEDDED_TEXT',
                text: 'Load number: ABC-001',
                ocrConfidence: null
            },

            {
                pageNumber: 2,
                method: 'OCR',
                text: 'Load number: ABC-001',
                ocrConfidence: 91
            }
        ]
    })

    const reference = field(result, 'REFERENCE')

    assert.equal(reference.status, 'CANDIDATE')

    assert.equal(reference.candidates.length, 1)

    assert.equal(reference.candidates[0].evidence.length, 2)
})

test('does not infer missing shipment information', () => {

    const result = interpretFreightDocument(
        document('Thank you for your business.')
    )

    assert.ok(
        result.fields.every(
            item => item.status === 'MISSING'
        )
    )
})

test('does not convert total weight into individual cargo weight', () => {

    const result = interpretFreightDocument(
        document(`
            Quantity: 26
            Total weight: 26,820 lbs
        `)
    )

    assert.equal(
        field(result, 'QUANTITY').candidates[0].value,
        '26'
    )

    assert.equal(
        field(result, 'WEIGHT').candidates[0].value,
        '26,820 lbs'
    )
})

test('retains negative temperature notation', () => {

    const result = interpretFreightDocument(
        document('Temperature: -10°F')
    )

    assert.equal(
        field(result, 'TEMPERATURE').candidates[0].value,
        '-10°F'
    )
})

test('does not invent a currency', () => {

    const result = interpretFreightDocument(
        document('Rate: $550')
    )

    assert.equal(
        field(result, 'RATE').candidates[0].value,
        '$550'
    )
})

test('retains separate pickup and delivery details', () => {

    const result = interpretFreightDocument(
        document(`
            Pickup address: Elizabeth, NJ
            Pickup time: 11:00 AM
            Delivery address: Wood-Ridge, NJ
            Delivery time: 02:00 PM
        `)
    )

    assert.equal(
        field(result, 'PICKUP').candidates.length,
        2
    )

    assert.equal(
        field(result, 'DELIVERY').candidates.length,
        2
    )
})

test('reports low OCR confidence without hiding candidates', () => {

    const result = interpretFreightDocument(
        document(
            'Load number: ABC-001',
            'OCR',
            52
        )
    )

    assert.ok(result.warnings.length > 0)

    assert.equal(
        field(result, 'REFERENCE').candidates[0].value,
        'ABC-001'
    )
})

test('does not confuse unlabelled dollar amounts with freight rates', () => {

    const result = interpretFreightDocument(
        document('Insurance coverage: $100,000')
    )

    assert.equal(
        field(result, 'RATE').status,
        'MISSING'
    )
})


test('retains distinct commercial counterparties', () => {

    const result = interpretFreightDocument(
        document(`
            Broker: Example Freight Brokerage LLC
            Customer: Example Grocery Distribution
            Carrier: Example Transportation LLC
            Shipper: Example Produce Warehouse
            Consignee: Example Refrigerated Distribution
            Bill to: Example Freight Brokerage LLC
        `)
    )

    const expected = {
        BROKER: 'Example Freight Brokerage LLC',
        CUSTOMER: 'Example Grocery Distribution',
        CARRIER: 'Example Transportation LLC',
        SHIPPER: 'Example Produce Warehouse',
        CONSIGNEE: 'Example Refrigerated Distribution',
        BILL_TO: 'Example Freight Brokerage LLC'
    }

    for (const [name, value] of Object.entries(expected)) {

        const assessment = field(result, name)

        assert.equal(assessment.status, 'CANDIDATE')

        assert.equal(
            assessment.candidates[0].value,
            value
        )
    }
})

test('retains company identifiers without assigning ownership', () => {

    const result = interpretFreightDocument(
        document(`
            MC Number: 123456
            USDOT Number: 9876543
        `)
    )

    assert.equal(
        field(result, 'MC_NUMBER').candidates[0].value,
        '123456'
    )

    assert.equal(
        field(result, 'DOT_NUMBER').candidates[0].value,
        '9876543'
    )

    assert.equal(
        field(result, 'CARRIER').status,
        'MISSING'
    )

    assert.equal(
        field(result, 'BROKER').status,
        'MISSING'
    )
})

test('keeps compensation components distinct from agreed rate', () => {

    const result = interpretFreightDocument(
        document(`
            Linehaul Rate: USD 450
            Fuel Surcharge: USD 75
            Accessorial: USD 25
            Total Rate: USD 550
            Payment Terms: Net 30
            Detention: USD 50 per hour after two hours
        `)
    )

    const expected = {
        LINEHAUL_RATE: 'USD 450',
        FUEL_SURCHARGE: 'USD 75',
        ACCESSORIAL: 'USD 25',
        RATE: 'USD 550',
        PAYMENT_TERMS: 'Net 30',
        DETENTION_TERMS: 'USD 50 per hour after two hours'
    }

    for (const [name, value] of Object.entries(expected)) {

        const assessment = field(result, name)

        assert.equal(assessment.status, 'CANDIDATE')

        assert.equal(
            assessment.candidates[0].value,
            value
        )
    }
})

test('does not infer an agreed total from separate rate components', () => {

    const result = interpretFreightDocument(
        document(`
            Linehaul Rate: USD 450
            Fuel Surcharge: USD 75
        `)
    )

    assert.equal(
        field(result, 'RATE').status,
        'MISSING'
    )
})

test('preserves commercial references independently of load references', () => {

    const result = interpretFreightDocument(
        document(`
            Load Number: LOAD-123
            Rate Confirmation Number: RC-456
            Purchase Order: PO-789
            Confirmation Date: December 19, 2026
        `)
    )

    assert.equal(
        field(result, 'REFERENCE').candidates[0].value,
        'LOAD-123'
    )

    assert.equal(
        field(result, 'CONFIRMATION_REFERENCE').candidates[0].value,
        'RC-456'
    )

    assert.equal(
        field(result, 'PURCHASE_ORDER').candidates[0].value,
        'PO-789'
    )

    assert.equal(
        field(result, 'CONFIRMATION_DATE').candidates[0].value,
        'December 19, 2026'
    )
})
