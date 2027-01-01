# mealie-helper — Recipe Helper for Mealie

![Recipe Helper: a video becomes a recipe and an entry in Mealie; also websites, PDFs and a description](docs/banner.svg)

A small Spring Boot service (port `cluster.mealie-helper.port`, 8084) with a phone-first page for
getting recipes into the self-hosted [Mealie](https://mealie.io) cookbook on the Synology
(`mealie.base-url`): from a cooking video (link or file), from a recipe website (a link, a PDF of
the page, or the page itself shared from Safari), or from a description. It used to live inside Ai-router (`net.blantz.airouter.mealie`, served at
`/mealie`); it moved out in 2026-11 the same way Spock did. The router now only redirects its old
`/mealie` address here.

<img src="docs/start.jpg" width="300" alt="Recipe Helper on a phone: a recipe from a video, a website or a description"> <img src="docs/review.jpg" width="300" alt="Reviewing a recipe before it is saved: name, description, servings, times and ingredients, all editable">

```
Browser → GET  /                     → the Recipe Helper page (frontend/, built into the jar)
Browser → GET  /api/config           → ConfigController  {mealieUrl} for the "Open in Mealie" link
Browser → POST /api/**               → RecipeController
                                         ├─ RecipeWriterService    → router's Ollama gateway /ollama/ultra128/api/chat (the brainiac model)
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
| `mealie.recipe-*` | recipe writing: the brainiac model itself through the router's Ollama gateway (`${cluster.ollama.ultra128.gateway-url}`, `${cluster.model.brainiac}`, its `num_ctx` and thinking level from the cluster file), 4096 tokens, 300 s |
| `mealie.whisper-base-url` | Whisper ASR webservice |
| `mealie.yt-dlp-path`, `mealie.ffmpeg-path` | absolute paths (`/opt/homebrew/bin/...`): the launchd PATH has no Homebrew |
| `mealie.vision-*`, `mealie.max-frames`, `mealie.frames-per-batch` | on-screen text: `${cluster.router.url}/v1/chat/completions`, model `vision`, ≤ 60 frames in batches of 10 |
| `mealie.image-*` | pictures: the image Ollama, `${cluster.model.image}`, 300 s, size 0 = model default |

### Recipe writing

`RecipeWriterService` asks the model directly (`OllamaChat`, `/ollama/<node>/api/chat` on the
router's gateway, so the call still waits in the node's line). Until 2026-12-29 it used the
router's `/v1/messages` with the `brainiac` alias. The router runs a keyword step before any model,
and a prompt with a verb such as "generate" or "make" and a word such as "photo", "picture" or
"image" anywhere in it is taken for a request to draw. The recipe prompt always has the verb, so
any page, caption or transcript that mentioned a photo came back as a painted picture
("The model's reply was not a recipe: ![...](.../images/generated_....png)"). `mealie.recipe-num-ctx`
must stay the value the router sends for that model, or Ollama loads the model anew.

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
`/api/transcribe-url` (and `/api/import-pdf`, and `/api/import-page` when it falls back to the
page's text) return `202 {jobId}`, the page polls `GET /api/jobs/{id}` every 3 s
(`running` → `done` with `recipe`, or `error`), and finished jobs are kept for an hour. A running
job and an unsaved draft are kept in `localStorage`, so locking the phone or reloading carries on.
Only public posts work (private Facebook posts fail with yt-dlp's login error).

## Pages behind a sign-in

Mealie fetches a link itself, so a recipe on a site that needs an account comes back as the
sign-in page. Two ways round it, both using what the reader's own browser already shows:

**Share shortcut** (`POST /api/import-page`). A Shortcut run from Safari's share sheet reads the
page inside the signed-in tab and posts its HTML here. `MealieService.importFromHtml` hands it to
Mealie's own scraper (`/api/recipes/create/html-or-json`, no fetch), which saves it like a link
import. Mealie's last-resort scraper saves any page with a title as a recipe whose ingredients
and steps are "Could not detect ..." stand-ins (so does a page whose embedded recipe data is
malformed); a result without real ingredients and real steps is deleted again. Next the helper
looks for the schema.org Recipe the page embeds (`RecipeText.embeddedRecipe`) and hands Mealie that
object alone with a plain `"@context": "https://schema.org"`: today.com declares its context as an
object (`{"@vocab": ...}`), which Mealie's scraper doesn't recognise although the data is complete.
A recipe Mealie saved either way also gets the notes the page shows under a heading such as
"Chef notes", "Recipe Notes" or "Tips" (`RecipeText.notes`), which sites keep outside their recipe
data. If both fail, a job writes the recipe from the page's text (`RecipeText.fromHtml`: body text without scripts, menus, headers,
footers and forms; a very long page is cut to the stretch around its "ingredients") for review. The reply's `open` is the address to show next: the saved recipe in
Mealie, or this page as `/?job=<id>`, which waits for the job and opens the review form.

**PDF** (`POST /api/import-pdf`, "Choose a PDF of the recipe" on the **From a website** tab).
Print the page to a PDF and choose the file; a job reads its text (`RecipeText.fromPdf`, PDFBox,
first 30 pages) and writes the recipe for review. Only text is read: a scan or photo saved as a
PDF has none and is refused with a plain message. No source link is kept.

Both hand the model at most 24,000 characters and tell it to keep the names, amounts and steps as
written.

### Setting up the shortcut (iPhone or iPad)

The helper is only on the home network, so the shortcut works on home Wi-Fi.

1. Shortcuts → **+** → name it "Save to Recipe Helper". In its details (ⓘ) turn on **Show in
   Share Sheet** and set it to receive **Safari web pages** only.
2. Add **Run JavaScript on Web Page** (input: Shortcut Input) with:

   ```js
   completion(JSON.stringify({
     url: location.href,
     title: document.title,
     html: document.documentElement.outerHTML
   }));
   ```

3. Add **Get Contents of URL**: URL `http://mini2.blantz.net:8084/api/import-page`, Method
   **POST**, Header `Content-Type` = `application/json`, Request Body **File** = the JavaScript
   result.
4. Add **Get Dictionary Value**: the value for `open` in Contents of URL.
5. Add **Open URLs** with that value.

The first run asks to allow the shortcut on that website; Settings → Shortcuts → Advanced →
**Allow Running Scripts** must be on. It only appears when sharing from Safari.

For PDFs from the share sheet, a second shortcut that receives **PDFs**: **Get Contents of URL**
to `http://mini2.blantz.net:8084/api/import-pdf`, Method **POST**, Request Body **Form** with a
**File** field named `file` = Shortcut Input, then steps 4 and 5.

### Setting up the shortcut on a Mac

The iPhone/iPad shortcut syncs to the Mac but can't be used there: "Run JavaScript on Web Page"
and the "Safari web pages" input exist only on iOS and iPadOS, and Safari on the Mac shares a
plain link. The Mac needs its own shortcut, which reads the front Safari tab and is run by keyboard
shortcut or Spotlight rather than from the Share menu.

1. Safari → Settings → Developer: turn on **Allow JavaScript from Apple Events**.
2. Shortcuts → **+** → name it "Save to Recipe Helper (Mac)".
3. Add **Run JavaScript on Active Safari Tab** with the same script as above (it must end by
   calling `completion(...)`; a `return` fails with "script must call completion(result) when
   finished").
4. Add the same three actions as on the iPad: **Get Contents of URL** (`.../api/import-page`,
   **POST**, `Content-Type` = `application/json`, Request Body **File** = the JavaScript result),
   **Get Dictionary Value** for `open`, **Open URLs**.
5. In its details (ⓘ): **Add Keyboard Shortcut**, or leave **Show in Spotlight** on and run it by
   name (⌘Space). There is no "Pin in Menu Bar" on that screen in macOS 27.

Run it with the recipe as the front Safari tab. The first run asks to let the shortcut control
Safari.

Both shortcuts show in every device's library (they sync through iCloud). To keep each out of the
way where it doesn't work: turn off **Show in Spotlight** on the iPad one and **Show in Share
Sheet** on the Mac one.

### Sharing a video from an app

A third shortcut takes a video post straight from the Facebook, Instagram, TikTok or YouTube app.
It posts the shared link to `/api/transcribe-url`, the same import as pasting the link on the
**From a video** tab, so only public posts work. The page shortcut can't do this: it runs a script
inside a Safari page, and these apps share only a link. Tried from the Facebook app on 2026-12-29;
its short share links download fine.

1. Shortcuts → **+** → name it "Save Video to Recipe Helper". In its details (ⓘ) turn on **Show
   in Share Sheet**; in the Receive block tick **URLs** and **Text** and untick everything else
   (some apps share a line of text with the link in it; the helper picks the link out).
2. Add **Get Contents of URL**: URL `http://mini2.blantz.net:8084/api/transcribe-url`, Method
   **POST**, Request Body **JSON** with one **Text** field `url` = Shortcut Input.
3. Add **Get Dictionary Value**: the value for `open` in Contents of URL.
4. Add **Open URLs** with that value.

`open` is this page as `/?job=<id>&kind=video`: it shows the video waiting screen (about two
minutes), then the review form.

In the Facebook app: **Share** on the reel → **More options** (or "More"), which opens the iOS
share sheet where the shortcut is listed. Facebook's own share panel (Messenger, Copy link) doesn't
list shortcuts. If it is missing from the iOS sheet, scroll to the end and add it under **Edit
Actions**.

## API

| Method | Path | Description |
|---|---|---|
| `GET` | `/api/config` | `{mealieUrl}` |
| `POST` | `/api/generate` | `{prompt}` → recipe JSON for review |
| `POST` | `/api/import-url` | `{url}` → Mealie scrapes and saves it → `{slug}` |
| `POST` | `/api/import-page` | `{html, url?, title?}` → `200 {status: "saved", slug, open}` or `202 {status: "working", jobId, open}` |
| `POST` | `/api/import-pdf` | multipart `file` → `202 {status: "working", jobId, open}` |
| `POST` | `/api/transcribe` | multipart `file` → `202 {jobId}` |
| `POST` | `/api/transcribe-url` | `{url}` (a link, or shared text with one in it) → `202 {status: "working", jobId, open}` |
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
