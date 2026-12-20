import {
    access,
    copyFile,
    cp,
    mkdir,
    readFile,
    writeFile
} from 'node:fs/promises'

import { join } from 'node:path'

import { fileURLToPath } from 'node:url'

// ============================================================
// Resolve frontend project directories
// ============================================================

const root = fileURLToPath(
    new URL('../', import.meta.url)
)

const modules = join(root, 'node_modules')

const output = join(
    root,
    'public',
    'document-engines'
)

const pdfPackage = join(
    modules,
    'pdfjs-dist'
)

const ocrPackage = join(
    modules,
    'tesseract.js'
)

const corePackage = join(
    modules,
    'tesseract.js-core'
)

const languagePackage = join(
    modules,
    '@tesseract.js-data',
    'eng'
)

// ============================================================
// Package identities
// ============================================================

async function packageVersion(directory) {

    const metadata = JSON.parse(
        await readFile(
            join(directory, 'package.json'),
            'utf8'
        )
    )

    const version = metadata.version

    if (
        typeof version !== 'string' ||
        !/^[0-9]+\.[0-9]+\.[0-9]+$/.test(version)
    ) {

        throw new Error(
            'Invalid document engine package version'
        )
    }

    return version
}

const pdfVersion = await packageVersion(pdfPackage)

const ocrVersion = await packageVersion(ocrPackage)

const coreVersion = await packageVersion(corePackage)

const languageVersion = await packageVersion(languagePackage)

const pdfDirectory = `pdf-${pdfVersion}`

const ocrDirectory =
    `ocr-${ocrVersion}-core-${coreVersion}-eng-${languageVersion}`

const pdfOutput = join(output, pdfDirectory)

const ocrOutput = join(output, ocrDirectory)

// ============================================================
// File provisioning helpers
// ============================================================

async function provisionFile(source, destination) {

    await access(source)

    await copyFile(
        source,
        destination
    )
}

async function provisionDirectory(source, destination) {

    await access(source)

    await cp(source, destination, {
        recursive: true,
        force: true
    })
}

async function provisionNotices(source, destination) {

    await mkdir(destination, {
        recursive: true
    })

    for (const filename of [
        'LICENSE',
        'LICENSE.txt',
        'NOTICE',
        'NOTICE.txt',
        'README.md'
    ]) {

        const from = join(source, filename)

        try {

            await access(from)

        } catch (error) {

            if (error.code === 'ENOENT') {
                continue
            }

            throw error
        }

        await copyFile(
            from,
            join(destination, filename)
        )
    }
}

// ============================================================
// PDF processing assets
// ============================================================

await mkdir(pdfOutput, {
    recursive: true
})

await provisionFile(

    join(
        pdfPackage,
        'build',
        'pdf.worker.min.mjs'
    ),

    join(
        pdfOutput,
        'pdf.worker.min.mjs'
    )
)

for (const directory of [
    'cmaps',
    'standard_fonts',
    'wasm'
]) {

    await provisionDirectory(

        join(pdfPackage, directory),

        join(pdfOutput, directory)
    )
}

await provisionNotices(
    pdfPackage,
    join(pdfOutput, 'licenses')
)

// ============================================================
// OCR worker and recognition cores
// ============================================================

const coreOutput = join(ocrOutput, 'core')

const languageOutput = join(ocrOutput, 'lang')

await mkdir(coreOutput, {
    recursive: true
})

await mkdir(languageOutput, {
    recursive: true
})

await provisionFile(

    join(
        ocrPackage,
        'dist',
        'worker.min.js'
    ),

    join(
        ocrOutput,
        'worker.min.js'
    )
)

// Distribute only LSTM recognition implementations.
//
// Tesseract selects the supported implementation at runtime.
// Standalone WASM files are retained alongside the generated
// JavaScript bundles for compatibility.

for (const variant of [
    'tesseract-core-lstm',
    'tesseract-core-simd-lstm',
    'tesseract-core-relaxedsimd-lstm'
]) {

    for (const extension of [
        '.wasm.js',
        '.wasm'
    ]) {

        const filename = variant + extension

        await provisionFile(

            join(corePackage, filename),

            join(coreOutput, filename)
        )
    }
}

// ============================================================
// Compact English recognition model
// ============================================================

await provisionFile(

    join(
        languagePackage,
        '4.0.0_best_int',
        'eng.traineddata.gz'
    ),

    join(
        languageOutput,
        'eng.traineddata.gz'
    )
)

// ============================================================
// Redistribution notices
// ============================================================

await provisionNotices(
    ocrPackage,
    join(ocrOutput, 'licenses', 'tesseract')
)

await provisionNotices(
    corePackage,
    join(ocrOutput, 'licenses', 'core')
)

await provisionNotices(
    languagePackage,
    join(ocrOutput, 'licenses', 'english')
)

await provisionFile(

    join(
        ocrPackage,
        'dist',
        'worker.min.js.LICENSE.txt'
    ),

    join(
        ocrOutput,
        'licenses',
        'tesseract',
        'worker.min.js.LICENSE.txt'
    )
)

// ============================================================
// Publish asset manifest only after provisioning succeeds
// ============================================================

const manifest = {

    schemaVersion: 1,

    pdf: {
        version: pdfVersion,
        directory: pdfDirectory
    },

    ocr: {
        version: ocrVersion,
        coreVersion,
        languageVersion,
        directory: ocrDirectory
    }
}

await writeFile(

    join(output, 'manifest.json'),

    JSON.stringify(manifest, null, 2) + '\n',

    'utf8'
)

console.log('')
console.log('CHARRON document processing assets prepared.')
console.log(`PDF.js: ${pdfVersion}`)
console.log(`Tesseract.js: ${ocrVersion}`)
console.log(`Recognition core: ${coreVersion}`)
console.log(`English recognition data: ${languageVersion}`)
console.log(`Output directory: ${output}`)