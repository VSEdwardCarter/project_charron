<script lang="ts">
    const capabilities = [
        {
            title: 'Fleet & Equipment Management',
            description:
                'Register and manage vehicles, trailers, equipment specifications, configurations, capabilities, and cargo spaces.'
        },
        {
            title: 'Cargo Management',
            description:
                'Maintain reusable cargo definitions, physical measurements, packaging characteristics, stackability, floor-placement requirements, and handling constraints for transportation and loading operations.'
        },
        {
            title: 'Shipment Management',
            description:
                'Register, search, modify, and cancel transportation demand with cargo composition, operational origins and destinations, pickup availability, delivery windows, and controlled demand revisions.'
        },
        {
            title: 'Operational Location Management',
            description:
                'Register and maintain a directory of organization-owned logistics facilities, distribution centers, customer sites, and other transportation locations using physical addresses and geographic coordinates.'
        },
        {
            title: 'Movement Planning',
            description:
                'Plan cargo movements, establish origins and destinations, schedule transportation, and allocate equipment.'
        },
        {
            title: 'Load Planning & Visualization',
            description:
                'Generate and visualize three-dimensional cargo arrangements using equipment cargo spaces and cargo measurements.'
        },
        {
            title: 'Manifest Management',
            description:
                'Generate, review, issue, version, and retain movement manifests as historical operational records.'
        },
        {
            title: 'Operational Readiness',
            description:
                'Assess dispatch readiness, identify blocking conditions, record quality verification, and establish explicit dispatch authorization.'
        },
        {
            title: 'Movement Execution',
            description:
                'Manage the movement lifecycle from planning and dispatch through transportation and completion.'
        },
        {
            title: 'Operational Accountability',
            description:
                'Maintain historical manifest records, quality verification records, dispatch authorization records, and controlled operational state transitions.'
        },
        {
            title: 'Geographic Operations & Shipment Intelligence',
            description:
                'Explore shipment demand through interactive maps, identify geographic concentrations, evaluate inbound and outbound shipment activity, and discover the busiest operational locations within selected delivery windows.'
        },
        {
            title: 'Geographic Transportation Opportunities',
            description:
                'Discover geographically compatible pending shipments, identify consolidation and sequential transportation opportunities, evaluate alternative pickup and delivery sequences, and visualize them on interactive maps.'
        },
        {
            title: 'Preliminary Transportation Assessment',
            description:
                'Evaluate transportation sequences against pickup availability and delivery windows using estimated travel and handling duration ranges. Review temporal feasibility, estimated schedules, lateness, and the assumptions supporting each assessment.'
        },
        {
            title: 'Configurable Planning Assumptions',
            description:
                'Configure geographic compatibility criteria, organization-wide travel estimation policies, and organization or location-specific handling durations. CHARRON provides system defaults for travel and handling estimates and preserves the provenance of assessment inputs.'
        },
        {
            title: 'Secure Organizational Workspaces',
            description:
                'Maintain separate organizational environments with authenticated access, role-based permissions, and isolated operational data.'
        },
        {
            title: 'Interactive Demonstration Workspace',
            description:
                'Explore CHARRON using a realistic synthetic logistics network containing equipment, cargo, distribution centers, customer locations, and shipment demand within an isolated demonstration environment.'
        }
    ];

    const audiences = [
        {
            title: 'Independent Operators',
            description:
                'Manage equipment, cargo, loading requirements, and individual transportation movements.'
        },
        {
            title: 'Small & Growing Businesses',
            description:
                'Coordinate multiple resources and movements while establishing consistent operational processes.'
        },
        {
            title: 'Enterprise Organizations',
            description:
                'Establish a foundation for coordinated logistics operations across increasingly complex equipment, cargo, and distribution networks.'
        }
    ];
</script>

