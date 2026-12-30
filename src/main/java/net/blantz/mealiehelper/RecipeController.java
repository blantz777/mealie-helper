/*
 * Copyright (C) 2026 Brian Lantz
 *
 * This program is free software: you can redistribute it and/or modify it under
 * the terms of the GNU General Public License as published by the Free Software
 * Foundation, either version 3 of the License, or (at your option) any later
 * version.
 *
 * This program is distributed in the hope that it will be useful, but WITHOUT ANY
 * WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A
 * PARTICULAR PURPOSE. See the GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License along with
 * this program. If not, see <https://www.gnu.org/licenses/>.
 */
package net.blantz.mealiehelper;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.UriUtils;

/**
 * REST endpoints backing the Mealie recipe-import UI: AI recipe generation from a text prompt or
 * transcribed video/audio (uploaded or downloaded from a link), URL import, illustration
 * generation, and saving to Mealie.
 */
@RestController
@RequestMapping("/api")
public class RecipeController {

  private static final Logger log = LoggerFactory.getLogger(RecipeController.class);

  static final String GENERATE_FAILED = "We couldn't create that recipe. Please try again.";
  static final String IMPORT_FAILED =
      "Your cookbook couldn't read a recipe from that page. If it's a video post, use the video"
          + " option instead.";
  static final String PAGE_FAILED =
      "We couldn't get a recipe from that page. Please try again, or save the page as a PDF and"
          + " use that instead.";
  static final String PDF_FAILED =
      "We couldn't get a recipe from that PDF. Please try again, or try a different file.";
  static final String UPLOAD_FAILED = "We couldn't read that file. Please try a different one.";
  static final String IMAGE_FAILED = "We couldn't make a picture this time. You can try again.";
  static final String SAVE_FAILED = "We couldn't save to your cookbook. Please try again.";

  private final RecipeWriterService recipeWriter;
  private final MealieService mealieService;
  private final ImageService imageService;
  private final WhisperService whisperService;
  private final VideoDownloadService videoDownloadService;
  private final RecipeJobService jobService;
  private final VideoFrameService frameService;
  private final ObjectMapper objectMapper;
  private final String mealieUrl;

  /**
   * Creates the controller with all services required to generate, import, illustrate, and save
   * recipes.
   *
   * @param recipeWriter generates recipe JSON from a text prompt or transcript
   * @param mealieService imports recipes by URL and saves recipe JSON into Mealie
   * @param imageService draws the recipe illustration
   * @param whisperService transcribes uploaded recipe video/audio files
   * @param videoDownloadService downloads recipe videos from social-media links
   * @param jobService runs long video imports in the background
   * @param frameService reads on-screen text and visible ingredients from video frames
   * @param objectMapper shared Jackson mapper
   * @param props the Mealie address, for links to a saved recipe
   */
  // One collaborator per import source; a holder object would only hide them.
  @SuppressWarnings("PMD.ExcessiveParameterList")
  public RecipeController(
      RecipeWriterService recipeWriter,
      MealieService mealieService,
      ImageService imageService,
      WhisperService whisperService,
      VideoDownloadService videoDownloadService,
      RecipeJobService jobService,
      VideoFrameService frameService,
      ObjectMapper objectMapper,
      MealieProperties props) {
    this.recipeWriter = recipeWriter;
    this.mealieService = mealieService;
    this.imageService = imageService;
    this.whisperService = whisperService;
    this.videoDownloadService = videoDownloadService;
    this.jobService = jobService;
    this.frameService = frameService;
    this.objectMapper = objectMapper;
    this.mealieUrl = props.getBaseUrl().replaceAll("/+$", "");
  }

  /**
   * Generates a complete recipe as JSON from a free-text description.
   *
   * @param body request body containing a {@code "prompt"} field
   * @return 200 with the generated recipe object, 400 if {@code prompt} is missing/blank, or 500
   *     with an {@code "error"} field if generation fails
   */
  @PostMapping("/generate")
  public ResponseEntity<?> generate(@RequestBody Map<String, String> body) {
    String prompt = body.get("prompt");
    if (prompt == null || prompt.isBlank()) {
      return ResponseEntity.badRequest().body(Map.of("error", "prompt is required"));
    }
    try {
      String recipeJson = recipeWriter.generateRecipeJson(prompt);
      Object recipe = objectMapper.readValue(recipeJson, Object.class);
      return ResponseEntity.ok(recipe);
    } catch (Exception e) {
      return failure(e, GENERATE_FAILED);
    }
  }

