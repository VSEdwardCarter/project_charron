import type { Worker } from 'tesseract.js'

// ============================================================
// Document processing limits
// ============================================================

export const DOCUMENT_LIMITS = {

    maximumFileBytes: 15 * 1024 * 1024,

    maximumPdfPages: 10,

    maximumDecodedImagePixels: 24_000_000,

    maximumRenderPixels: 12_000_000,

    maximumRenderDimension: 4096,

    maximumExtractedCharacters: 100_000

} as const

// ============================================================
// Extraction contracts
// ============================================================

export type DocumentFormat =
    | 'PDF'
    | 'PNG'
    | 'JPEG'

export type DocumentExtractionMethod =
    | 'EMBEDDED_TEXT'
    | 'OCR'

export type PdfExtractionMode =
    | 'AUTO'
    | 'OCR_ALL_PAGES'

export interface ExtractedDocumentPage {

    pageNumber: number

    method: DocumentExtractionMethod

    text: string

    ocrConfidence: number | null
}

export interface ExtractedDocument {

    format: DocumentFormat

    pages: ExtractedDocumentPage[]
}

export interface DocumentExtractionProgress {

    stage:
        | 'VALIDATING'
        | 'OPENING_PDF'
        | 'READING_TEXT'
        | 'RENDERING_PAGE'
        | 'INITIALIZING_OCR'
        | 'RECOGNIZING'

    pageNumber?: number

    totalPages?: number

    fraction?: number
}

export interface DocumentExtractionOptions {

    signal: AbortSignal

    pdfMode?: PdfExtractionMode

    onProgress?: (
        progress: DocumentExtractionProgress
    ) => void
}

interface DocumentAssetManifest {

    schemaVersion: 1

    pdf: {
        version: string
        directory: string
    }

    ocr: {
        version: string
        coreVersion: string
        languageVersion: string
        directory: string
    }
}

interface DocumentAssetLocations {

    pdf: URL

    ocr: URL
}

// ============================================================
// Cancellation
// ============================================================

function checkCancelled(signal: AbortSignal): void {

    if (signal.aborted) {

        throw new DOMException(
            'Document extraction cancelled.',
            'AbortError'
        )
    }
}

function abortable<T>(

    operation: Promise<T>,

    signal: AbortSignal

): Promise<T> {

    return new Promise((resolve, reject) => {

        const abort = () => {

            signal.removeEventListener('abort', abort)

            reject(
                new DOMException(
                    'Document extraction cancelled.',
                    'AbortError'
                )
            )
        }

        signal.addEventListener(
            'abort',
            abort,
            { once: true }
        )

        operation.then(

            value => {

                signal.removeEventListener('abort', abort)

                resolve(value)
            },

            failure => {

                signal.removeEventListener('abort', abort)

                reject(failure)
            }
        )

        if (signal.aborted) {
            abort()
        }
    })
}

// ============================================================
// Document validation
// ============================================================

async function identifyDocument(

    file: File,

    signal: AbortSignal

): Promise<DocumentFormat> {

    checkCancelled(signal)

    if (
        file.size === 0 ||
        file.size > DOCUMENT_LIMITS.maximumFileBytes
    ) {

        throw new Error(
            'Select a nonempty document no larger than 15 MB.'
        )
    }

    const header = new Uint8Array(

        await file.slice(0, 1024).arrayBuffer()
    )

    checkCancelled(signal)

    const pngSignature = [
        137, 80, 78, 71, 13, 10, 26, 10
    ]

    if (
        header.length >= pngSignature.length &&
        pngSignature.every(
            (value, index) => header[index] === value
        )
    ) {

        // PNG declares its dimensions in the IHDR chunk.

        if (header.length < 24) {
            throw new Error('Invalid PNG document.')
        }

        const view = new DataView(
            header.buffer,
            header.byteOffset,
            header.byteLength
        )

        validateImageDimensions(

            view.getUint32(16),

            view.getUint32(20)
        )

        return 'PNG'
    }

    if (
        header.length >= 3 &&
        header[0] === 0xff &&
        header[1] === 0xd8 &&
        header[2] === 0xff
    ) {

        return 'JPEG'
    }

    const prefix = new TextDecoder().decode(header)

    if (prefix.includes('%PDF-')) {

        return 'PDF'
    }

    throw new Error(
        'Unsupported document. Select a PDF, PNG or JPEG file.'
    )
}

