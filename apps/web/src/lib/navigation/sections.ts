import type { EquipmentCategory } from '../models/equipment'

export type FleetCategorySection =
    | 'fleet-tractors'
    | 'fleet-trailers'
    | 'fleet-trucks-vans'
    | 'fleet-containers'
    | 'fleet-support'
    | 'fleet-specialized'

export const fleetCategoryFilters:
    Record<FleetCategorySection, readonly EquipmentCategory[]> = {

    'fleet-tractors': ['TRACTOR'],
    'fleet-trailers': ['TRAILER'],
    'fleet-trucks-vans': ['STRAIGHT_TRUCK', 'CARGO_VAN'],
    'fleet-containers': ['CONTAINER'],
    'fleet-support': ['MATERIAL_HANDLING'],
    'fleet-specialized': ['SPECIALIZED', 'OTHER']
}

export function isFleetCategorySection(
    section: Section
): section is FleetCategorySection {

    return Object.prototype.hasOwnProperty.call(
        fleetCategoryFilters,
        section
    )
}

export const cargoSectionViews = {
    'cargo-stackable': 'stackable',
    'cargo-non-stackable': 'non-stackable',
    'cargo-floor-required': 'floor-required',
    'cargo-unverified': 'unverified'
} as const

export type CargoCategorySection =
    keyof typeof cargoSectionViews

export function isCargoCategorySection(
    section: Section
): section is CargoCategorySection {

    return Object.prototype.hasOwnProperty.call(
        cargoSectionViews,
        section
    )
}

export type Section =
    | CargoCategorySection
    | FleetCategorySection
    | 'overview'
    | 'about'
    | 'fleet'
    | 'cargo'
    | 'shipments'
    | 'transportation-planning'
    | 'handling-durations'
    | 'travel-estimation'
    | 'locations'
    | 'geographic-compatibility'
    | 'movements'
    | 'dispatch'
    | 'operations'
    | 'freight-intelligence'
    | 'freight-seasonal'
    | 'freight-directional'
    | 'freight-market-pressure'
    | 'freight-gateways'
    | 'fuel-intelligence'

export interface NavigationItem {
    id: Section
    label: string
    badge?: string
    children?: NavigationItem[]
}

export interface NavigationGroup {
    label: string | null
    items: NavigationItem[]
}

export const navigationGroups: NavigationGroup[] = [
    {
        label: null,
        items: [
            { id: 'overview', label: 'Overview' }
        ]
    },
    {
        label: 'Transportation',
        items: [
            { id: 'shipments', label: 'Shipments' },
            {
                id: 'transportation-planning',
                label: 'Transportation Planning'
            },
            { id: 'movements', label: 'Movements' },
            { id: 'dispatch', label: 'Dispatch' }
        ]
    },
    {
        label: 'Resources',
        items: [
            {
                id: 'fleet',
                label: 'Fleet',
                children: [
                    { id: 'fleet-tractors', label: 'Tractors' },
                    { id: 'fleet-trailers', label: 'Trailers' },
                    { id: 'fleet-trucks-vans', label: 'Trucks & Vans' },
                    { id: 'fleet-containers', label: 'Containers' },
                    { id: 'fleet-support', label: 'Support Equipment' },
                    { id: 'fleet-specialized', label: 'Specialized & Other' }
                ]
            },
            {
                id: 'cargo',
                label: 'Cargo',
                children: [
                    {
                        id: 'cargo-stackable',
                        label: 'Stackable Cargo'
                    },
                    {
                        id: 'cargo-non-stackable',
                        label: 'Non-stackable Cargo'
                    },
                    {
                        id: 'cargo-floor-required',
                        label: 'Floor-Required Cargo'
                    },
                    {
                        id: 'cargo-unverified',
                        label: 'Unverified Handling'
                    }
                ]
            },
            { id: 'locations', label: 'Locations' }
        ]
    },
    {
        label: 'Business Intelligence',
        items: [
            { id: 'operations', label: 'Demand Analysis' },
            {
                id: 'freight-intelligence',
                label: 'Freight Market Intelligence',
                children: [
                    {
                        id: 'freight-seasonal',
                        label: 'Seasonal Freight'
                    },
                    {
                        id: 'freight-directional',
                        label: 'Directional Freight'
                    },
                    {
                        id: 'freight-market-pressure',
                        label: 'Market Pressure'
                    },
                    {
                        id: 'freight-gateways',
                        label: 'International Gateways'
                    }
                ]
            },
            {
                id: 'fuel-intelligence',
                label: 'Fuel Intelligence'
            }
        ]
    },
    {
        label: 'Planning Configuration',
        items: [
            {
                id: 'geographic-compatibility',
                label: 'Geographic Compatibility'
            },
            {
                id: 'handling-durations',
                label: 'Handling Durations'
            },
            {
                id: 'travel-estimation',
                label: 'Travel Estimation'
            }
        ]
    },
    {
        label: null,
        items: [
            { id: 'about', label: 'About CHARRON' }
        ]
    }
]