  /**
   * Imports a recipe into Mealie directly from a URL.
   *
   * @param body request body containing a {@code "url"} field
   * @return 200 with the new recipe's {@code "slug"}, 400 if {@code url} is missing/blank, or 500
   *     with an {@code "error"} field if the import fails
   */
  @PostMapping("/import-url")
  public ResponseEntity<?> importUrl(@RequestBody Map<String, String> body) {
    String url = body.get("url");
    if (url == null || url.isBlank()) {
      return ResponseEntity.badRequest().body(Map.of("error", "url is required"));
    }
    try {
      String slug = mealieService.importFromUrl(url);
      return ResponseEntity.ok(Map.of("slug", slug));
    } catch (Exception e) {
      return failure(e, IMPORT_FAILED);
    }
  }

  /**
   * Imports a recipe from page HTML sent by the reader's own browser (the Share shortcut), for
   * pages Mealie can't fetch itself because they need a login.
   *
   * <p>Mealie's scraper gets the HTML first, then the recipe data the page embeds, and saves the
   * recipe straight away, as {@link #importUrl} does; notes the page shows under a heading such as
   * "Chef notes" are added to it. If it finds no recipe either way, a background job writes one
   * from the page's text for review. Either way the reply carries an {@code "open"} address for the
   * shortcut to show next: the saved recipe in Mealie, or this page waiting on the job.
   *
   * @param body request body with {@code "html"} (required) and optional {@code "url"} and {@code
   *     "title"} of the page
   * @param base this service's own address as the caller reached it
   * @return 200 with {@code status: "saved"}, {@code slug} and {@code open}; 202 with {@code
   *     status: "working"}, {@code jobId} and {@code open}; or 400 if {@code html} is missing/blank
   */
  @PostMapping("/import-page")
  public ResponseEntity<?> importPage(
      @RequestBody Map<String, String> body, UriComponentsBuilder base) {
    String html = body.get("html");
    if (html == null || html.isBlank()) {
      return ResponseEntity.badRequest().body(Map.of("error", "html is required"));
    }
    String url = httpUrlOrNull(body.get("url"));
    String title = body.get("title");
    String saved = savedByMealie(html, url);
    if (saved != null) {
      List<RecipeText.Note> notes = RecipeText.notes(html);
      if (!notes.isEmpty()) {
        mealieService.addNotes(saved, notes);
      }
      String open =
          mealieUrl + "/g/home/r/" + UriUtils.encodePathSegment(saved, StandardCharsets.UTF_8);
      return ResponseEntity.ok(Map.of("status", "saved", "slug", saved, "open", open));
    }
    String jobId =
        jobService.submit(
            () -> {
              String text = RecipeText.fromHtml(html);
              log.info(
                  "Shared page {}: {} characters of HTML, {} of text, 'ingredients' found: {}",
                  url,
                  html.length(),
                  text.length(),
                  text.toLowerCase(Locale.ROOT).contains("ingredients"));
              if (text.isBlank()) {
                throw new IllegalStateException("No recipe text found in the page");
              }
              return recipeFrom(buildTextPrompt("a web page", title, text), url);
            },
            PAGE_FAILED);
    return ResponseEntity.accepted()
        .body(Map.of("status", "working", "jobId", jobId, "open", jobPage(base, jobId)));
  }

  /**
   * Starts a background job that reads an uploaded PDF (for example a recipe page printed to a
   * file) and writes a recipe from its text. Poll {@link #job(String)} for the result.
   *
   * @param file the uploaded PDF
   * @param base this service's own address as the caller reached it
   * @return 202 with the {@code "jobId"} to poll and an {@code "open"} address of this page waiting
   *     on the job, 400 if the file is empty, or 500 with an {@code "error"} field if the upload
   *     cannot be read
   */
  @PostMapping("/import-pdf")
  public ResponseEntity<?> importPdf(
      @RequestParam("file") MultipartFile file, UriComponentsBuilder base) {
    if (file.isEmpty()) {
      return ResponseEntity.badRequest().body(Map.of("error", "file is required"));
    }
    byte[] bytes;
    try {
      // Read now: Spring deletes the multipart temp file once this request returns.
      bytes = file.getBytes();
    } catch (Exception e) {
      return failure(e, UPLOAD_FAILED);
    }
    String jobId =
        jobService.submit(
            () -> {
              String text = RecipeText.fromPdf(bytes);
              if (text.isBlank()) {
                throw new IllegalStateException("No recipe text found in the PDF");
              }
              return recipeFrom(buildTextPrompt("a PDF", null, text), null);
            },
            PDF_FAILED);
    return ResponseEntity.accepted()
        .body(Map.of("status", "working", "jobId", jobId, "open", jobPage(base, jobId)));
  }

