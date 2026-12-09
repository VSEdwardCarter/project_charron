<script lang="ts">
  import { onMount } from 'svelte'
  import LoginPage from './features/auth/LoginPage.svelte'
  import OrganizationOnboardingPage
    from './features/business/OrganizationOnboardingPage.svelte'
  import {
    getSession, getProviders, selectedOrganization, chooseOrganization,
    initializeOperationalContext, clearOperationalContext, logout,
    SESSION_EXPIRED, type Session, type OrganizationAccess,
    type AuthenticationProviders,
  } from './lib/auth/session'

  let session: Session | null = $state(null)
  let organization: OrganizationAccess | null = $state(null)
  let providers: AuthenticationProviders | null = $state(null)
  let initializing = $state(true)
  let initializationError = $state('')
  let signingOut = $state(false)
  let signOutError = $state('')
  let expired = $state(false)
  let onboarding = $state(false)

  async function initialize(): Promise<void> {

    initializing = true
    initializationError = ''

    clearOperationalContext()

    try {

      session = await getSession()

      organization = null
      onboarding = false

      if (session) {

        organization = selectedOrganization(session)

        if (organization) {

          await initializeOperationalContext(
                  organization.id
          )

        } else if (session.organizations.length === 0) {

          onboarding = true
        }

      } else {

        providers = await getProviders()
      }

    } catch (failure) {

      initializationError = failure instanceof Error
              ? failure.message
              : 'Unable to initialize CHARRON.'

    } finally {

      initializing = false
    }
  }

  onMount(() => {
    const handleExpiration = () => {
      clearOperationalContext()
      expired = true
    }
    window.addEventListener(SESSION_EXPIRED, handleExpiration)
    void initialize()
    return () => window.removeEventListener(SESSION_EXPIRED, handleExpiration)
  })

  function selectOrganization(id: string): void {
    if (session) chooseOrganization(session, id)
  }

  function startOnboarding(): void {

    onboarding = true
  }

  function cancelOnboarding(): void {

    onboarding = false
  }

  async function organizationCreated(
          organizationId: string
  ): Promise<void> {

    const refreshedSession = await getSession()

    if (!refreshedSession) {

      clearOperationalContext()
      expired = true

      throw new Error(
              'Your session has expired. Sign in again.'
      )
    }

    const createdOrganization =
            refreshedSession.organizations.find(
                    org => org.id === organizationId
            )

    if (!createdOrganization) {

      throw new Error(
              'Organization was created, but workspace access ' +
              'could not be confirmed. Retry opening the workspace.'
      )
    }

    chooseOrganization(
            refreshedSession,
            organizationId
    )
  }

  async function signOut(): Promise<void> {
    signingOut = true
    signOutError = ''
    try {
      await logout()
      window.location.reload()
    } catch (failure) {
      signOutError = failure instanceof Error ? failure.message : 'Sign-out failed.'
    } finally {
      signingOut = false
    }
  }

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

{#if initializing || initializationError || expired || signingOut || signOutError}
  <main class="flex min-h-screen items-center justify-center bg-slate-950 p-6 text-slate-100">
    <section class="w-full max-w-md rounded-xl border border-slate-800 bg-slate-900 p-8">
      <h1 class="text-xl font-semibold">CHARRON</h1>
      {#if expired}
        <p class="mt-4 text-slate-300">Your operational session has expired.</p>
        <button class="mt-5 rounded-lg bg-emerald-600 px-4 py-2" onclick={() => window.location.reload()}>Continue</button>
      {:else if initializationError}
        <p role="alert" class="mt-4 text-red-300">{initializationError}</p>
        <button class="mt-5 rounded-lg bg-emerald-600 px-4 py-2" onclick={initialize}>Retry</button>
      {:else if signOutError}
        <p role="alert" class="mt-4 text-red-300">{signOutError}</p>
        <button class="mt-5 rounded-lg bg-emerald-600 px-4 py-2" onclick={signOut}>Retry sign-out</button>
      {:else}
        <p class="mt-4 text-slate-400" role="status">{signingOut ? 'Signing out…' : 'Loading session…'}</p>
      {/if}
    </section>
  </main>
{:else if !session}

  {#if providers}
    <LoginPage {providers} />
  {/if}

{:else if onboarding}

  <OrganizationOnboardingPage
          displayName={session.displayName}
          onCreated={organizationCreated}
          onCancel={cancelOnboarding}
          onLogout={signOut}
  />

{:else if !organization}
  <main class="flex min-h-screen items-center justify-center bg-slate-950 p-6 text-slate-100">
    <section class="w-full max-w-lg rounded-xl border border-slate-800 bg-slate-900 p-8">
      <h1 class="text-2xl font-semibold">Choose your organization</h1>
      <p class="mt-2 text-sm text-slate-400">Signed in as {session.displayName}</p>
      {#each session.organizations as org (org.id)}
        <button class="mt-4 flex w-full justify-between rounded-lg border border-slate-700 p-4 text-left hover:border-emerald-500" onclick={() => selectOrganization(org.id)}>
          <span>{org.name}</span><span class="text-sm text-slate-400">{org.role}</span>
        </button>
      {:else}

        <p class="mt-5 text-slate-300">

          You do not currently have an active organization.
          Create an organization to establish your workspace.

        </p>

      {/each}

      <button
              type="button"
              onclick={startOnboarding}
              class="mt-4 w-full rounded-lg border border-emerald-700
           bg-emerald-950/30 px-4 py-3 text-sm
           font-medium text-emerald-400
           hover:bg-emerald-950"
      >
        + Create organization
      </button>
      <button class="mt-6 rounded-lg border border-slate-700 px-4 py-2" onclick={signOut}>Sign out</button>
    </section>
  </main>
{:else}
<div class="min-h-screen bg-slate-950 text-slate-100">
  <Header
          {session}
          {organization}
          onSelectOrganization={selectOrganization}
          onCreateOrganization={startOnboarding}
          onLogout={signOut}
  />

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
{/if}
