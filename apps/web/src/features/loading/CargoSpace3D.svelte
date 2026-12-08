<script lang="ts">
    import { onMount } from 'svelte'
    import * as THREE from 'three'
    import { OrbitControls } from 'three/addons/controls/OrbitControls.js'
    import type { CargoPlacement3D } from '../../lib/models/cargoPlacement'

    type Props = {
        lengthMm: number
        widthMm: number
        heightMm: number
        placements?: CargoPlacement3D[]
    }

    let {
        lengthMm,
        widthMm,
        heightMm,
        placements = []
    }: Props = $props()

    let container: HTMLDivElement

    let renderingUnavailable = $state(false)

    onMount(() => {
        // Convert CHARRON millimeters to Three.js meters.
        const length = lengthMm / 1000
        const width = widthMm / 1000
        const height = heightMm / 1000

        // Initialize renderer before allocating scene resources.
        let renderer: THREE.WebGLRenderer

        try {
            renderer = new THREE.WebGLRenderer({
                antialias: true
            })
        } catch (error) {
            console.warn(
                'CHARRON: WebGL initialization failed.',
                error
            )

            renderingUnavailable = true
            return
        }

        const scene = new THREE.Scene()
        scene.background = new THREE.Color('#101827')

        // Camera
        const camera = new THREE.PerspectiveCamera(
            45,
            1,
            0.1,
            1000
        )

        const center = new THREE.Vector3(
            length / 2,
            height / 2,
            width / 2
        )

        const viewingDirection = new THREE.Vector3(
            1,
            0.7,
            1
        ).normalize()

        function frameCargoSpace(): void {
            const aspect = Math.max(camera.aspect, 0.1)

            const verticalFov =
                THREE.MathUtils.degToRad(camera.fov)

            const horizontalFov = 2 * Math.atan(
                Math.tan(verticalFov / 2) * aspect
            )

            const radius = Math.sqrt(
                length * length +
                width * width +
                height * height
            ) / 2

            const limitingFov = Math.min(
                verticalFov,
                horizontalFov
            )

            const distance =
                (radius / Math.sin(limitingFov / 2)) * 1.1

            camera.position.copy(
                center.clone().addScaledVector(
                    viewingDirection,
                    distance
                )
            )

            camera.lookAt(center)
        }

        // Renderer configuration
        renderer.setPixelRatio(
            Math.min(window.devicePixelRatio, 2)
        )

        renderer.domElement.style.display = 'block'
        renderer.domElement.style.width = '100%'
        renderer.domElement.style.height = '100%'

        container.appendChild(renderer.domElement)

        // Orbit controls
        const controls = new OrbitControls(
            camera,
            renderer.domElement
        )

        controls.enableDamping = true
        controls.dampingFactor = 0.08
        controls.target.copy(center)
        controls.update()

        // Trailer floor
        const floorGeometry = new THREE.BoxGeometry(
            length,
            0.04,
            width
        )

        const floorMaterial = new THREE.MeshStandardMaterial({
            color: '#334155',
            roughness: 0.85
        })

        const floor = new THREE.Mesh(
            floorGeometry,
            floorMaterial
        )

        floor.position.set(
            length / 2,
            -0.02,
            width / 2
        )

        scene.add(floor)

        // Trailer cargo-space outline
        const spaceGeometry = new THREE.BoxGeometry(
            length,
            height,
            width
        )

        const edges = new THREE.EdgesGeometry(spaceGeometry)

        const outlineMaterial = new THREE.LineBasicMaterial({
            color: '#38bdf8'
        })

        const outline = new THREE.LineSegments(
            edges,
            outlineMaterial
        )

        outline.position.set(
            length / 2,
            height / 2,
            width / 2
        )

        scene.add(outline)

        // Cargo units
        const cargoMeshes: THREE.Mesh[] = []

        for (const placement of placements) {
            const rotated =
                placement.orientation === 'ROTATED_90'

            const cargoLength = (
                rotated
                    ? placement.widthMm
                    : placement.lengthMm
            ) / 1000

            const cargoWidth = (
                rotated
                    ? placement.lengthMm
                    : placement.widthMm
            ) / 1000

            const cargoHeight = placement.heightMm / 1000

            const geometry = new THREE.BoxGeometry(
                cargoLength,
                cargoHeight,
                cargoWidth
            )

            const material = new THREE.MeshStandardMaterial({
                color: '#10b981',
                roughness: 0.7
            })

            const mesh = new THREE.Mesh(
                geometry,
                material
            )

            // CHARRON coordinates:
            // X -> Three.js X (length)
            // Y -> Three.js Z (width)
            // Z -> Three.js Y (height)
            mesh.position.set(
                placement.xMm / 1000 + cargoLength / 2,
                placement.zMm / 1000 + cargoHeight / 2,
                placement.yMm / 1000 + cargoWidth / 2
            )

            const boxEdges =
                new THREE.EdgesGeometry(geometry)

            const edgeMaterial =
                new THREE.LineBasicMaterial({
                    color: '#064e3b'
                })

            const boxOutline = new THREE.LineSegments(
                boxEdges,
                edgeMaterial
            )

            mesh.add(boxOutline)

            scene.add(mesh)
            cargoMeshes.push(mesh)
        }

        // Lighting
        const ambientLight = new THREE.AmbientLight(
            '#ffffff',
            1.5
        )

        scene.add(ambientLight)

        const directionalLight =
            new THREE.DirectionalLight(
                '#ffffff',
                2
            )

        directionalLight.position.set(5, 10, 7)
        scene.add(directionalLight)

        let animationId = 0
        let disposed = false
        let renderingFailed = false

        // Stop rendering when the WebGL context is lost
        // or rendering otherwise becomes unavailable.
        function handleRenderingFailure(): void {
            if (disposed || renderingFailed) return

            renderingFailed = true

            cancelAnimationFrame(animationId)

            renderer.domElement.style.display = 'none'

            renderingUnavailable = true
        }

        function handleContextLost(event: Event): void {
            event.preventDefault()

            console.warn(
                'CHARRON: WebGL context lost.'
            )

            handleRenderingFailure()
        }

        renderer.domElement.addEventListener(
            'webglcontextlost',
            handleContextLost
        )

        // Responsive sizing
        function resize(): void {
            if (disposed || renderingFailed) return

            const w = container.clientWidth
            const h = container.clientHeight

            if (w === 0 || h === 0) return

            camera.aspect = w / h
            camera.updateProjectionMatrix()

            renderer.setSize(w, h, false)

            frameCargoSpace()
            controls.update()
        }

        const resizeObserver = new ResizeObserver(resize)

        resizeObserver.observe(container)

        resize()

        // Animation
        function animate(): void {
            if (disposed || renderingFailed) return

            try {
                controls.update()
                renderer.render(scene, camera)
            } catch (error) {
                console.warn(
                    'CHARRON: WebGL rendering failed.',
                    error
                )

                handleRenderingFailure()
                return
            }

            if (!disposed && !renderingFailed) {
                animationId =
                    requestAnimationFrame(animate)
            }
        }

        animate()

        // Cleanup when Svelte unmounts this component.
        return () => {
            disposed = true

            cancelAnimationFrame(animationId)

            resizeObserver.disconnect()

            renderer.domElement.removeEventListener(
                'webglcontextlost',
                handleContextLost
            )

            controls.dispose()

            for (const mesh of cargoMeshes) {
                scene.remove(mesh)

                for (const child of mesh.children) {
                    if (child instanceof THREE.LineSegments) {
                        child.geometry.dispose()

                        const material =
                            child.material as THREE.Material

                        material.dispose()
                    }
                }

                mesh.geometry.dispose()

                const material =
                    mesh.material as THREE.Material

                material.dispose()
            }

            floorGeometry.dispose()
            floorMaterial.dispose()

            spaceGeometry.dispose()
            edges.dispose()
            outlineMaterial.dispose()

            renderer.dispose()
            renderer.domElement.remove()
        }
    })
