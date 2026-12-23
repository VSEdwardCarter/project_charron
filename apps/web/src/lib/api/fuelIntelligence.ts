import { apiClient } from './apiClient'

export type FuelType =
    | 'diesel'
    | 'regular_gasoline'

export type FuelFrequency =
    | 'weekly'
    | 'monthly'

export type FuelObservation = [
    date: string,
    price: number | null
]

export interface FuelGeography {

    geography_id: string

    geography_system: string

    source_code: string

    name: string

    geography_type: string

    country_code: string | null

    state_code: string | null

    parent_geography_id: string | null

    latitude: number | null

    longitude: number | null
}

export interface FuelPriceMeasurement {

    date: string

    price_usd_per_gallon: number | null
}

export interface FuelPriceSeries {

    frequency: FuelFrequency

    source_series_id: string

    indicator_id: string

    geography_id: string

    fuel_type: FuelType

    name: string

    unit: 'usd_per_gallon'

    source_release_id: string

    coverage_start: string

    coverage_end: string

    observation_count: number

    missing_observations: number

    latest_observation: FuelPriceMeasurement

    latest_valid_observation: FuelPriceMeasurement

    observations: FuelObservation[]
}

export interface FuelForecast {

    frequency: FuelFrequency

    source_series_id: string

    indicator_id: string

    geography_id: string

    fuel_type: FuelType

    as_of_date: string

    origin_date: string

    last_historical_date: string

    target_date: string

    horizon: number

    model_id: string

    reference_price_usd_per_gallon: number

    forecast_usd_per_gallon: number

    price_change_usd_per_gallon: number

    price_change_pct: number

    historical_evaluation_observations: number

    historical_mae_usd_per_gallon: number

    historical_rmse_usd_per_gallon: number

    historical_bias_usd_per_gallon: number

    historical_improvement_over_naive_pct: number | null

    point_forecast_status: string

    interval_evaluation_status: string

    prediction_interval_available: boolean

    normalization_id: string

    evaluation_id: string

    selection_id: string

    source_publication_date: string | null
}

export type StateFuelBasis =
    | 'STATE_AVERAGE'
    | 'REGIONAL_ESTIMATE'
    | 'UNAVAILABLE'

export interface StateFuelResolution {

    basis: StateFuelBasis

    source_code: string | null

    source_series_id: string | null

    source_geography_id: string | null

    source_area_name: string | null

    source_release_id: string | null

    unavailable_reason:
        | 'OUTSIDE_SURVEY_COVERAGE'
        | 'NO_AVAILABLE_REPORTING_SERIES'
        | null
}

export interface StateFuelObservation
    extends StateFuelResolution {

    observation_date: string | null

    price_usd_per_gallon: number | null
}

export interface StateFuelForecast
    extends StateFuelResolution {

    horizon_weeks: number

    target_date: string | null

    forecast: FuelForecast | null
}

export interface StateFuelPrice {

    state_code: string

    fuel_type: FuelType

    observation: StateFuelObservation

    forecasts: StateFuelForecast[]
}

export interface FuelPublication {

    publication_version: string

    publication_type: 'fuel_intelligence'

    publication_id: string

    as_of_date: string

    geographic_scope: 'US'

    sources: {

        operational_id: string

        weekly_normalization_id: string

        monthly_normalization_id: string

        steo_normalization_id: string

        selection_id: string

        evaluation_id: string
    }

    freshness: {

        latest_weekly_observation: string

        latest_monthly_observation: string

        latest_steo_issue_month: string
    }

    sections: {

        section: string

        file: string

        records: number

        bytes: number

        sha256: string

    }[]

    summary: {

        geographic_entities: number

        weekly_series: number

        monthly_series: number

        weekly_observations: number

        monthly_observations: number

        total_observations: number

        missing_observations: number

        weekly_forecasts: number

        monthly_forecasts: number

        total_forecasts: number

        payload_bytes: number
    }

    limitations: string[]
}

interface FuelSection {

    publication_version: string

    section: string

    operational_id: string

    as_of_date: string

    records: number
}

interface FuelGeographySection extends FuelSection {

    geographies: FuelGeography[]
}

interface FuelObservationSection extends FuelSection {

    observation_format: string[]

    series_count: number

    series: FuelPriceSeries[]
}

interface FuelForecastSection extends FuelSection {

    unit: 'usd_per_gallon'

    forecast_classification: string

    prediction_intervals_published: boolean

    forecasts: FuelForecast[]
}

interface FuelStateSection extends FuelSection {

    source_publication_id: string

    resolution_version: string

    geographic_reference_uri: string

    latest_weekly_observation: string | null

    jurisdictions: number

    states: StateFuelPrice[]
}

export interface FuelIntelligenceData {

    publication: FuelPublication

    geographies: FuelGeography[]

    series: FuelPriceSeries[]

    forecasts: FuelForecast[]

    statePrices: StateFuelPrice[]
}

const BASE_PATH = '/api/intelligence/fuel'

function validateSection(
    section: FuelSection,
    publication: FuelPublication,
    expected: string
): void {

    if (
        section.section !== expected ||
        section.publication_version !==
        publication.publication_version ||
        section.operational_id !==
        publication.sources.operational_id ||
        section.as_of_date !== publication.as_of_date
    ) {

        throw new Error(
            `Fuel intelligence publication mismatch: ${expected}`
        )
    }
}

export async function loadFuelIntelligence(
    signal?: AbortSignal
): Promise<FuelIntelligenceData> {

    const options = {
        signal,
        cache: 'no-store' as const,
        fallbackMessage:
            'Unable to load fuel intelligence.'
    }

    const publication =
        await apiClient.get<FuelPublication>(
            `${BASE_PATH}/publication`,
            options
        )

    if (
        publication.publication_type !== 'fuel_intelligence' ||
        publication.publication_version !== '1.0.0' ||
        publication.geographic_scope !== 'US'
    ) {

        throw new Error(
            'Unsupported fuel intelligence publication.'
        )
    }

    const [
        geographies,
        observations,
        forecasts,
        states
    ] = await Promise.all([

        apiClient.get<FuelGeographySection>(
            `${BASE_PATH}/geographies`,
            options
        ),

        apiClient.get<FuelObservationSection>(
            `${BASE_PATH}/observations`,
            options
        ),

        apiClient.get<FuelForecastSection>(
            `${BASE_PATH}/forecasts`,
            options
        ),

        apiClient.get<FuelStateSection>(
            `${BASE_PATH}/states`,
            options
        )
    ])

    validateSection(
        geographies,
        publication,
        'geographies'
    )

    validateSection(
        observations,
        publication,
        'observations'
    )

    validateSection(
        forecasts,
        publication,
        'forecasts'
    )

    validateSection(
        states,
        publication,
        'states'
    )

    if (
        states.source_publication_id !==
            publication.publication_id ||
        states.resolution_version !== '1.0.0' ||
        states.jurisdictions !== 51 ||
        states.records !== 102 ||
        states.states.length !== states.records ||
        states.latest_weekly_observation !==
            publication.freshness.latest_weekly_observation
    ) {

        throw new Error(
            'Invalid nationwide fuel price resolution.'
        )
    }

    const stateKeys = new Set(
        states.states.map(
            record =>
                `${record.state_code}:${record.fuel_type}`
        )
    )

    if (stateKeys.size !== states.records) {

        throw new Error(
            'Duplicate state fuel price records.'
        )
    }

    return {

        publication,

        geographies:
        geographies.geographies,

        series:
        observations.series,

        forecasts:
        forecasts.forecasts,

        statePrices:
        states.states
    }
}