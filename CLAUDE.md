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
