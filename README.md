# mealie-helper — Recipe Helper for Mealie

A small Spring Boot service (port `cluster.mealie-helper.port`, 8084) with a phone-first page for
getting recipes into the self-hosted [Mealie](https://mealie.io) cookbook on the Synology
(`mealie.base-url`): from a cooking video (link or file), from a recipe website, or from a
description. It used to live inside Ai-router (`net.blantz.airouter.mealie`, served at
`/mealie`); it moved out in 2026-11 the same way Spock did. The router now only redirects its old
`/mealie` address here.

<img src="docs/start.jpg" width="300" alt="Recipe Helper on a phone: a recipe from a video, a website or a description"> <img src="docs/review.jpg" width="300" alt="Reviewing a recipe before it is saved: name, description, servings, times and ingredients, all editable">

```
Browser → GET  /                     → the Recipe Helper page (frontend/, built into the jar)
Browser → GET  /api/config           → ConfigController  {mealieUrl} for the "Open in Mealie" link
Browser → POST /api/**               → RecipeController
                                         ├─ RecipeAnthropicService → router /v1/messages ("brainiac")
                                         ├─ VideoFrameService      → ffmpeg + router /v1/chat/completions ("vision")
                                         ├─ WhisperService         → Whisper ASR (cluster.whisper.url)
                                         ├─ VideoDownloadService   → yt-dlp
                                         ├─ ImageService           → image Ollama /api/generate (cluster.ollama.image.url)
                                         └─ MealieService          → Mealie REST API
```

The browser only talks to this service; all router, Whisper, Ollama and Mealie calls are made by
the backend, so the router needs no CORS entry for it.

## Build, run, deploy

```bash
cd ~/git/ai/cluster-build && ./check-all.sh mealie-helper   # Spotless, PMD, tests, 95% JaCoCo + Vitest gates
./gradlew :mealie-helper:bootJar                         # jar with the page in it (Gradle downloads a pinned Node)
~/git/ai/mealie-helper/run.sh                               # foreground; logs in ./logs/mealie-helper.log
```

It depends on `net.blantz:cloud-chat` (`~/git/ai/cloud-chat`), so build it through `cluster-build`
(built on its own, it resolves the cloud-chat snapshot from the Forgejo Maven registry, with
`forgejoMavenUser`/`forgejoMavenToken` in `~/.gradle/gradle.properties`; `-PskipFrontend` builds
without node).

A container on `mini2` since 2026-12-18 (cluster-build#56), with yt-dlp and ffmpeg from the
`ai/java-ytdlp` image (`containerBaseImage` in `build.gradle`): `cluster-build/ops/container-deploy.sh
mealie-helper` checks, starts the image and smoke-tests it; its stack is
`cluster-build/ops/containers/mini2/mealie-helper/compose.yml` (`TMPDIR` is `/data/tmp`, because
yt-dlp can't run from Docker's `/tmp`). It used to run on defiant under launchd; that service, its
`deploy.sh`, `restart.sh` and `deploy/` plist are gone. Health: `http://10.0.1.253:8084/actuator/health`.

Frontend dev: `cd frontend && npm run dev` (Vite on 5174, proxies `/api` to `localhost:8084`);
`npm test` runs Vitest with a 95% line + branch gate (Gradle's `npmTest`, part of `check`).

## Configuration (`src/main/resources/application.properties`)

Hosts come from `~/ai-env/cluster/cluster.properties` (canonical copy
`~/git/ai/cluster-build/config/cluster.properties`), imported over the built-in defaults:
`cluster.router.url`, `cluster.whisper.url`, `cluster.ollama.image.url`, `cluster.model.image`,
`cluster.mealie-helper.port`.

| Key | Use |
|---|---|
| `mealie.base-url`, `mealie.token` | Mealie instance and its long-lived API token (User menu → Manage Your Profile → API Tokens) |
| `mealie.anthropic-*` | recipe writing: `${cluster.router.url}/v1/messages`, model `brainiac`, 2000 tokens, 300 s |
| `mealie.whisper-base-url` | Whisper ASR webservice |
| `mealie.yt-dlp-path`, `mealie.ffmpeg-path` | absolute paths (`/opt/homebrew/bin/...`): the launchd PATH has no Homebrew |
| `mealie.vision-*`, `mealie.max-frames`, `mealie.frames-per-batch` | on-screen text: `${cluster.router.url}/v1/chat/completions`, model `vision`, ≤ 60 frames in batches of 10 |
| `mealie.image-*` | pictures: the image Ollama, `${cluster.model.image}`, 300 s, size 0 = model default |

### Pictures

`ImageService` calls the image-only Ollama's `/api/generate` directly and uploads the PNG to the
saved recipe. Before the move it called the router's in-process `GenerateImageTool` and read the
file back from the router's `/tmp/ai-router-images`. Going through the router's MCP
`generate_image` tool instead would have tied this service to the MCP envelope, the tool's text
result format ("URL: ...") and a second fetch from `/images`, all for a prompt that already spells
out its style — the router's prompt enhancement (and its duplicate-request dedup) no longer
applies to recipe pictures.

## Video imports

The **From a video** tab takes a link or a file. Links are downloaded with
[`yt-dlp`](https://github.com/yt-dlp/yt-dlp) (`brew install yt-dlp ffmpeg`; keep it current with
`brew upgrade yt-dlp`), as video capped at 720p. Each video goes through three sources, all fed to
the recipe prompt:

1. **Speech** — Whisper with `vad_filter=true`; without it, music-only reels produce hallucinated
   lyrics.
2. **On-screen text** — `VideoFrameService` samples frames with ffmpeg (one per second, fewer for
   long videos) and sends them in batches to the router's `vision` alias. One call with ~40 frames
   garbled text in testing; batches of ~10 read everything. Best-effort: a failure here doesn't
   stop the import.
3. **Caption** (links only) — the post text, which often lists the recipe. The post title is only a
   naming hint. The link is saved as the recipe's `orgURL`.

Video imports run as background jobs (`RecipeJobService`): `/api/transcribe` and
`/api/transcribe-url` return `202 {jobId}`, the page polls `GET /api/jobs/{id}` every 3 s
(`running` → `done` with `recipe`, or `error`), and finished jobs are kept for an hour. A running
job and an unsaved draft are kept in `localStorage`, so locking the phone or reloading carries on.
Only public posts work (private Facebook posts fail with yt-dlp's login error).

## API

| Method | Path | Description |
|---|---|---|
| `GET` | `/api/config` | `{mealieUrl}` |
| `POST` | `/api/generate` | `{prompt}` → recipe JSON for review |
| `POST` | `/api/import-url` | `{url}` → Mealie scrapes and saves it → `{slug}` |
| `POST` | `/api/transcribe` | multipart `file` → `202 {jobId}` |
| `POST` | `/api/transcribe-url` | `{url}` → `202 {jobId}` |
| `GET` | `/api/jobs/{id}` | `running` / `done` + `recipe` / `error` + `detail`; 404 when unknown |
| `POST` | `/api/save` | recipe JSON → `{slug, name}` |
| `POST` | `/api/image` | `{slug, name?, description?}` → draws and uploads a picture |

Saving never replaces an existing recipe: a taken name is saved as "Name (2)", "Name (3)", …, and
the response carries the name used. It creates a temp-named stub and then `PATCH`es it, because
Mealie's slug check conflicts with the stub itself when the stub already has the real name (see
`MealieService.saveRecipe`). Every failure returns `{error: <plain sentence>, detail: <technical
message>}` (`FriendlyErrors`); the page shows `error` and keeps `detail` behind "Details".

## Frontend

`frontend/` is the plain-JS page that was served from the router's
`static/mealie/index.html`, split into `index.html`, `src/styles.css` and `src/app.js` (event
listeners instead of inline handlers, API paths `/api/*`, the Mealie link from `/api/config`).
The React source that sat in the router's `src/main/frontend/mealie` was an older version without
the video, review-form or resume features and was not what the router served; it was not carried
over.

## Licence

This project is licensed under the GNU General Public License, version 3 or later (GPL-3.0-or-later). See [LICENSE](LICENSE).