  /**
   * Saves the page through Mealie's scraper: first the HTML as it is, then, if Mealie reads no
   * recipe from that, the schema.org Recipe the page embeds, handed over on its own.
   *
   * @return the saved recipe's slug, or {@code null} if Mealie read no recipe either way
   */
  private @Nullable String savedByMealie(String html, @Nullable String url) {
    try {
      return mealieService.importFromHtml(html, url);
    } catch (Exception e) {
      log.info(
          "Mealie read no recipe from the page's HTML: {}",
          StringUtils.truncate(FriendlyErrors.detail(e), 300));
    }
    String embedded = RecipeText.embeddedRecipe(html).orElse(null);
    if (embedded == null) {
      return null;
    }
    try {
      return mealieService.importFromHtml(embedded, url);
    } catch (Exception e) {
      log.info(
          "Mealie read no recipe from the page's embedded data: {}",
          StringUtils.truncate(FriendlyErrors.detail(e), 300));
      return null;
    }
  }

  /** The Recipe Helper page's address with the job to wait on, e.g. {@code http://host/?job=id}. */
  private static String jobPage(UriComponentsBuilder base, String jobId) {
    return base.replacePath("/").replaceQuery(null).queryParam("job", jobId).toUriString();
  }

  /** As {@link #jobPage}, for a video job: the page then shows its video wording and timing. */
  private static String videoJobPage(UriComponentsBuilder base, String jobId) {
    return jobPage(base, jobId) + "&kind=video";
  }

  private static final Pattern LINK = Pattern.compile("https?://\\S+", Pattern.CASE_INSENSITIVE);

  /**
   * The link in what a share sheet handed over: apps share a bare link, or a line of text with the
   * link in it ("Watch this! https://..."). Text without a link is returned as it came, so the
   * caller's check reports it.
   */
  static String firstLink(String shared) {
    Matcher m = LINK.matcher(shared);
    return m.find() ? m.group() : shared.strip();
  }