function validateImageDimensions(

    width: number,

    height: number

): void {

    if (
        !Number.isFinite(width) ||
        !Number.isFinite(height) ||
        width <= 0 ||
        height <= 0 ||
        width * height >
        DOCUMENT_LIMITS.maximumDecodedImagePixels
    ) {

        throw new Error(
            'Document image exceeds the supported dimensions.'
        )
    }
}

// ============================================================
// Locally hosted processing assets
// ============================================================

async function resolveAssets(

    signal: AbortSignal

): Promise<DocumentAssetLocations> {

    const base = new URL(

        import.meta.env.BASE_URL,

        document.baseURI
    )

    const root = new URL(
        'document-engines/',
        base
    )

    if (root.origin !== window.location.origin) {

        throw new Error(
            'Document engines must be hosted locally.'
        )
    }

    const response = await fetch(

        new URL('manifest.json', root),

        {
            signal,

            cache: 'no-store',

            credentials: 'same-origin',

            redirect: 'error'
        }
    )

    if (!response.ok) {

        throw new Error(
            'Document processing assets are unavailable.'
        )
    }

    const manifest =
        await response.json() as DocumentAssetManifest

    const versionPattern = /^\d+\.\d+\.\d+$/

    if (
        manifest.schemaVersion !== 1 ||

        !versionPattern.test(manifest.pdf?.version ?? '') ||

        !versionPattern.test(manifest.ocr?.version ?? '') ||

        !versionPattern.test(manifest.ocr?.coreVersion ?? '') ||

        !versionPattern.test(manifest.ocr?.languageVersion ?? '') ||

        manifest.pdf.directory !==
        `pdf-${manifest.pdf.version}` ||

        manifest.ocr.directory !==
        `ocr-${manifest.ocr.version}` +
        `-core-${manifest.ocr.coreVersion}` +
        `-eng-${manifest.ocr.languageVersion}`
    ) {

        throw new Error(
            'Invalid document processing asset configuration.'
        )
    }

    return {

        pdf: new URL(
            `${manifest.pdf.directory}/`,
            root
        ),

        ocr: new URL(
            `${manifest.ocr.directory}/`,
            root
        )
    }
}

// ============================================================
// Rendering limits
// ============================================================

function boundedScale(

    width: number,

    height: number,

    preferredScale: number

): number {

    if (
        !Number.isFinite(width) ||
        !Number.isFinite(height) ||
        width <= 0 ||
        height <= 0
    ) {

        throw new Error(
            'Invalid document page dimensions.'
        )
    }

    return Math.min(

        preferredScale,

        DOCUMENT_LIMITS.maximumRenderDimension / width,

        DOCUMENT_LIMITS.maximumRenderDimension / height,

        Math.sqrt(
            DOCUMENT_LIMITS.maximumRenderPixels /
            (width * height)
        )
    )
}

function createCanvas(

    width: number,

    height: number

): HTMLCanvasElement {

    const canvas = document.createElement('canvas')

    canvas.width = Math.max(1, Math.floor(width))

    canvas.height = Math.max(1, Math.floor(height))

    return canvas
}

function releaseCanvas(

    canvas: HTMLCanvasElement

): void {

    canvas.width = 0

    canvas.height = 0
}

// ============================================================
// Embedded text handling
// ============================================================

function normalizeText(text: string): string {

    return text

        .replace(/\r\n?/g, '\n')

        .replace(/\u0000/g, '')

        .replace(/[ \t]+/g, ' ')

        .replace(/\n{3,}/g, '\n\n')

        .trim()
}

function containsUsefulEmbeddedText(

    text: string

): boolean {

    // An inexpensive fallback heuristic, not a guarantee
    // that every field on the page has been extracted.

    return (

        text.match(/[\p{L}\p{N}]/gu)?.length ?? 0

    ) >= 40
}

// ============================================================
// Public document extraction entry point
// ============================================================

