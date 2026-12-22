<script lang="ts">
    interface RoadmapCapability {
        title: string
        description: string
        release: string
        workspace?: string
    }

    const availableCapabilities: RoadmapCapability[] = [
        {
            title: 'Freight Market Intelligence',
            description:
                'Explore nationwide commodity-specific freight activity through interactive heat maps, inspect geographic freight zones, evaluate historical seasonal shipping patterns, compare freight market pressure indicators, and examine international gateway activity.',
            release: 'Current Beta',
            workspace: 'Freight Market Intelligence'
        },
        {
            title: 'Geographic Operations & Shipment Intelligence',
            description:
                'Explore shipment demand through interactive geographic visualization, identify concentrations of delivery activity, and evaluate inbound and outbound shipment demand across operational locations.',
            release: 'Current Beta',
            workspace: 'Demand Analysis'
        },
        {
            title: 'Geographic Transportation Opportunities',
            description:
                'Discover compatible shipment demand, identify consolidation and sequential transportation opportunities, compare alternative pickup and delivery sequences, and explore their geographic relationships through interactive maps.',
            release: 'Current Beta',
            workspace: 'Transportation Planning'
        },
        {
            title: 'Preliminary Transportation Assessment',
            description:
                'Evaluate shipment sequences against service windows using travel and handling duration estimates. Review temporal feasibility, estimated schedules, maximum lateness, and the evidence supporting each assessment.',
            release: 'Current Beta',
            workspace: 'Transportation Planning'
        },
        {
            title: 'Handling Duration Configuration',
            description:
                'Use CHARRON system handling estimates or configure organization-wide and location-specific duration ranges for processing, unloading, load reconfiguration, and loading.',
            release: 'Current Beta',
            workspace: 'Handling Durations'
        },
        {
            title: 'Travel Estimation Policies',
            description:
                'Estimate transportation durations using CHARRON system assumptions or organization-defined effective travel speeds and road distance multipliers, with traceable estimation provenance.',
            release: 'Current Beta',
            workspace: 'Travel Estimation'
        }
    ]

    const plannedCapabilities: RoadmapCapability[] = [
        {
            title: 'Personnel & Credential Management',
            description:
                'Manage drivers, employees, and contractors, including licenses, endorsements, professional qualifications, port access credentials, security clearances, availability, and assignment eligibility.',
            release: 'Future Release'
        },
        {
            title: 'Contract Opportunity Intelligence',
            description:
                'Discover private-sector logistics opportunities, evaluate organizational alignment, identify capability gaps, and discover potential teaming partners. Future expansion will include public-sector contracting opportunities.',
            release: 'Future Release'
        },
        {
            title: 'Contract Feasibility & Bid Analysis',
            description:
                'Evaluate contract requirements against available equipment, personnel, and operational capacity. Estimate resource gaps, acquisition alternatives, operating costs, break-even thresholds, and profitability to support informed bid submissions.',
            release: 'Future Release'
        },
        {
            title: 'Operations Analytics & Decision Support',
            description:
                'Evaluate fleet utilization, geographic demand, regional performance, resource allocation, customer concentration, and network expansion opportunities through configurable operational analytics and geographic scope.',
            release: 'Future Release'
        },
        {
            title: 'Resource Substitution Intelligence',
            description:
                'Identify and rank alternative equipment and personnel when assigned resources become unavailable. Evaluate compatibility, capabilities, location, availability, and operational constraints while explaining substitution recommendations.',
            release: 'Future Release'
        }
    ]

    const advancedCapabilities: RoadmapCapability[] = [
        {
            title: 'Geographic Compatibility System Defaults',
            description:
                'Provide configurable system-wide geographic compatibility criteria so organizations can begin preliminary transportation planning without first establishing their own geographic policies.',
            release: 'Target v1.0.0'
        },
        {
            title: 'Integrated Shipment & Capacity Feasibility',
            description:
                'Extend existing geographic and temporal transportation assessments to account for cargo composition, equipment suitability, available capacity, loading feasibility, and operational resource constraints.',
            release: 'Target v1.0.0'
        },
        {
            title: 'Multi-Shipment Route Optimization',
            description:
                'Evaluate and optimize transportation plans involving multiple shipments, pickup and delivery sequences, available transportation resources, and competing operational objectives.',
            release: 'Target v1.0.0'
        },
        {
            title: 'Transportation Cost Estimation',
            description:
                'Estimate transportation operating costs using proposed movement distances, travel and handling durations, fuel consumption, equipment expenses, labor, and other configurable cost assumptions.',
            release: 'Future Release'
        },
        {
            title: 'Recurring Route & Distribution Scheduling',
            description:
                'Create reusable routes, recurring delivery schedules, multi-stop distribution operations, vendor delivery windows, and scheduled milk runs.',
            release: 'Future Release'
        },
        {
            title: 'Dynamic Route Capacity Management',
            description:
                'Evaluate changing weight, volume, pallet capacity, and available equipment capacity throughout multi-stop delivery and collection operations.',
            release: 'Target v1.0.0'
        },
        {
            title: 'Operational Cost & Profitability Analysis',
            description:
                'Compare anticipated and actual delivery costs, evaluate customer and vendor profitability, assess route expansion opportunities, and monitor operational margins.',
            release: 'Future Release'
        },
        {
            title: 'Financial & Accounting Interoperability',
            description:
                'Capture operational revenue, expenses, labor, fuel, equipment costs, and billable services. Support accounting-ready exports, financial reconciliation, and future integration with external accounting platforms.',
            release: 'Future Release'
        }
    ]
