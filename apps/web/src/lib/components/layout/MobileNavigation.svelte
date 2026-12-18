<script lang="ts">

    import { onMount } from 'svelte'

    import Sidebar from './Sidebar.svelte'

    import type {
        Section
    } from '../../navigation/sections'

    interface Props {

        activeSection: Section

        onNavigate: (section: Section) => void
    }

    let {

        activeSection,

        onNavigate

    }: Props = $props()

    let drawer = $state<HTMLDialogElement | undefined>(undefined)

    let opened = $state(false)

    // ========================================================
    // Drawer controls
    // ========================================================

    function openDrawer(): void {

        if (!drawer || drawer.open) {

            return
        }

        drawer.showModal()

        opened = true
    }

    function closeDrawer(): void {

        if (drawer?.open) {

            drawer.close()
        }

        opened = false
    }

    function navigate(section: Section): void {

        closeDrawer()

        onNavigate(section)
    }

    function handleBackdropClick(event: MouseEvent): void {

        if (!drawer || event.target !== drawer) {

            return
        }

        const bounds = drawer.getBoundingClientRect()

        const outside =

            event.clientX < bounds.left ||

            event.clientX > bounds.right ||

            event.clientY < bounds.top ||

            event.clientY > bounds.bottom

        if (outside) {

            closeDrawer()
        }
    }

    // ========================================================
    // Responsive lifecycle
    // ========================================================

    onMount(() => {

        const desktop = window.matchMedia(
            '(min-width: 64rem)'
        )

        function handleViewportChange(): void {

            if (desktop.matches) {

                closeDrawer()
            }
        }

        const element = drawer

        element?.addEventListener(
            'click',
            handleBackdropClick
        )

        desktop.addEventListener(
            'change',
            handleViewportChange
        )

        return () => {

            desktop.removeEventListener(
                'change',
                handleViewportChange
            )

            element?.removeEventListener(
                'click',
                handleBackdropClick
            )

            closeDrawer()
        }
    })

</script>

<button
        type="button"
        aria-label="Open navigation menu"
        aria-haspopup="dialog"
        aria-expanded={opened}
        aria-controls="mobile-navigation-drawer"
        onclick={openDrawer}
        class="flex h-11 w-11 shrink-0 items-center justify-center
           rounded-lg border border-border-strong
           text-content-primary hover:bg-surface-hover lg:hidden"
>

    <span
            aria-hidden="true"
            class="flex flex-col gap-1.5"
    >

        <span class="h-0.5 w-5 rounded bg-current"></span>

        <span class="h-0.5 w-5 rounded bg-current"></span>

        <span class="h-0.5 w-5 rounded bg-current"></span>

    </span>

</button>

<dialog
        id="mobile-navigation-drawer"
        bind:this={drawer}
        aria-labelledby="mobile-navigation-title"
        onclose={() => opened = false}
        class="mobile-navigation-drawer
           bg-surface-panel text-content-primary"
>

    <div class="flex min-h-full flex-col">

        <div
                class="flex items-center justify-between gap-3
                   border-b border-border-default p-4"
        >

            <h2
                    id="mobile-navigation-title"
                    class="font-semibold"
            >
                Navigation
            </h2>

            <button
                    type="button"
                    onclick={closeDrawer}
                    class="flex h-11 w-11 items-center
                       justify-center rounded-lg
                       border border-border-strong
                       text-xl text-content-primary
                       hover:bg-surface-hover"
                    aria-label="Close navigation menu"
            >

                <span aria-hidden="true">×</span>

            </button>

        </div>

        <Sidebar
                {activeSection}
                onNavigate={navigate}
                drawer={true}
        />

    </div>

</dialog>

<style>

    .mobile-navigation-drawer {

        position: fixed;

        inset: 0 auto 0 0;

        width: min(19rem, calc(100vw - 2rem));

        height: 100vh;

        height: 100dvh;

        max-width: none;

        max-height: none;

        margin: 0;

        padding: 0;

        border: 0;

        border-right: 1px solid var(--color-border-default);

        overflow-y: auto;

        overscroll-behavior: contain;
    }

    .mobile-navigation-drawer::backdrop {

        background: rgba(0, 0, 0, 0.65);
    }

    :global(body:has(dialog.mobile-navigation-drawer[open])) {

        overflow: hidden;
    }

</style>