</script>

<div class="cargo-viewer" bind:this={container}>

    {#if renderingUnavailable}

        <div class="viewer-fallback" role="status">

            <h3>
                3D Visualization Unavailable
            </h3>

            <p>
                Your browser or graphics configuration
                does not currently support the required
                WebGL rendering.
            </p>

            <div class="fallback-summary">

                <div>
                    <span>Cargo Space Length</span>
                    <strong>{lengthMm} mm</strong>
                </div>

                <div>
                    <span>Cargo Space Width</span>
                    <strong>{widthMm} mm</strong>
                </div>

                <div>
                    <span>Cargo Space Height</span>
                    <strong>{heightMm} mm</strong>
                </div>

                <div>
                    <span>Placed Cargo Units</span>
                    <strong>{placements.length}</strong>
                </div>

            </div>

            <p class="fallback-note">
                This visualization issue does not modify
                the loading arrangement or cargo data.
                You may continue using the other loading
                workspace controls.
            </p>

            <p class="fallback-note">
                Check your browser graphics settings
                and reload the page to retry.
            </p>

        </div>

    {/if}

</div>

<style>
    .cargo-viewer {
        width: 100%;
        height: 500px;
        min-height: 350px;
        overflow: hidden;
        border-radius: 12px;
        background: #101827;
    }

    .viewer-fallback {
        display: flex;
        flex-direction: column;
        align-items: center;
        justify-content: center;
        gap: 16px;
        width: 100%;
        height: 100%;
        box-sizing: border-box;
        padding: 24px;
        overflow-y: auto;
        text-align: center;
        color: #cbd5e1;
    }

    .viewer-fallback h3 {
        color: #fbbf24;
        font-size: 18px;
        font-weight: 600;
    }

    .viewer-fallback p {
        max-width: 500px;
        font-size: 14px;
        line-height: 1.5;
    }

    .fallback-summary {
        display: grid;
        grid-template-columns: repeat(2, minmax(0, 1fr));
        gap: 12px;
        width: 100%;
        max-width: 440px;
    }

    .fallback-summary div {
        display: flex;
        flex-direction: column;
        gap: 4px;
        padding: 12px;
        border: 1px solid #334155;
        border-radius: 8px;
        background: #1e293b;
    }

    .fallback-summary span {
        color: #94a3b8;
        font-size: 12px;
    }

    .fallback-summary strong {
        color: #f1f5f9;
        font-size: 16px;
    }

    .viewer-fallback .fallback-note {
        color: #94a3b8;
        font-size: 12px;
    }
</style>