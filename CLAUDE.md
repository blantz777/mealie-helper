# mealie-helper

See `README.md` for what the app does and "Build, run, deploy" there for the build and test
commands.

## Mutation testing

`./gradlew pitest` (never part of `check`; build-logic's convention, `*LiveTest` excluded) writes
`build/reports/pitest/`. Score on 2026-12-03: 98.0% (349 mutants, 342 detected, 7 survived; was
83% before). The 7 survivors are equivalent mutants: the `instanceof` guards in
`MealieService.existingNames`/`fetchRecipeId`/`saveRecipe` whose failures the surrounding
`catch` turns into the same result, `existingNames` returning an empty set either way, and
`RecipeAnthropicService.extractJson` boundaries that can't be hit (`'\n'`, `` '`' ``, `{` and `}`
never share an index). Prefer plain unit tests with WireMock or fake `yt-dlp`/`ffmpeg` scripts:
PIT doesn't credit kills from tests that run a real Tomcat.

## Licence headers

Every new file carries the licence notice (cluster-build#55; the rule is in `~/git/ai/CLAUDE.md`,
"Licence headers on every new file"). Java: Spotless adds it on compile. Shell, Python, JavaScript
and TypeScript: add `# SPDX-License-Identifier: GPL-3.0-or-later` and
`# Copyright (C) 2026 Brian Lantz` (`//` in JS/TS) after any `#!` line, or run
`python3 ../cluster-build/ops/lint/licence_headers.py apply .`. CI's lint fails a push without them.
