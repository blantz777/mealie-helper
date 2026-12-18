// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Brian Lantz

import { defineConfig } from 'vite';

// Built by Gradle (npmBuild) into build/frontend/static, which the Spring Boot jar serves at "/".
export default defineConfig({
  base: '/',
  server: {
    port: 5174,
    host: true,
    // Dev: the recipe API on the mealie-helper service (8084).
    proxy: { '/api': 'http://localhost:8084' },
  },
  build: {
    outDir: '../build/frontend/static',
    emptyOutDir: true,
  },
  // Unit tests (npm test, run by Gradle's npmTest in ./gradlew check) with a 95% coverage gate,
  // matching the JaCoCo gate on the Java side.
  test: {
    environment: 'jsdom',
    setupFiles: ['./test/setup.js'],
    include: ['test/**/*.test.js'],
    restoreMocks: true,
    coverage: {
      provider: 'v8',
      include: ['src/**/*.js'],
      exclude: ['src/main.js'],
      reporter: ['text', 'html'],
      thresholds: { lines: 95, branches: 95 },
    },
  },
});