export const navigation: NavigationItem[] =
    navigationGroups.flatMap(group =>
        group.items.flatMap(item => [
            item,
            ...(item.children ?? [])
        ])
    )

export const titles: Record<Section, string> = {
    overview: 'Overview',
    about: 'About CHARRON',
    fleet: 'Fleet',
    'fleet-tractors': 'Tractors',
    'fleet-trailers': 'Trailers',
    'fleet-trucks-vans': 'Trucks & Vans',
    'fleet-containers': 'Containers',
    'fleet-support': 'Support Equipment',
    'fleet-specialized': 'Specialized & Other',
    cargo: 'Cargo',
    'cargo-stackable': 'Stackable Cargo',
    'cargo-non-stackable': 'Non-stackable Cargo',
    'cargo-floor-required': 'Floor-Required Cargo',
    'cargo-unverified': 'Unverified Handling',
    shipments: 'Shipments',
    'transportation-planning': 'Transportation Planning',
    'handling-durations': 'Handling Durations',
    'travel-estimation': 'Travel Estimation',
    locations: 'Locations',
    'geographic-compatibility': 'Geographic Compatibility',
    movements: 'Movements',
    dispatch: 'Dispatch',
    operations: 'Demand Analysis',
    'freight-intelligence': 'Freight Market Intelligence',
    'freight-seasonal': 'Seasonal Freight',
    'freight-directional': 'Directional Freight',
    'freight-market-pressure': 'Market Pressure',
    'freight-gateways': 'International Gateways',
    'fuel-intelligence': 'Fuel Intelligence',
}

export const descriptions: Record<Section, string> = {
    overview: 'Your logistics operations workspace.',
    about: 'Discover CHARRON and its capabilities.',
    fleet: 'Manage and register your equipment assets.',
    'fleet-tractors': 'Manage tractor assets.',
    'fleet-trailers': 'Manage trailer assets.',
    'fleet-trucks-vans': 'Manage straight trucks and cargo vans.',
    'fleet-containers': 'Manage transportation containers.',
    'fleet-support': 'Manage material handling and support equipment.',
    'fleet-specialized': 'Manage specialized and other equipment.',
    cargo: 'Manage cargo and its specifications.',
    'cargo-stackable':
        'Cargo with configured positive load-bearing capacity.',
    'cargo-non-stackable':
        'Cargo that cannot support additional cargo above it.',
    'cargo-floor-required':
        'Cargo requiring direct floor placement.',
    'cargo-unverified':
        'Cargo with incomplete handling characteristics.',
    shipments: 'Manage shipment demand and transportation requirements.',
    'transportation-planning':
        'Evaluate transportation opportunities across pending shipments.',
    'handling-durations':
        'Configure organization defaults and location-specific handling times.',
    'travel-estimation':
        'Configure travel speed and road distance estimation assumptions.',
    locations: 'Manage origins, destinations, and logistics facilities.',
    'geographic-compatibility':
        'Configure how CHARRON evaluates geographic compatibility.',
    movements: 'Prepare movements, assign equipment, and manage loading and manifests.',
    dispatch: 'Review readiness, authorize dispatch, and manage movement execution.',
    operations: 'Analyze geographic demand and operational opportunities.',
    'freight-intelligence':
        'Explore published freight intelligence and supporting analytical evidence.',
    'freight-seasonal':
        'Explore historical shipping intensity and seasonal freight activity.',
    'freight-directional':
        'Explore inbound and outbound freight patterns across geographic areas.',
    'freight-market-pressure':
        'Compare freight pricing, fuel, capacity and demand trends.',
    'freight-gateways':
        'Explore international gateway and cross-border freight activity.',
    'fuel-intelligence':
        'Explore nationwide fuel prices, historical trends, and future price estimates.',
}
