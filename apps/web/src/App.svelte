<script lang="ts">
  import { onMount } from 'svelte'
  import { apiClient } from './lib/api/apiClient'
  import {
    ApiError,
    isExecutionOutcomeUncertain
  } from './lib/api/apiError'
  import LoginPage from './features/auth/LoginPage.svelte'
  import RegistrationPage
    from './features/auth/RegistrationPage.svelte'
  import LandingPage from './features/public/LandingPage.svelte'
  import CharronBrand from './lib/components/branding/CharronBrand.svelte'
  import OrganizationOnboardingPage
    from './features/business/OrganizationOnboardingPage.svelte'
  import {
    getSession, getProviders, selectedOrganization, chooseOrganization,
    initializeOperationalContext, clearOperationalContext, logout,
    createSandboxWorkspace, initializeSandboxContext,
    terminateSandboxWorkspace, type SandboxWorkspace,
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

  let sandbox: SandboxWorkspace | null = $state(null)
  let openingSandbox = $state(false)
  let exitingSandbox = $state(false)
  let sandboxError = $state('')

  const SANDBOX_CLEANUP_SECONDS = 30

  let sandboxCleanupRemaining = $state(0)

  let sandboxCleanupDeadline = 0

  let sandboxCleanupTimer:
          ReturnType<typeof setInterval> | undefined

  function sandboxCleanupStorageKey(userId: string): string {
    return `charron.sandbox.cleanupUntil.${userId}`
  }

  function clearSandboxCleanupTimer(): void {

    if (sandboxCleanupTimer !== undefined) {
      clearInterval(sandboxCleanupTimer)
      sandboxCleanupTimer = undefined
    }
  }

  function updateSandboxCleanupCountdown(): void {

    sandboxCleanupRemaining = Math.max(
            0,
            Math.ceil(
                    (sandboxCleanupDeadline - Date.now()) / 1000
            )
    )

    if (sandboxCleanupRemaining === 0) {

      clearSandboxCleanupTimer()
      sandboxCleanupDeadline = 0

      if (session) {
        sessionStorage.removeItem(
                sandboxCleanupStorageKey(session.userId)
        )
      }
    }
  }

  function startSandboxCleanupCountdown(): void {

    if (!session) {
      return
    }

    clearSandboxCleanupTimer()

    sandboxCleanupDeadline =
            Date.now() + SANDBOX_CLEANUP_SECONDS * 1000

    sessionStorage.setItem(
            sandboxCleanupStorageKey(session.userId),
            String(sandboxCleanupDeadline)
    )

    updateSandboxCleanupCountdown()

    sandboxCleanupTimer = setInterval(
            updateSandboxCleanupCountdown,
            250
    )
  }

  function restoreSandboxCleanupCountdown(): void {

    clearSandboxCleanupTimer()

    sandboxCleanupDeadline = 0
    sandboxCleanupRemaining = 0

    if (!session) {
      return
    }

    const stored = sessionStorage.getItem(
            sandboxCleanupStorageKey(session.userId)
    )

    if (stored === null) {
      return
    }

    const deadline = Number(stored)

    if (
            !Number.isFinite(deadline) ||
            deadline <= Date.now() ||
            deadline > Date.now() + SANDBOX_CLEANUP_SECONDS * 1000
    ) {

      sessionStorage.removeItem(
              sandboxCleanupStorageKey(session.userId)
      )

      return
    }

    sandboxCleanupDeadline = deadline

    updateSandboxCleanupCountdown()

    if (sandboxCleanupRemaining > 0) {

      sandboxCleanupTimer = setInterval(
              updateSandboxCleanupCountdown,
              250
      )
    }
  }

  interface SyntheticPopulationResponse {
    dataset: string
    status: 'POPULATED'
    totalRecords: number
    operationalLocations: number
    equipment: number
    cargoCatalogEntries: number
    shipments: number
    shipmentCargoLines: number
  }

  let populatingSandbox = $state(false)

  let populationResult:
          SyntheticPopulationResponse | null = $state(null)

  let populationError = $state('')

  function resetPopulationState(): void {
    populationResult = null
    populationError = ''
  }

  async function populateSandbox(): Promise<void> {

    if (
            !sandbox ||
            populatingSandbox ||
            exitingSandbox ||
            signingOut ||
            expired ||
            sandboxError ||
            populationResult
    ) {
      return
    }

    const sessionId = sandbox.sessionId

    populatingSandbox = true
    populationError = ''

    try {

      const result =
              await apiClient.post<SyntheticPopulationResponse>(
                      '/api/synthetic-data',
                      undefined,
                      {
                        fallbackMessage:
                                'Unable to load demonstration data.'
                      }
              )

      if (sandbox?.sessionId !== sessionId) {
        return
      }

      if (
              result.dataset !== 'colorado-distribution-v1' ||
              result.status !== 'POPULATED' ||
              result.totalRecords !== 13943
      ) {

        throw new Error(
                'Population could not be confirmed.'
        )
      }

      populationResult = result

    } catch (failure) {

      if (sandbox?.sessionId !== sessionId) {
        return
      }

      if (
              failure instanceof ApiError &&
              failure.status === 409
      ) {

        populationError =
                'The workspace already contains operational data ' +
                'or another population request is in progress. ' +
                'Existing records have not been overwritten.'

      } else if (isExecutionOutcomeUncertain(failure)) {

        populationError =
                'Population could not be confirmed. ' +
                'Check Fleet and Cargo before trying again.'

      } else {

        populationError =
                'Unable to load demonstration data. ' +
                'Verify that your sandbox is active and try again.'
      }

    } finally {

      populatingSandbox = false
    }
  }

  let sandboxExpiryTimer:
          ReturnType<typeof setTimeout> | undefined

  function clearSandboxExpiryTimer(): void {
    if (sandboxExpiryTimer !== undefined) {
      clearTimeout(sandboxExpiryTimer)
      sandboxExpiryTimer = undefined
    }
  }

  function scheduleSandboxExpiration(
          workspace: SandboxWorkspace
  ): void {

    clearSandboxExpiryTimer()

    sandboxExpiryTimer = setTimeout(() => {

      if (sandbox?.sessionId !== workspace.sessionId) {
        return
      }

      clearOperationalContext()
      sandbox = null
      activeSection = 'overview'

      sandboxError =
              'Your demonstration workspace has expired.'

    }, Math.max(
            0,
            Date.parse(workspace.expiresAt) - Date.now()
    ))
  }

  async function enterSandbox(): Promise<void> {

    if (
            !session ||
            openingSandbox ||
            exitingSandbox ||
            sandbox ||
            sandboxCleanupRemaining > 0
    ) {
      return
    }

    openingSandbox = true
    sandboxError = ''

    try {

      clearOperationalContext()

      const workspace = await createSandboxWorkspace()

      const initializedWorkspace =
              await initializeSandboxContext(workspace.sessionId)

      if (expired || signingOut) {
        clearOperationalContext()
        return
      }

      organization = null
      onboarding = false
      activeSection = 'overview'
      resetPopulationState()
      sandbox = initializedWorkspace

      scheduleSandboxExpiration(initializedWorkspace)

    } catch (failure) {

      clearOperationalContext()

      if (
              failure instanceof ApiError &&
              failure.code === 'SANDBOX_RESERVATION_CONFLICT'
      ) {

        startSandboxCleanupCountdown()
        sandboxError = ''

      } else {

        sandboxError = failure instanceof Error
                ? failure.message
                : 'Unable to open the demonstration workspace.'
      }

    } finally {

      openingSandbox = false
    }
  }

  async function exitSandbox(): Promise<void> {

    if (!sandbox || exitingSandbox || populatingSandbox) {
      return
    }

    if (!window.confirm(
            'Exit the sandbox? Your demonstration data will be removed.'
    )) {
      return
    }

    exitingSandbox = true
    sandboxError = ''

    const workspace = sandbox

    try {

      const outcome =
              await terminateSandboxWorkspace(workspace.sessionId)

      if (outcome === 'PENDING') {
        startSandboxCleanupCountdown()
      }

      clearSandboxExpiryTimer()
      sandbox = null
      activeSection = 'overview'

    } catch (failure) {

      sandboxError = failure instanceof Error
              ? failure.message
              : 'Unable to exit the demonstration workspace.'

    } finally {

      exitingSandbox = false
    }
  }
  let publicPage:
          'landing' | 'login' | 'register' = $state('landing')

  function startRegistration(): void {

    if (providers?.registrationEnabled !== true) {
      return
    }

    publicPage = 'register'
  }

  async function initialize(): Promise<void> {

    initializing = true
    initializationError = ''

    clearOperationalContext()
    clearSandboxExpiryTimer()
    sandbox = null

    try {

      session = await getSession()

      restoreSandboxCleanupCountdown()

      organization = null
      onboarding = false

      if (session) {

        organization = selectedOrganization(session)

        if (organization) {

          await initializeOperationalContext(
                  organization.id
          )

        } else if (
                session.organizations.length === 0 &&
                session.canCreateOrganization === true
        ) {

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
      clearSandboxExpiryTimer()
      clearSandboxCleanupTimer()
      sandbox = null
      expired = true
    }
    window.addEventListener(SESSION_EXPIRED, handleExpiration)
    void initialize()
    return () => {
      clearSandboxExpiryTimer()
      clearSandboxCleanupTimer()
      window.removeEventListener(SESSION_EXPIRED, handleExpiration)
    }
  })

  function selectOrganization(id: string): void {
    if (session && !sandbox && !openingSandbox) {
      chooseOrganization(session, id)
    }
  }

  function startOnboarding(): void {

    if (
            sandbox ||
            openingSandbox ||
            session?.canCreateOrganization !== true
    ) {

      return
    }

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
    if (
            signingOut ||
            openingSandbox ||
            exitingSandbox ||
            populatingSandbox
    ) {
      return
    }

    signingOut = true
    signOutError = ''
    clearSandboxExpiryTimer()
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
  import ShipmentsPage from './features/transport/ShipmentsPage.svelte'
  import LocationsPage from './features/transport/LocationsPage.svelte'
  import HandlingDurationsPage
    from './features/transport/HandlingDurationsPage.svelte'
  import TravelEstimationSettings
    from './features/transport/TravelEstimationSettings.svelte'
  import GeographicCompatibilitySettings
    from './features/transport/GeographicCompatibilitySettings.svelte'
  import MovementsPage from './features/movements/MovementsPage.svelte'

  import {
    titles,
    descriptions,
    fleetCategoryFilters,
    isFleetCategorySection,
    cargoSectionViews,
    isCargoCategorySection,
    type Section,
  } from './lib/navigation/sections'
  import IndividualWorkspace from "./features/individual/IndividualWorkspace.svelte";

  let activeSection: Section = $state('overview')

  function navigate(section: Section): void {

    if (populatingSandbox) {
      return
    }

    activeSection = section
  }
</script>

<svelte:head>
  <title>CHARRON | Track · Manage · Deliver</title>

  <meta
          name="description"
          content="CHARRON — A unified logistics orchestration platform by Aelum Foundry."
  />
</svelte:head>

{#if initializing || initializationError || expired || signingOut || signOutError}
  <main
          class="flex min-h-screen items-center justify-center
           bg-surface-base p-6 text-content-primary"
  >
    <section
            class="w-full max-w-md rounded-2xl border
             border-border-default bg-surface-panel
             p-8 shadow-xl"
    >
      <CharronBrand size="md" showTagline={true} />

      {#if expired}
        <p class="mt-6 text-content-secondary">
          Your operational session has expired.
        </p>

        <button
                class="mt-5 rounded-lg bg-action-primary
                 px-4 py-2 font-medium text-action-text
                 hover:bg-action-accent"
                onclick={() => window.location.reload()}
        >
          Continue
        </button>

      {:else if initializationError}
        <p role="alert" class="mt-6 text-red-300">
          {initializationError}
        </p>

        <button
                class="mt-5 rounded-lg bg-action-primary
                 px-4 py-2 font-medium text-action-text
                 hover:bg-action-accent"
                onclick={initialize}
        >
          Retry
        </button>

      {:else if signOutError}
        <p role="alert" class="mt-6 text-red-300">
          {signOutError}
        </p>

        <button
                class="mt-5 rounded-lg bg-action-primary
                 px-4 py-2 font-medium text-action-text
                 hover:bg-action-accent"
                onclick={signOut}
        >
          Retry sign-out
        </button>

      {:else}
        <p class="mt-6 text-content-secondary" role="status">
          {signingOut ? 'Signing out…' : 'Loading session…'}
        </p>
      {/if}

      <div
              class="mt-6 border-t border-border-default
               pt-4 text-center"
      >
        <p class="text-xs text-brand-gold">
          An Aelum Foundry Product
        </p>
      </div>

    </section>
  </main>

{:else if !session}

  {#if publicPage === 'landing'}

    <LandingPage
            onSignIn={() => publicPage = 'login'}
            onRegister={startRegistration}
            registrationEnabled={
                providers?.registrationEnabled === true
            }
    />

  {:else if publicPage === 'register'
  && providers?.registrationEnabled === true}

    <RegistrationPage
            onBack={() => publicPage = 'landing'}
            onSignIn={() => publicPage = 'login'}
    />

  {:else if providers}

    <LoginPage
            {providers}
            onBack={() => publicPage = 'landing'}
            onRegister={startRegistration}
    />

  {/if}

{:else if !sandbox && onboarding
        && session.canCreateOrganization === true}

  <OrganizationOnboardingPage
          displayName={session.displayName}
          canCancel={true}
          onCreated={organizationCreated}
          onCancel={cancelOnboarding}
          onLogout={signOut}
  />

{:else if !sandbox && session.organizations.length === 0}

  <IndividualWorkspace
          {session}
          onLogout={signOut}
          onCreateOrganization={startOnboarding}
          onRefreshSession={() => {
            if (!openingSandbox) void initialize()
          }}
          onEnterSandbox={enterSandbox}
          {openingSandbox}
          {sandboxError}
          {sandboxCleanupRemaining}
  />

{:else if !organization && !sandbox}
  <main
          class="flex min-h-screen items-center justify-center
           bg-surface-base p-6 text-content-primary"
  >
    <section
            class="w-full max-w-lg rounded-2xl border
             border-border-default bg-surface-panel
             p-8 shadow-xl"
    >
      <div class="mb-8">
        <CharronBrand size="md" showTagline={true} />
      </div>

      <h1 class="text-2xl font-semibold">
        Choose your organization
      </h1>

      <p class="mt-2 text-sm text-content-secondary">
        Signed in as {session.displayName}
      </p>

      <div class="mt-6 space-y-3">

        {#each session.organizations as org (org.id)}
          <button
                  type="button"
                  class="flex w-full items-center justify-between
                   gap-3 rounded-lg border border-border-strong
                   bg-surface-base p-4 text-left
                   transition-colors hover:border-action-primary
                   hover:bg-surface-hover"
                  onclick={() => selectOrganization(org.id)}
          >
            <span class="font-medium">
              {org.name}
            </span>

            <span class="flex items-center gap-3">
              <span class="text-xs text-content-secondary">
                {org.role}
              </span>

              <span
                      aria-hidden="true"
                      class="text-action-accent"
              >
                →
              </span>
            </span>
          </button>


        {/each}

      </div>

      {#if session.canCreateOrganization === true}
        <button
                type="button"
                onclick={startOnboarding}
                class="mt-4 w-full rounded-lg border
               border-action-primary bg-action-muted
               px-4 py-3 text-sm font-medium
               text-action-accent transition-colors
               hover:bg-surface-hover"
        >
          + Create organization
        </button>
      {/if}

      <button
              type="button"
              class="mt-6 rounded-lg border border-border-strong
               px-4 py-2 text-sm hover:bg-surface-hover"
              onclick={signOut}
      >
        Sign out
      </button>

      <div
              class="mt-6 border-t border-border-default
               pt-4 text-center"
      >
        <p class="text-xs text-brand-gold">
          An Aelum Foundry Product
        </p>
      </div>

    </section>
  </main>
{:else}
<div class="min-h-screen bg-surface-base text-content-primary">
  <Header
          {session}
          {activeSection}
          onNavigate={navigate}
          navigationEnabled={!sandbox || (!exitingSandbox && !sandboxError)}
          {organization}
          {sandbox}
          {exitingSandbox}
          onExitSandbox={exitSandbox}
          onSelectOrganization={selectOrganization}
          onCreateOrganization={startOnboarding}
          onLogout={signOut}
  />

  {#if sandbox}
    <div
            class="border-b border-amber-500/30
               bg-amber-500/10 px-3 py-3
               text-xs text-amber-200
               sm:px-6 sm:text-sm"
    >
      You are exploring a temporary demonstration workspace.
      Do not enter sensitive or actual business information.
    </div>

    {#if sandboxError}
      <div role="alert" class="px-6 py-3 text-sm text-red-300">
        {sandboxError}
      </div>
    {/if}
  {/if}

  {#if sandbox && (exitingSandbox || sandboxError)}

    <main class="mx-auto max-w-xl p-8">
      <p class="text-content-secondary">
        {exitingSandbox
            ? 'Closing your demonstration workspace…'
            : 'Operational access is suspended. Retry Exit sandbox or sign out.'}
      </p>
    </main>

  {:else}

  <div class="flex min-h-[calc(100vh-4rem)]">
    <Sidebar
            {activeSection}
            onNavigate={navigate}
    />

    <main class="min-w-0 flex-1 p-3 sm:p-5 lg:p-8">
      <div
              class={activeSection === 'shipments' ||
                     activeSection === 'transportation-planning' ||
                     activeSection === 'locations' ||
                     activeSection === 'movements' ||
                     activeSection === 'dispatch' ||
                     activeSection === 'operations' ||
                     activeSection === 'freight-intelligence' ||
                     activeSection === 'freight-seasonal' ||
                     activeSection === 'freight-directional' ||
                     activeSection === 'freight-market-pressure' ||
                     activeSection === 'freight-gateways' ||
                     activeSection === 'fuel-intelligence'
                    ? 'mx-auto w-full max-w-none'
                    : 'mx-auto max-w-6xl'}
      >
        {#if activeSection !== 'about'}
          <h2 class="text-2xl font-semibold tracking-tight lg:text-3xl">
            {titles[activeSection]}
          </h2>

          <p class="mt-2 text-content-secondary">
            {descriptions[activeSection]}
          </p>
        {/if}

        <div
                class="mt-4 rounded-xl border border-border-default
                           bg-surface-panel p-3
                           sm:p-4 lg:mt-8 lg:p-6"
        >
          {#if activeSection === 'overview'}
            <section class="space-y-4 pb-8">
              <h3 class="text-2xl font-semibold">
                Welcome to CHARRON
              </h3>

              <p class="text-sm font-medium text-content-secondary">
                Cargo Handling, Allocation, Routing,
                Resource Orchestration &amp; Networking
              </p>

              <p class="max-w-4xl leading-relaxed text-content-secondary">
                CHARRON is a unified logistics management, business
                intelligence, and operational decision-support platform
                designed to help transportation businesses understand
                freight markets, discover opportunities, assess schedules,
                coordinate resources, and execute the movement of cargo.
              </p>

              <p class="max-w-4xl leading-relaxed text-content-secondary">
                From independent operators to complex distribution networks,
                CHARRON connects shipments, operational locations,
                geographic and temporal planning, fleet, cargo,
                loading plans, manifests, and dispatch execution
                within a single scalable operational environment.
              </p>

              <button
                      type="button"
                      onclick={() => navigate('about')}
                      class="inline-flex items-center gap-2
                                       rounded-lg border border-action-primary/30
                                       bg-action-primary/10 px-4 py-2
                                       text-sm font-medium text-action-accent
                                       transition-colors
                                       hover:bg-action-primary/20"
              >
                Learn more about CHARRON
                <span aria-hidden="true">→</span>
              </button>

              <button
                      type="button"
                      onclick={() => navigate('transportation-planning')}
                      class="ml-2 inline-flex items-center gap-2
                             rounded-lg border border-border-strong
                             px-4 py-2 text-sm font-medium
                             text-content-primary
                             hover:bg-surface-hover"
              >
                Explore transportation planning
                <span aria-hidden="true">→</span>
              </button>

              <section
                      class="mt-6 space-y-4 rounded-xl border
                             border-border-default bg-surface-base p-6"
              >
                <div class="space-y-2">
                  <h3 class="text-xl font-semibold">
                    Freight Market Intelligence
                  </h3>

                  <p class="max-w-4xl text-sm leading-relaxed
                            text-content-secondary">
                    Understand where freight moves, when shipping
                    activity increases, and how broader transportation
                    market conditions change.
                  </p>
                </div>

                <div class="grid gap-3 sm:grid-cols-2 xl:grid-cols-4">
                  {#each [
                    {
                      title: 'Directional Freight',
                      description: 'Explore commodity-specific geographic freight activity through interactive nationwide heat maps.'
                    },
                    {
                      title: 'Seasonal Freight',
                      description: 'Identify recurring agricultural shipping patterns and seasonal freight concentrations.'
                    },
                    {
                      title: 'Market Pressure',
                      description: 'Compare freight rates, fuel prices, capacity indicators, and transportation demand.'
                    },
                    {
                      title: 'International Gateways',
                      description: 'Examine historical cross-border transportation activity and gateway shipping patterns.'
                    }
                  ] as capability (capability.title)}
                    <article
                            class="space-y-2 rounded-lg border
                                   border-border-default p-4"
                    >
                      <h4 class="text-sm font-semibold">
                        {capability.title}
                      </h4>

                      <p class="text-sm leading-relaxed
                                text-content-secondary">
                        {capability.description}
                      </p>
                    </article>
                  {/each}
                </div>

                <button
                        type="button"
                        onclick={() => navigate('freight-intelligence')}
                        class="inline-flex items-center gap-2
                               rounded-lg border border-action-primary/30
                               bg-action-primary/10 px-4 py-2
                               text-sm font-medium text-action-accent
                               hover:bg-action-primary/20"
                >
                  Explore Freight Market Intelligence
                  <span aria-hidden="true">→</span>
                </button>
              </section>
            </section>

            {#if sandbox}
              <section
                      class="mb-8 space-y-4 rounded-xl border
                             border-border-default bg-surface-base p-6"
                      aria-busy={populatingSandbox}
              >
                <h3 class="text-xl font-semibold">
                  Demonstration dataset
                </h3>

                <p class="text-sm text-content-secondary">
                  Explore a synthetic Colorado distribution network
                  with recurring shipment demand, delivery locations,
                  fleet equipment and cargo.
                </p>

                <div class="grid grid-cols-2 gap-3 sm:grid-cols-4">
                  <div class="rounded-lg border border-border-default p-3">
                    <p class="text-xl font-semibold">103</p>
                    <p class="text-xs text-content-secondary">
                      Locations
                    </p>
                  </div>

                  <div class="rounded-lg border border-border-default p-3">
                    <p class="text-xl font-semibold">20</p>
                    <p class="text-xs text-content-secondary">
                      Equipment assets
                    </p>
                  </div>

                  <div class="rounded-lg border border-border-default p-3">
                    <p class="text-xl font-semibold">50</p>
                    <p class="text-xs text-content-secondary">
                      Cargo catalog entries
                    </p>
                  </div>

                  <div class="rounded-lg border border-border-default p-3">
                    <p class="text-xl font-semibold">5,000</p>
                    <p class="text-xs text-content-secondary">
                      Shipments
                    </p>
                  </div>
                </div>

                {#if populationResult}
                  <p role="status" class="text-sm text-emerald-300">
                    Demonstration dataset loaded successfully.
                    {populationResult.totalRecords.toLocaleString()}
                    records created.
                  </p>

                  <div class="flex flex-wrap gap-3">
                    <button
                            type="button"
                            onclick={() => navigate('fleet')}
                            class="rounded-lg border border-border-strong
                                   px-4 py-2 text-sm hover:bg-surface-hover"
                    >
                      Explore fleet
                    </button>

                    <button
                            type="button"
                            onclick={() => navigate('cargo')}
                            class="rounded-lg border border-border-strong
                                   px-4 py-2 text-sm hover:bg-surface-hover"
                    >
                      Explore cargo
                    </button>

                    <button
                            type="button"
                            onclick={() => navigate('operations')}
                            class="rounded-lg border border-border-strong
                                   px-4 py-2 text-sm hover:bg-surface-hover"
                    >
                      Explore demand analysis
                    </button>
                  </div>

                {:else}

                  <button
                          type="button"
                          onclick={populateSandbox}
                          disabled={populatingSandbox || exitingSandbox}
                          class="rounded-lg bg-action-primary px-4 py-2
                                 text-sm font-medium text-action-text
                                 hover:bg-action-accent
                                 disabled:cursor-not-allowed
                                 disabled:opacity-50"
                  >
                    {populatingSandbox
                            ? 'Loading demonstration dataset…'
                            : 'Load demonstration dataset'}
                  </button>

                  <p class="text-xs text-content-secondary">
                    Available for empty sandbox workspaces.
                    Existing operational records will not be overwritten.
                  </p>

                {/if}

                {#if populationError}
                  <p role="alert" class="text-sm text-amber-300">
                    {populationError}
                  </p>
                {/if}

              </section>
            {/if}

            <div class="mb-8 border-t border-border-default"></div>

            <RoadmapSection />

          {:else if activeSection === 'about'}
            <AboutPage />

          {:else if activeSection === 'fleet'}
            {#key sandbox?.sessionId ?? organization?.id}
              <FleetPage />
            {/key}

          {:else if isFleetCategorySection(activeSection)}
            {#key `${sandbox?.sessionId ?? organization?.id}:${activeSection}`}
              <FleetPage categories={fleetCategoryFilters[activeSection]} />
            {/key}

          {:else if activeSection === 'cargo'}
            {#key sandbox?.sessionId ?? organization?.id}
              <CargoPage />
            {/key}

          {:else if isCargoCategorySection(activeSection)}
            {#key `${sandbox?.sessionId ?? organization?.id}:${activeSection}`}
              <CargoPage view={cargoSectionViews[activeSection]} />
            {/key}

          {:else if activeSection === 'shipments'}
            {#key sandbox?.sessionId ?? organization?.id}
              <ShipmentsPage
                      canManage={
                          sandbox !== null ||
                          organization?.permissions.includes(
                              'MANAGE_SHIPMENTS'
                          ) === true
                      }
                      canManageCommercial={
                          sandbox !== null ||
                          organization?.permissions.includes(
                              'MANAGE_COMMERCIAL_DATA'
                          ) === true
                      }
                      canReadCommercial={
                          sandbox !== null ||
                          organization?.permissions.includes(
                              'READ_COMMERCIAL_DATA'
                          ) === true
                      }
              />
            {/key}

          {:else if activeSection === 'locations'}
            {#key sandbox?.sessionId ?? organization?.id}
              <LocationsPage
                      canManage={
                          sandbox !== null ||
                          organization?.permissions.includes(
                              'MANAGE_LOCATIONS'
                          ) === true
                      }
              />
            {/key}

          {:else if activeSection === 'transportation-planning'}
            {#key sandbox?.sessionId ?? organization?.id}
              <ShipmentsPage
                      canManage={false}
                      planningMode={true}
              />
            {/key}

          {:else if activeSection === 'handling-durations'}
            {#key sandbox?.sessionId ?? organization?.id}
              <HandlingDurationsPage
                      canManage={
                          sandbox !== null ||
                          organization?.permissions.includes(
                              'MANAGE_HANDLING_DURATION_PROFILES'
                          ) === true
                      }
              />
            {/key}

          {:else if activeSection === 'travel-estimation'}
            {#key sandbox?.sessionId ?? organization?.id}
              <TravelEstimationSettings
                      canManage={
                          sandbox !== null ||
                          organization?.permissions.includes(
                              'MANAGE_TRAVEL_ESTIMATION_POLICY'
                          ) === true
                      }
              />
            {/key}

          {:else if activeSection === 'geographic-compatibility'}
            {#key sandbox?.sessionId ?? organization?.id}
              <GeographicCompatibilitySettings
                      canManage={
                          sandbox !== null ||
                          organization?.permissions.includes(
                              'MANAGE_GEOGRAPHIC_COMPATIBILITY_POLICY'
                          ) === true
                      }
              />
            {/key}

          {:else if activeSection === 'movements'}
            {#key sandbox?.sessionId ?? organization?.id}
              <MovementsPage />
            {/key}

          {:else if activeSection === 'dispatch'}
            {#key sandbox?.sessionId ?? organization?.id}
              <MovementsPage dispatchMode={true} />
            {/key}

          {:else if activeSection === 'freight-intelligence' ||
                    activeSection === 'freight-seasonal' ||
                    activeSection === 'freight-directional' ||
                    activeSection === 'freight-market-pressure' ||
                    activeSection === 'freight-gateways'}
            {#key `${sandbox?.sessionId ?? organization?.id}:${activeSection}`}
              {#await import('./features/intelligence/FreightIntelligencePage.svelte')}
                <p role="status" class="text-content-secondary">
                  Loading Freight Market Intelligence…
                </p>
              {:then module}
                <module.default
                    view={
                        activeSection === 'freight-seasonal'
                            ? 'seasonal'
                            : activeSection === 'freight-directional'
                                ? 'directional'
                                : activeSection === 'freight-market-pressure'
                                    ? 'market-pressure'
                                    : activeSection === 'freight-gateways'
                                        ? 'gateways'
                                        : 'overview'
                    }
                />
              {:catch}
                <p role="alert" class="text-sm text-red-300">
                  Unable to load Freight Market Intelligence.
                </p>
              {/await}
            {/key}

          {:else if activeSection === 'fuel-intelligence'}
            {#key sandbox?.sessionId ?? organization?.id}
              {#await import('./features/intelligence/FuelIntelligencePage.svelte')}
                <p role="status" class="text-content-secondary">
                  Loading Fuel Intelligence…
                </p>
              {:then module}
                <module.default />
              {:catch}
                <p role="alert" class="text-sm text-red-300">
                  Unable to load Fuel Intelligence.
                </p>
              {/await}
            {/key}

          {:else if activeSection === 'operations'}
            {#await import('./features/operations/OperationsPage.svelte')}
              <p role="status" class="text-content-secondary">
                Loading Operations…
              </p>
            {:then module}
              <module.default sandboxMode={sandbox !== null} />
            {:catch}
              <div role="alert" class="space-y-3">
                <p class="text-sm text-red-300">
                  Unable to load Operations.
                </p>

                <button
                    type="button"
                    onclick={() => window.location.reload()}
                    class="rounded-lg border border-border-strong
                           px-4 py-2 text-sm hover:bg-surface-hover"
                >
                  Reload application
                </button>
              </div>
            {/await}
          {/if}
        </div>
      </div>
    </main>
  </div>

  {/if}

</div>
{/if}
