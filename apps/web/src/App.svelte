<script lang="ts">
  import { onMount } from 'svelte'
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

    if (!session || openingSandbox || exitingSandbox || sandbox) {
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
      sandbox = initializedWorkspace

      scheduleSandboxExpiration(initializedWorkspace)

    } catch (failure) {

      clearOperationalContext()

      sandboxError = failure instanceof Error
              ? failure.message
              : 'Unable to open the demonstration workspace.'

    } finally {

      openingSandbox = false
    }
  }

  async function exitSandbox(): Promise<void> {

    if (!sandbox || exitingSandbox) {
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

      await terminateSandboxWorkspace(workspace.sessionId)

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
      sandbox = null
      expired = true
    }
    window.addEventListener(SESSION_EXPIRED, handleExpiration)
    void initialize()
    return () => {
      clearSandboxExpiryTimer()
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
    if (signingOut || openingSandbox || exitingSandbox) {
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
  import MovementsPage from './features/movements/MovementsPage.svelte'

  import {
    titles,
    descriptions,
    type Section,
  } from './lib/navigation/sections'
  import IndividualWorkspace from "./features/individual/IndividualWorkspace.svelte";

  let activeSection: Section = $state('overview')

  function navigate(section: Section): void {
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
               bg-amber-500/10 px-6 py-3
               text-sm text-amber-200"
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

          <p class="mt-2 text-content-secondary">
            {descriptions[activeSection]}
          </p>
        {/if}

        <div
                class="mt-8 rounded-xl border border-border-default
                           bg-surface-panel p-6"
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
                CHARRON is a unified logistics management
                and resource orchestration platform designed
                to help organizations plan, coordinate,
                validate, and execute the movement of cargo.
              </p>

              <p class="max-w-4xl leading-relaxed text-content-secondary">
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
                                       rounded-lg border border-action-primary/30
                                       bg-action-primary/10 px-4 py-2
                                       text-sm font-medium text-action-accent
                                       transition-colors
                                       hover:bg-action-primary/20"
              >
                Learn more about CHARRON
                <span aria-hidden="true">→</span>
              </button>
            </section>

            <div class="mb-8 border-t border-border-default"></div>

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

  {/if}

</div>
{/if}
