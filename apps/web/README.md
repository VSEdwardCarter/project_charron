# CHARRON Web Application

The CHARRON frontend provides operational logistics workflows
through a Svelte and TypeScript single-page application.

## Technology

- Svelte 5
- TypeScript
- Vite
- Tailwind CSS
- OpenLayers
- Three.js

## Local Development

From this directory:

    npm ci
    npm run dev

The development server normally runs at:

http://localhost:5173

The CHARRON backend and its configured database services must
be available for operational workflows.

## Verification

    npm run check
    npm run build

Resolve TypeScript and Svelte diagnostics before release.

Production build artifacts are generated in `dist/`.

## Application Organization

- `src/features`: Business capability components.
- `src/lib/api`: Backend API contracts and communication.
- `src/lib/models`: Frontend data models.

The backend remains authoritative for operational state,
authorization, feasibility, and persistence.

## Loading Visualization

The loading workspace supports:

- Independent hypothetical previews.
- Movement-connected loading arrangements.
- Spatial feasibility presentation.
- Equipment-wide payload feasibility presentation.
- Persisted arrangement recovery.
- Stale arrangement detection.
- Computational limit messaging.
- Three-dimensional cargo placement visualization.
- Cargo identity colors and quantity legends.
- Interactive rotation, zoom, and camera controls.

The renderer uses instanced cargo geometry, batched outlines,
and on-demand rendering to reduce client-side resource consumption.

Spatially valid placements may be displayed while equipment
payload feasibility remains unresolved.

Independent previews do not establish equipment payload feasibility
and are not persisted.

Modeled cargo placement is not a certification of transportation
safety.

## Deployment

The frontend is built into static production assets and distributed
through the configured CHARRON beta web-serving infrastructure.

Development and production builds must use their appropriate
environment configuration.

Do not commit generated build artifacts or credentials.