</script>

<section class="mt-8 space-y-8">

    <div>
        <h3 class="text-xl font-semibold text-white">
            Product Roadmap
        </h3>

        <p class="mt-2 text-sm text-content-secondary">
            Explore recently delivered capabilities and planned
            enhancements supporting the continued evolution of
            CHARRON as an integrated logistics orchestration platform.
        </p>
    </div>

    <!-- Recently delivered capabilities -->

    <section>
        <h4 class="text-lg font-medium text-content-primary">
            Available Capabilities
        </h4>

        <p class="mt-1 text-sm text-content-muted">
            Recently delivered operational capabilities.
        </p>

        <div class="mt-4 grid gap-4 lg:grid-cols-2">

            {#each availableCapabilities as capability (capability.title)}

                <article class="rounded-xl border border-border-default
                                bg-surface-base/50 p-5">

                    <div class="flex flex-wrap items-center
                                justify-between gap-2">

                        <span class="rounded border border-green-800
                                     bg-green-950/40 px-2 py-1
                                     text-xs font-medium text-green-400">
                            Available
                        </span>

                        <span class="text-xs text-content-muted">
                            {capability.release}
                        </span>

                    </div>

                    <h5 class="mt-4 text-base font-semibold text-content-primary">
                        {capability.title}
                    </h5>

                    <p class="mt-2 text-sm leading-relaxed text-content-secondary">
                        {capability.description}
                    </p>

                    {#if capability.workspace}

                        <p class="mt-4 text-xs text-green-400">
                            Available in {capability.workspace}
                        </p>

                    {/if}

                </article>

            {/each}

        </div>
    </section>

    <!-- Advanced operational capabilities -->

    <section>
        <h4 class="text-lg font-medium text-content-primary">
            Advanced Operations
        </h4>

        <p class="mt-1 text-sm text-content-muted">
            Planned capabilities supporting the first full CHARRON release and subsequent operational enhancements.
        </p>

        <div class="mt-4 grid gap-4 lg:grid-cols-2">

            {#each advancedCapabilities as capability (capability.title)}

                <article class="rounded-xl border border-border-default
                                bg-surface-base/50 p-5">

                    <div class="flex flex-wrap items-center
                                justify-between gap-2">

                        <span class="rounded border border-amber-800
                                     bg-amber-950/40 px-2 py-1
                                     text-xs font-medium text-amber-400">
                            Planned
                        </span>

                        <span class="text-xs text-content-muted">
                            {capability.release}
                        </span>

                    </div>

                    <h5 class="mt-4 text-base font-semibold text-content-primary">
                        {capability.title}
                    </h5>

                    <p class="mt-2 text-sm leading-relaxed text-content-secondary">
                        {capability.description}
                    </p>

                    <p class="mt-4 text-xs text-content-muted">
                        Not yet available
                    </p>

                </article>

            {/each}

        </div>
    </section>

    <!-- Planned capabilities -->

    <section>
        <h4 class="text-lg font-medium text-content-primary">
            Planned Capabilities
        </h4>

        <p class="mt-1 text-sm text-content-muted">
            Future operational and business intelligence capabilities.
        </p>

        <div class="mt-4 grid gap-4 lg:grid-cols-2">

            {#each plannedCapabilities as capability (capability.title)}

                <article class="rounded-xl border border-border-default
                                bg-surface-base/50 p-5">

                    <div class="flex flex-wrap items-center
                                justify-between gap-2">

                        <span class="rounded border border-amber-800
                                     bg-amber-950/40 px-2 py-1
                                     text-xs font-medium text-amber-400">
                            Planned
                        </span>

                        <span class="text-xs text-content-muted">
                            {capability.release}
                        </span>

                    </div>

                    <h5 class="mt-4 text-base font-semibold text-content-primary">
                        {capability.title}
                    </h5>

                    <p class="mt-2 text-sm leading-relaxed text-content-secondary">
                        {capability.description}
                    </p>

                    <p class="mt-4 text-xs text-content-muted">
                        Not yet available
                    </p>

                </article>

            {/each}

        </div>
    </section>

    <p class="border-t border-border-default pt-4 text-xs text-content-muted">
        Planned capabilities represent future product development.
        Scope and release sequencing are subject to change.
    </p>

</section>