<script lang="ts">
  import RoadmapSection from './features/overview/RoadmapSection.svelte'
  import AboutPage from './features/about/AboutPage.svelte'
  import Header from './lib/components/layout/Header.svelte'
  import Sidebar from './lib/components/layout/Sidebar.svelte'
  import FleetPage from './features/fleet/FleetPage.svelte'
  import CargoPage from './features/cargo/CargoPage.svelte'
  import MovementsPage from './features/movements/MovementsPage.svelte'

  import {
    titles,
    descriptions,
    type Section,
  } from './lib/navigation/sections'

  let activeSection: Section = $state('overview')

  function navigate(section: Section): void {
    activeSection = section
  }
</script>

<svelte:head>
  <title>CHARRON | Logistics Operations</title>
  <meta
          name="description"
          content="CHARRON is a unified logistics management and resource orchestration platform."
  />
</svelte:head>

<div class="min-h-screen bg-slate-950 text-slate-100">
  <Header />

  <div class="flex min-h-[calc(100vh-4rem)]">
    <Sidebar
            {activeSection}
            onNavigate={navigate}
    />

    <main class="min-w-0 flex-1 p-8">
      <div
              class={activeSection === 'movements'
                    ? 'mx-auto w-full max-w-none'
                    : 'mx-auto max-w-6xl'}
      >
        {#if activeSection !== 'about'}
          <h2 class="text-3xl font-semibold tracking-tight">
            {titles[activeSection]}
          </h2>

          <p class="mt-2 text-slate-400">
            {descriptions[activeSection]}
          </p>
        {/if}

        <div
                class="mt-8 rounded-xl border border-slate-800
                           bg-slate-900 p-6"
        >
          {#if activeSection === 'overview'}
            <section class="space-y-4 pb-8">
              <h3 class="text-2xl font-semibold">
                Welcome to CHARRON
              </h3>

              <p class="text-sm font-medium text-slate-400">
                Cargo Handling, Allocation, Routing,
                Resource Orchestration &amp; Networking
              </p>

              <p class="max-w-4xl leading-relaxed text-slate-300">
                CHARRON is a unified logistics management
                and resource orchestration platform designed
                to help organizations plan, coordinate,
                validate, and execute the movement of cargo.
              </p>

              <p class="max-w-4xl leading-relaxed text-slate-400">
                From independent operators to complex
                distribution networks, CHARRON is designed
                to connect equipment, cargo, loading plans,
                manifests, and movement execution within
                a single scalable operational environment.
              </p>

              <button
                      type="button"
                      onclick={() => navigate('about')}
                      class="inline-flex items-center gap-2
                                       rounded-lg border border-emerald-500/30
                                       bg-emerald-500/10 px-4 py-2
                                       text-sm font-medium text-emerald-400
                                       transition-colors
                                       hover:bg-emerald-500/20"
              >
                Learn more about CHARRON
                <span aria-hidden="true">→</span>
              </button>
            </section>

            <div class="mb-8 border-t border-slate-800"></div>

            <RoadmapSection />

          {:else if activeSection === 'about'}
            <AboutPage />

          {:else if activeSection === 'fleet'}
            <FleetPage />

          {:else if activeSection === 'cargo'}
            <CargoPage />

          {:else if activeSection === 'movements'}
            <MovementsPage />
          {/if}
        </div>
      </div>
    </main>
  </div>
</div>