export async function extractDocument(

    file: File,

    options: DocumentExtractionOptions

): Promise<ExtractedDocument> {

    const { signal, onProgress } = options

    const report = (
        progress: DocumentExtractionProgress
    ): void => {

        if (!signal.aborted) {
            onProgress?.(progress)
        }
    }

    report({ stage: 'VALIDATING' })

    const format = await identifyDocument(
        file,
        signal
    )

    const assets = await resolveAssets(signal)

    checkCancelled(signal)

    const pages: ExtractedDocumentPage[] = []

    let extractedCharacters = 0

    let worker: Worker | null = null

    // Create a worker only when the document requires OCR.

    async function recognize(

        canvas: HTMLCanvasElement,

        pageNumber: number,

        totalPages: number

    ): Promise<ExtractedDocumentPage> {

        checkCancelled(signal)

        if (!worker) {

            report({

                stage: 'INITIALIZING_OCR',

                pageNumber,

                totalPages
            })

            const { createWorker, OEM } =
                await import('tesseract.js')

            checkCancelled(signal)

            worker = await createWorker(

                'eng',

                OEM.LSTM_ONLY,

                {
                    workerPath: new URL(
                        'worker.min.js',
                        assets.ocr
                    ).href,

                    corePath: new URL(
                        'core/',
                        assets.ocr
                    ).href,

                    langPath: new URL(
                        'lang/',
                        assets.ocr
                    ).href,

                    legacyCore: false,

                    legacyLang: false,

                    workerBlobURL: false,

                    cacheMethod: 'none',

                    gzip: true
                }
            )

            checkCancelled(signal)
        }

        report({

            stage: 'RECOGNIZING',

            pageNumber,

            totalPages
        })

        const result = await abortable(

            worker.recognize(canvas),

            signal
        )

        checkCancelled(signal)

        const confidence = result.data.confidence

        return {

            pageNumber,

            method: 'OCR',

            text: result.data.text,

            ocrConfidence: Number.isFinite(confidence)
                ? confidence
                : null
        }
    }

    function addPage(page: ExtractedDocumentPage): void {

        checkCancelled(signal)

        const text = normalizeText(page.text)

        extractedCharacters += text.length

        if (
            extractedCharacters >
            DOCUMENT_LIMITS.maximumExtractedCharacters
        ) {

            throw new Error(
                'Document contains too much extracted text.'
            )
        }

        pages.push({
            ...page,
            text
        })
    }

    // ========================================================
    // PDF processing
    // ========================================================

    async function extractPdf(): Promise<void> {

        report({ stage: 'OPENING_PDF' })

        const pdfjs = await import('pdfjs-dist')

        checkCancelled(signal)

        const data = new Uint8Array(
            await file.arrayBuffer()
        )

        checkCancelled(signal)

        pdfjs.GlobalWorkerOptions.workerSrc =
            new URL(
                'pdf.worker.min.mjs',
                assets.pdf
            ).href

        const loading = pdfjs.getDocument({

            data,

            cMapUrl: new URL(
                'cmaps/',
                assets.pdf
            ).href,

            cMapPacked: true,

            standardFontDataUrl: new URL(
                'standard_fonts/',
                assets.pdf
            ).href,

            wasmUrl: new URL(
                'wasm/',
                assets.pdf
            ).href,

            enableXfa: false,

            maxImageSize:
            DOCUMENT_LIMITS.maximumDecodedImagePixels
        })

        let disposal: Promise<void> | null = null

        function disposePdf(): Promise<void> {

            disposal ??= loading.destroy()

            return disposal
        }

        const cancelPdf = () => {

            void disposePdf().catch(() => {
                // Cancellation must not expose document data.
            })
        }

        signal.addEventListener(
            'abort',
            cancelPdf,
            { once: true }
        )

        try {

            const pdf = await abortable(
                loading.promise,
                signal
            )

            if (
                pdf.numPages < 1 ||
                pdf.numPages > DOCUMENT_LIMITS.maximumPdfPages
            ) {

                throw new Error(
                    'PDF documents may contain at most 10 pages.'
                )
            }

            for (

                let index = 1;

                index <= pdf.numPages;

                index++

            ) {

                checkCancelled(signal)

                const page = await abortable(
                    pdf.getPage(index),
                    signal
                )

                try {

                    report({

                        stage: 'READING_TEXT',

                        pageNumber: index,

                        totalPages: pdf.numPages
                    })

                    const content = await abortable(
                        page.getTextContent(),
                        signal
                    )

                    let embedded = ''

                    let previousY: number | undefined

                    for (const item of content.items) {

                        if (!('str' in item)) {
                            continue
                        }

                        const y = item.transform[5]

                        if (
                            previousY !== undefined &&
                            Math.abs(y - previousY) > 3 &&
                            !embedded.endsWith('\n')
                        ) {

                            embedded += '\n'
                        }

                        embedded += item.str

                        embedded += item.hasEOL
                            ? '\n'
                            : ' '

                        previousY = y
                    }

                    embedded = normalizeText(embedded)

                    if (

                        options.pdfMode !== 'OCR_ALL_PAGES' &&

                        containsUsefulEmbeddedText(embedded)

                    ) {

                        addPage({

                            pageNumber: index,

                            method: 'EMBEDDED_TEXT',

                            text: embedded,

                            ocrConfidence: null
                        })

                        continue
                    }

                    report({

                        stage: 'RENDERING_PAGE',

                        pageNumber: index,

                        totalPages: pdf.numPages
                    })

                    const original =
                        page.getViewport({ scale: 1 })

                    const scale = boundedScale(

                        original.width,

                        original.height,

                        200 / 72
                    )

                    const viewport = page.getViewport({
                        scale
                    })

                    const canvas = createCanvas(

                        viewport.width,

                        viewport.height
                    )

                    try {

                        const request = page.render({

                            canvas,

                            viewport
                        })

                        const cancelRender = () => {
                            request.cancel()
                        }

                        signal.addEventListener(

                            'abort',

                            cancelRender,

                            { once: true }
                        )

                        try {

                            await request.promise

                        } finally {

                            signal.removeEventListener(
                                'abort',
                                cancelRender
                            )
                        }

                        addPage(

                            await recognize(

                                canvas,

                                index,

                                pdf.numPages
                            )
                        )

                    } finally {

                        releaseCanvas(canvas)
                    }

                } finally {

                    page.cleanup()
                }
            }

        } finally {

            signal.removeEventListener(
                'abort',
                cancelPdf
            )

            await disposePdf()
        }
    }

    // ========================================================
    // Standalone image processing
    // ========================================================

    async function extractImage(): Promise<void> {

        const image = await createImageBitmap(file)

        try {

            checkCancelled(signal)

            validateImageDimensions(

                image.width,

                image.height
            )

            const scale = boundedScale(

                image.width,

                image.height,

                1
            )

            const canvas = createCanvas(

                image.width * scale,

                image.height * scale
            )

            try {

                const context = canvas.getContext('2d')

                if (!context) {

                    throw new Error(
                        'Document image rendering is unavailable.'
                    )
                }

                context.fillStyle = '#ffffff'

                context.fillRect(
                    0,
                    0,
                    canvas.width,
                    canvas.height
                )

                context.drawImage(

                    image,

                    0,
                    0,

                    canvas.width,

                    canvas.height
                )

                addPage(
                    await recognize(canvas, 1, 1)
                )

            } finally {

                releaseCanvas(canvas)
            }

        } finally {

            image.close()
        }
    }

    // ========================================================
    // Controlled extraction lifecycle
    // ========================================================

    try {

        if (format === 'PDF') {

            await extractPdf()

        } else {

            await extractImage()
        }

        checkCancelled(signal)

        if (!pages.some(page => page.text.length > 0)) {

            throw new Error(
                'No readable text was found in the document.'
            )
        }

        return {
            format,
            pages
        }

    } catch (failure) {

        // Discard partial results after failure or cancellation.

        pages.length = 0

        checkCancelled(signal)

        throw failure

    } finally {

        // Release the OCR worker even after errors or cancellation.

        const activeWorker = worker as Worker | null

        worker = null

        if (activeWorker) {

            await activeWorker.terminate()
        }
    }
}