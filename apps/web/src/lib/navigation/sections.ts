export type Section =
    | 'overview'
    | 'about'
    | 'fleet'
    | 'cargo'
    | 'transport'
    | 'movements'
    | 'operations'

export interface NavigationItem {
    id: Section
    label: string
    badge?: string
}

export const navigation: NavigationItem[] = [
    { id: 'overview', label: 'Overview' },
    { id: 'about', label: 'About', badge: 'NEW' },
    { id: 'fleet', label: 'Fleet' },
    { id: 'cargo', label: 'Cargo' },
    { id: 'transport', label: 'Transport Management' },
    { id: 'movements', label: 'Movements' },
    { id: 'operations', label: 'Operations' },
]

export const titles: Record<Section, string> = {
    overview: 'Overview',
    about: 'About CHARRON',
    fleet: 'Fleet',
    cargo: 'Cargo',
    transport: 'Transport Management',
    movements: 'Movements',
    operations: 'Operations',
}

export const descriptions: Record<Section, string> = {
    overview: 'Your logistics operations workspace.',
    about: 'Discover CHARRON, its capabilities, and its vision for logistics operations.',
    fleet: 'Manage vehicles, trailers, and equipment.',
    cargo: 'Manage cargo and its specifications.',
    transport: 'Manage transportation demand, shipments, and operational locations.',
    movements: 'Plan and manage cargo movements.',
    operations: 'Analyze geographic demand and operational opportunities.',
}