<div class="mx-auto max-w-7xl space-y-8 p-6">

    <!-- Product identity -->
    <section class="space-y-3">
        <div class="flex flex-wrap items-center gap-3">
            <h1 class="text-3xl font-bold">
                About CHARRON
            </h1>

            <span
                    class="rounded-full border border-amber-500/40
                       bg-amber-500/10 px-3 py-1 text-xs
                       font-semibold text-amber-600"
            >
                BETA
            </span>
        </div>

        <p class="text-sm font-medium opacity-70">
            Cargo Handling, Allocation, Routing,
            Resource Orchestration &amp; Networking
        </p>

        <p class="max-w-4xl text-lg leading-relaxed">
            A unified logistics management, operational decision-support,
            and resource orchestration platform for understanding shipment
            demand, discovering transportation opportunities, assessing
            preliminary schedules, coordinating resources, validating loads,
            and executing the movement of cargo.
        </p>
    </section>

    <!-- Product purpose -->
    <section class="space-y-3 rounded-lg border border-current/15 p-6">
        <h2 class="text-xl font-semibold">
            What is CHARRON?
        </h2>

        <p class="leading-relaxed opacity-85">
            CHARRON brings shipment demand, geographic and temporal
            transportation assessment, equipment, cargo, loading,
            movement planning, operational readiness, and transportation
            execution together within a single operational environment.
        </p>

        <p class="leading-relaxed opacity-85">
            Rather than managing these activities as
            disconnected processes, CHARRON connects
            operational resources and requirements to help
            organizations understand what needs to move,
            where shipment demand exists, which shipments could be
            transported together, whether preliminary schedules satisfy
            delivery windows, what resources are available, how cargo
            can be arranged, and whether a movement satisfies
            established dispatch requirements.
        </p>

        <p class="leading-relaxed opacity-85">
            CHARRON is designed to support organizations
            of different sizes without requiring every
            organization to adopt the same level of
            operational complexity.
        </p>
    </section>

    <!-- Target audiences -->
    <section class="space-y-4">
        <h2 class="text-xl font-semibold">
            Who is CHARRON designed for?
        </h2>

        <div class="grid gap-4 md:grid-cols-3">
            {#each audiences as audience (audience.title)}
                <article
                        class="space-y-2 rounded-lg
                           border border-current/15 p-5"
                >
                    <h3 class="font-semibold">
                        {audience.title}
                    </h3>

                    <p class="text-sm leading-relaxed opacity-80">
                        {audience.description}
                    </p>
                </article>
            {/each}
        </div>
    </section>

    <!-- Current capabilities -->
    <section class="space-y-4">
        <div class="space-y-1">
            <h2 class="text-xl font-semibold">
                What can CHARRON do today?
            </h2>

            <p class="text-sm opacity-70">
                Capabilities implemented in the current release.
            </p>
        </div>

        <div class="grid gap-4 md:grid-cols-2">
            {#each capabilities as capability (capability.title)}
                <article
                        class="space-y-2 rounded-lg
                           border border-current/15 p-5"
                >
                    <div class="flex items-center gap-2">
                        <span
                                class="h-2 w-2 shrink-0
                                   rounded-full bg-emerald-500"
                                aria-hidden="true"
                        ></span>

                        <h3 class="font-semibold">
                            {capability.title}
                        </h3>
                    </div>

                    <p class="text-sm leading-relaxed opacity-80">
                        {capability.description}
                    </p>
                </article>
            {/each}
        </div>
    </section>

    <!-- Product vision -->
    <section class="space-y-4 rounded-lg border border-current/15 p-6">
        <h2 class="text-xl font-semibold">
            Beyond Logistics Management
        </h2>

        <p class="leading-relaxed opacity-85">
            CHARRON extends traditional logistics management by
            connecting operational data with evidence-based planning
            and decision-support capabilities. The platform will
            progressively expand toward integrated resource allocation,
            transportation optimization, and business decision support.
        </p>

        <p class="leading-relaxed opacity-85">
            Future capabilities are intended to help
            organizations answer increasingly complex
            operational and business questions:
        </p>

        <ul class="list-disc space-y-2 pl-6 opacity-85">
            <li>
                Can available resources support a proposed
                transportation requirement?
            </li>

            <li>
                What are the anticipated costs and
                profitability of an operation?
            </li>

            <li>
                How can existing distribution operations
                accommodate additional customers?
            </li>

            <li>
                What equipment or personnel alternatives
                are available when assigned resources
                become unavailable?
            </li>

            <li>
                Can the organization support the
                requirements of a potential contract?
            </li>

            <li>
                Where can operational efficiency and
                resource utilization be improved?
            </li>
        </ul>

        <p class="text-sm opacity-70">
            Geographic discovery and preliminary transportation
            assessment are already available. Integrated resource
            feasibility, automated route optimization, transportation
            cost estimation, and contract feasibility remain planned
            capabilities. Refer to the Overview roadmap for
            development status.
        </p>
    </section>

    <!-- Release information -->
    <section
            class="space-y-3 rounded-lg border border-amber-500/30
               bg-amber-500/5 p-6"
    >
        <h2 class="text-xl font-semibold">
            Current Release Status
        </h2>

        <p class="text-sm leading-relaxed">
            CHARRON is currently available as a functional
            beta for controlled evaluation, demonstration,
            and product feedback.
        </p>

        <p class="text-sm leading-relaxed">
            Authentication, role-based permissions,
            organizational data isolation, and isolated
            demonstration workspaces are implemented.
            Continued security hardening, scalability testing,
            and production readiness assessments remain
            ongoing.
        </p>

        <p class="text-sm leading-relaxed">
            Loading arrangements, geographic compatibility results,
            travel and handling estimates, and preliminary
            transportation schedules are decision-support capabilities.
            They do not guarantee arrival times, establish road-route
            suitability, authorize dispatch, or replace professional
            judgment, physical inspections, load securement requirements,
            or applicable transportation regulations.
        </p>
    </section>

</div>