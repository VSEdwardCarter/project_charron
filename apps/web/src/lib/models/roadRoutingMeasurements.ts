import type {

    RoadRoutingVehicleProfileInput

} from '../api/transportationRoadRoutingAssessment'

// ============================================================
// Display measurement systems
// ============================================================

export type RoadRoutingMeasurementSystem =
    | 'US_CUSTOMARY'
    | 'METRIC'

export interface RoadRoutingProfileFields {

    weight: string

    length: string

    width: string

    height: string

    axleCount: string
}

// ============================================================
// Exact decimal conversion
//
// Convert decimal text to canonical integer measurements
// using integer arithmetic and half-up rounding.
//
// Blank values remain unknown.
// ============================================================

function convertMeasurement(

    input: string,

    numerator: bigint,

    denominator: bigint,

    label: string

): number | null {

    const value = input.trim()

    if (!value) {

        return null
    }

    if (

        value.length > 32 ||

        !/^(?:\d+(?:\.\d*)?|\.\d+)$/.test(value)

    ) {

        throw new Error(
            `${label} must be a positive decimal number.`
        )
    }

    const [whole = '0', fraction = ''] = value.split('.')

    const digits = BigInt(

        `${whole || '0'}${fraction}`
    )

    const decimalScale =

        BigInt(10) ** BigInt(fraction.length)

    const divisor = decimalScale * denominator

    // Positive values rounded half up to the nearest
    // canonical integer measurement.

    const converted =

        (digits * numerator + divisor / BigInt(2))

        / divisor

    if (converted <= BigInt(0)) {

        throw new Error(
            `${label} must convert to a positive measurement.`
        )
    }

    if (converted > BigInt(Number.MAX_SAFE_INTEGER)) {

        throw new Error(
            `${label} exceeds the supported measurement range.`
        )
    }

    return Number(converted)
}

// ============================================================
// Weight conversion
//
// 1 kilogram = 1000 grams
// 1 pound = 453.59237 grams
// ============================================================

export function routingWeightToGrams(

    input: string,

    system: RoadRoutingMeasurementSystem

): number | null {

    return system === 'METRIC'

        ? convertMeasurement(

            input,

            BigInt(1000),

            BigInt(1),

            'Operating weight'
        )

        : convertMeasurement(

            input,

            BigInt(45359237),

            BigInt(100000),

            'Operating weight'
        )
}

// ============================================================
// Dimension conversion
//
// 1 meter = 1000 millimeters
// 1 foot = 304.8 millimeters
// ============================================================

export function routingDimensionToMillimeters(

    input: string,

    system: RoadRoutingMeasurementSystem,

    label: string

): number | null {

    return system === 'METRIC'

        ? convertMeasurement(

            input,

            BigInt(1000),

            BigInt(1),

            label
        )

        : convertMeasurement(

            input,

            BigInt(3048),

            BigInt(10),

            label
        )
}

// ============================================================
// Axle count
// ============================================================

export function routingAxleCount(
    input: string
): number | null {

    const value = input.trim()

    if (!value) {

        return null
    }

    if (

        value.length > 10 ||

        !/^\d+$/.test(value)

    ) {

        throw new Error(
            'Axle count must be a positive whole number.'
        )
    }

    const count = Number(value)

    if (

        !Number.isSafeInteger(count) ||

        count <= 0 ||

        count > 2147483647

    ) {

        throw new Error(
            'Axle count exceeds the supported range.'
        )
    }

    return count
}

// ============================================================
// Baseline operating vehicle profile
// ============================================================

export function buildRoadRoutingProfile(

    fields: RoadRoutingProfileFields,

    system: RoadRoutingMeasurementSystem

): RoadRoutingVehicleProfileInput {

    return {

        grossOperatingWeightGrams:

            routingWeightToGrams(
                fields.weight,
                system
            ),

        overallLengthMillimeters:

            routingDimensionToMillimeters(

                fields.length,

                system,

                'Overall length'
            ),

        overallWidthMillimeters:

            routingDimensionToMillimeters(

                fields.width,

                system,

                'Overall width'
            ),

        overallHeightMillimeters:

            routingDimensionToMillimeters(

                fields.height,

                system,

                'Overall height'
            ),

        axleCount:

            routingAxleCount(
                fields.axleCount
            )
    }
}

// ============================================================
// Profile completeness
// ============================================================

export function hasCompleteRoadRoutingProfile(

    profile: RoadRoutingVehicleProfileInput

): boolean {

    return (

        profile.grossOperatingWeightGrams !== null &&

        profile.overallLengthMillimeters !== null &&

        profile.overallWidthMillimeters !== null &&

        profile.overallHeightMillimeters !== null &&

        profile.axleCount !== null
    )
}