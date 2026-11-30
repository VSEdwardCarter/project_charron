export type Section =
    | 'overview'
    | 'about'
    | 'fleet'
    | 'cargo'
    | 'movements'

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
    { id: 'movements', label: 'Movements' },
]

export const titles: Record<Section, string> = {
    overview: 'Overview',
    about: 'About CHARRON',
    fleet: 'Fleet',
    cargo: 'Cargo',
    movements: 'Movements',
}

export const descriptions: Record<Section, string> = {
    overview: 'Your logistics operations workspace.',
    about: 'Discover CHARRON, its capabilities, and its vision for logistics operations.',
    fleet: 'Manage vehicles, trailers, and equipment.',
    cargo: 'Manage cargo and its specifications.',
    movements: 'Plan and manage cargo movements.',
}