  /** The address if it is an http(s) link, else {@code null} (it is only kept as the source). */
  static @Nullable String httpUrlOrNull(@Nullable String url) {
    if (url == null) {
      return null;
    }
    try {
      // A blank address parses to one with no scheme, so it ends as null below.
      URI uri = URI.create(url.strip());
      String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
      boolean web = "http".equals(scheme) || "https".equals(scheme);
      return web && uri.getHost() != null ? uri.toString() : null;
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  static String buildTextPrompt(String source, @Nullable String title, String text) {
    StringBuilder prompt =
        new StringBuilder("the recipe in the text below, which was copied from ")
            .append(source)
            .append(
                ". Keep its name, ingredients, amounts and steps as written; do not change them or"
                    + " add your own. Leave out everything that is not part of the recipe (menus,"
                    + " adverts, comments, links to other recipes).");
    if (title != null && !title.isBlank()) {
      prompt.append("\n\nThe page's title: ").append(title.strip());
    }
    return prompt.append("\n\nThe text:\n\n").append(text).toString();
  }

  /**
   * Starts a background job that transcribes an uploaded video/audio file and generates a recipe
   * from the transcript. Poll {@link #job(String)} for the result.
   *
   * @param file the uploaded recipe video/audio file
   * @return 202 with the {@code "jobId"} to poll, 400 if the file is empty, or 500 with an {@code
   *     "error"} field if the upload cannot be read
   */
  @PostMapping("/transcribe")
  public ResponseEntity<?> transcribe(@RequestParam("file") MultipartFile file) {
    if (file.isEmpty()) {
      return ResponseEntity.badRequest().body(Map.of("error", "file is required"));
    }
    byte[] bytes;
    try {
      // Read now: Spring deletes the multipart temp file once this request returns.
      bytes = file.getBytes();
    } catch (Exception e) {
      return failure(e, UPLOAD_FAILED);
    }
    String filename = file.getOriginalFilename();
    String jobId =
        jobService.submit(
            () -> {
              String transcript = whisperService.transcribe(bytes, filename);
              String onScreen = frameService.describe(bytes, filename);
              if (transcript.isBlank() && onScreen.isBlank()) {
                throw new IllegalStateException("No speech or on-screen text found in the video");
              }
              return recipeFrom(
                  buildVideoPrompt(new VideoText(transcript, onScreen, "", "")), null);
            });
    return ResponseEntity.accepted().body(Map.of("jobId", jobId));
  }

  /**
   * Starts a background job that downloads the video behind a social-media link (e.g. a Facebook
   * reel), transcribes it, and generates a recipe from the transcript plus the post's caption. Poll
   * {@link #job(String)} for the result.
   *
   * <p>The caption is included because many recipe reels are music-only, with the ingredients and
   * steps written in the post text rather than spoken.
   *
   * <p>The Share shortcut for videos posts here too, so {@code url} may be a line of shared text
   * with the link in it, and the reply carries an {@code "open"} address: this page waiting on the
   * job.
   *
   * @param body request body containing a {@code "url"} field
   * @param base this service's own address as the caller reached it
   * @return 202 with the {@code "jobId"} to poll and the {@code "open"} address, or 400 if {@code
   *     url} is missing/blank or holds no http(s) link
   */
  @PostMapping("/transcribe-url")
  public ResponseEntity<?> transcribeUrl(
      @RequestBody Map<String, String> body, UriComponentsBuilder base) {
    String url = body.get("url");
    if (url == null || url.isBlank()) {
      return ResponseEntity.badRequest().body(Map.of("error", "url is required"));
    }
    String link = firstLink(url);
    try {
      VideoDownloadService.validateUrl(link);
    } catch (IllegalArgumentException e) {
      return ResponseEntity.badRequest().body(FriendlyErrors.body(e, FriendlyErrors.NOT_A_VIDEO));
    }
    String jobId =
        jobService.submit(
            () -> {
              VideoDownloadService.DownloadedMedia media = videoDownloadService.download(link);
              String transcript = whisperService.transcribe(media.bytes(), media.filename());
              String onScreen = frameService.describe(media.bytes(), media.filename());
              if (transcript.isBlank() && onScreen.isBlank() && media.description().isBlank()) {
                throw new IllegalStateException(
                    "No speech, on-screen text, or caption found for this video");
              }
              return recipeFrom(
                  buildVideoPrompt(
                      new VideoText(transcript, onScreen, media.description(), media.title())),
                  link);
            });
    return ResponseEntity.accepted()
        .body(Map.of("status", "working", "jobId", jobId, "open", videoJobPage(base, jobId)));
  }

  /**
   * Reports the state of a background video-import job.
   *
   * @param id the job id returned by {@link #transcribe} or {@link #transcribeUrl}
   * @return 200 with {@code {"status": "running"}}, {@code {"status": "done", "recipe": ...}} or
   *     {@code {"status": "error", "error": ...}}; 404 if the job is unknown or expired
   */
  @GetMapping("/jobs/{id}")
  public ResponseEntity<?> job(@PathVariable String id) {
    return jobService
        .get(id)
        .<ResponseEntity<?>>map(
            job ->
                switch (job.status()) {
                  case RUNNING -> ResponseEntity.ok(Map.of("status", "running"));
                  case DONE -> ResponseEntity.ok(Map.of("status", "done", "recipe", job.recipe()));
                  case ERROR ->
                      ResponseEntity.ok(
                          Map.of("status", "error", "error", job.error(), "detail", job.detail()));
                })
        .orElseGet(
            () ->
                ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("error", "Unknown or expired job")));
  }

  /**
   * Everything gathered from a video for the recipe prompt; blank strings mean "not available".
   *
   * @param transcript what Whisper heard
   * @param onScreen the vision model's notes on text overlays and visible ingredients
   * @param caption the post caption (linked videos only)
   * @param title the post title (linked videos only)
   */
  record VideoText(String transcript, String onScreen, String caption, String title) {}

  /**
   * Generates the recipe and, when the source has an address (a linked video, a shared page),
   * records it as Mealie's {@code orgURL} so the saved recipe points back to it.
   */
  @SuppressWarnings("unchecked")
  private Object recipeFrom(String prompt, @Nullable String sourceUrl) throws Exception {
    String recipeJson = recipeWriter.generateRecipeJson(prompt);
    Object recipe;
    try {
      recipe = objectMapper.readValue(recipeJson, Object.class);
    } catch (JsonProcessingException e) {
      // Keep what the model said instead (often "there is no recipe in this text") for Details.
      String reply = recipeJson.substring(0, Math.min(recipeJson.length(), 500));
      throw new IllegalStateException("The model's reply was not a recipe: " + reply, e);
    }
    if (sourceUrl != null && recipe instanceof Map<?, ?> map) {
      ((Map<String, Object>) map).put("orgURL", sourceUrl);
    }
    return recipe;
  }

  static String buildVideoPrompt(VideoText text) {
    StringBuilder prompt =
        new StringBuilder(
            "the recipe in this cooking video. Keep the ingredients and amounts the video gives;"
                + " fill in only what it leaves out.");
    if (!text.onScreen().isBlank()) {
      prompt
          .append("\n\nOn-screen text and visible ingredients, read from video frames in order")
          .append(" (consecutive batches can overlap, so merge duplicates):\n\n")
          .append(text.onScreen());
    }
    if (!text.transcript().isBlank()) {
      prompt
          .append("\n\nSpeech transcript (ignore it if it is song lyrics or not about cooking):")
          .append("\n\n")
          .append(text.transcript());
    }
    if (!text.caption().isBlank()) {
      prompt
          .append("\n\nThe post's caption, which may list the ingredients and steps:\n\n")
          .append(text.caption());
    }
    if (!text.title().isBlank()) {
      // Social-media titles are often just "Video by <author>" or the caption's first line, so
      // offer it as a hint rather than the name.
      prompt
          .append("\n\nThe post's title, a possible hint for the recipe name (ignore it if it is ")
          .append("just an author name or not a dish name): ")
          .append(text.title());
    }
    return prompt.toString();
  }

  /**
   * Generates an illustration for a recipe and uploads it to Mealie as that recipe's image.
   *
   * @param body request body containing {@code "slug"} (required), and optional {@code "name"} and
   *     {@code "description"} used to build the image prompt
   * @return 200 with {@code {"success": true}}, 400 if {@code slug} is missing/blank, or 500 with
   *     an {@code "error"} field if generation or upload fails
   */
  @PostMapping("/image")
  public ResponseEntity<?> generateImage(@RequestBody Map<String, String> body) {
    String slug = body.get("slug");
    String name = body.get("name");
    if (slug == null || slug.isBlank()) {
      return ResponseEntity.badRequest().body(Map.of("error", "slug is required"));
    }
    try {
      byte[] imageBytes = imageService.generatePng(buildImagePrompt(name, body.get("description")));
      mealieService.uploadRecipeImage(slug, imageBytes);
      return ResponseEntity.ok(Map.of("success", true));
    } catch (Exception e) {
      return failure(e, IMAGE_FAILED);
    }
  }

  /** Logs the technical failure and returns a 500 carrying a plain-language message. */
  private static ResponseEntity<?> failure(Exception e, String fallback) {
    log.warn("Mealie request failed: {}", FriendlyErrors.detail(e));
    return ResponseEntity.internalServerError().body(FriendlyErrors.body(e, fallback));
  }

  static String buildImagePrompt(@Nullable String name, @Nullable String description) {
    String base = (name != null && !name.isBlank()) ? name : "the recipe";
    String detail = (description != null && !description.isBlank()) ? ". " + description : "";
    return "Stylized food illustration of "
        + base
        + detail
        + ". Colorful flat design cookbook art, warm inviting colors, "
        + "illustrated style, NOT photographic, NOT realistic photo.";
  }

  /**
   * Saves recipe JSON (as generated by {@link #generate} or {@link #transcribe}) into Mealie.
   *
   * @param recipeJson the full recipe as a raw JSON string
   * @return 200 with the saved recipe's {@code "slug"} and final {@code "name"} (e.g. {@code "Pasta
   *     (2)"} when the name was taken), or 500 with an {@code "error"} field if saving fails
   */
  @PostMapping("/save")
  public ResponseEntity<?> save(@RequestBody String recipeJson) {
    try {
      MealieService.SavedRecipe saved = mealieService.saveRecipe(recipeJson);
      return ResponseEntity.ok(Map.of("slug", saved.slug(), "name", saved.name()));
    } catch (Exception e) {
      return failure(e, SAVE_FAILED);
    }
  }
}
