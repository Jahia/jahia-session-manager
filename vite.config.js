import {defineConfig} from 'vite';
import jahiaFederationPlugin from '@jahia/vite-federation-plugin';
import sbom from 'rollup-plugin-sbom';

// Vitest reads this file too. The federation plugin rewrites the shared imports for the
// app-shell runtime, so the unit tests run without it.
const isVitest = Boolean(process.env.VITEST);

export default defineConfig({
    build: {
        outDir: 'src/main/resources/javascript/apps',
        // The federation plugin writes source maps and build manifests to this folder. The Maven
        // build keeps them out of the jar, and its verify phase checks the jar.
        emptyOutDir: true
    },
    plugins: isVitest ? [] : [
        jahiaFederationPlugin({
            exposes: {
                './init': './src/javascript/init.js'
            }
        }),
        sbom({
            specVersion: '1.4',
            rootComponentType: 'library',
            // The Maven build copies this file to target/ for the SBOM job, and keeps it out of the jar.
            outDir: 'bom',
            includeWellKnown: false
        })
    ],
    test: {
        environment: 'jsdom',
        globals: true,
        setupFiles: ['./vitest.setup.js'],
        include: ['src/javascript/**/*.test.{js,jsx}'],
        coverage: {
            // lcov is the format that SonarQube reads.
            reporter: ['text-summary', 'lcov'],
            include: ['src/javascript/SessionManager/**/*.{js,jsx}'],
            exclude: ['**/*.test.{js,jsx}', '**/register.jsx']
        }
    }
});
