import {defineConfig} from 'vite';
import jahiaFederationPlugin from '@jahia/vite-federation-plugin';
import sbom from 'rollup-plugin-sbom';

// Vitest reads this file too. The federation plugin rewrites the shared imports for the
// app-shell runtime, so the unit tests run without it.
const isVitest = Boolean(process.env.VITEST);

export default defineConfig({
    build: {
        outDir: 'src/main/resources/javascript/apps',
        emptyOutDir: true
    },
    plugins: isVitest ? [] : [
        jahiaFederationPlugin({
            exposes: {
                './init': './src/javascript/init.js'
            }
        }),
        sbom({
            specVersion: '1.6',
            rootComponentType: 'library',
            outDir: 'bom'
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
