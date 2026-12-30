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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MultipartFile;

@ExtendWith(MockitoExtension.class)
@DisplayName("RecipeController")
class RecipeControllerTest {

  @Mock private RecipeWriterService recipeWriter;
  @Mock private MealieService mealieService;
  @Mock private ImageService imageService;
  @Mock private WhisperService whisperService;
  @Mock private VideoDownloadService videoDownloadService;
  @Mock private VideoFrameService frameService;

  private RecipeController controller;

  private static MealieProperties props() {
    MealieProperties props = new MealieProperties();
    props.setBaseUrl("http://mealie:9925/");
    return props;
  }

  private static org.springframework.web.util.UriComponentsBuilder base() {
    return org.springframework.web.util.UriComponentsBuilder.fromUriString(
        "http://helper:8084/api/import-page?x=1");
  }

  @BeforeEach
  void setUp() {
    controller =
        new RecipeController(
            recipeWriter,
            mealieService,
            imageService,
            whisperService,
            videoDownloadService,
            new RecipeJobService(new DirectExecutorService(), java.time.Clock.systemUTC()),
            frameService,
            new ObjectMapper(),
            props());
  }

  @Test
  @DisplayName("generate with null prompt returns 400")
  void generateNullPrompt() {
    ResponseEntity<?> response = controller.generate(Map.of());
    assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
  }

  @Test
  @DisplayName("generate with blank prompt returns 400")
  void generateBlankPrompt() {
    ResponseEntity<?> response = controller.generate(Map.of("prompt", "   "));
    assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
  }

  @Test
  @DisplayName("generate success returns 200 with deserialized recipe object")
  void generateSuccess() throws Exception {
    when(recipeWriter.generateRecipeJson("make pasta")).thenReturn("{\"name\":\"Pasta\"}");
    ResponseEntity<?> response = controller.generate(Map.of("prompt", "make pasta"));
    assertEquals(HttpStatus.OK, response.getStatusCode());
    @SuppressWarnings("unchecked")
    Map<String, Object> body = (Map<String, Object>) response.getBody();
    assertEquals("Pasta", body.get("name"));
  }

  @Test
  @DisplayName("generate with exception returns 500")
  void generateException() throws Exception {
    when(recipeWriter.generateRecipeJson(anyString()))
        .thenThrow(new RuntimeException("Anthropic down"));
    ResponseEntity<?> response = controller.generate(Map.of("prompt", "make pasta"));
    assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
  }

  @Test
  @DisplayName("importUrl with null url returns 400")
  void importUrlNullUrl() {
    ResponseEntity<?> response = controller.importUrl(Map.of());
    assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
  }

  @Test
  @DisplayName("importUrl with blank url returns 400")
  void importUrlBlankUrl() {
    ResponseEntity<?> response = controller.importUrl(Map.of("url", ""));
    assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
  }

  @Test
  @DisplayName("importUrl success returns 200 with slug")
  void importUrlSuccess() throws Exception {
    when(mealieService.importFromUrl("https://example.com/recipe")).thenReturn("my-pasta");
    ResponseEntity<?> response = controller.importUrl(Map.of("url", "https://example.com/recipe"));
    assertEquals(HttpStatus.OK, response.getStatusCode());
    @SuppressWarnings("unchecked")
    Map<String, String> body = (Map<String, String>) response.getBody();
    assertEquals("my-pasta", body.get("slug"));
  }

  @Test
  @DisplayName("importUrl with exception returns 500")
  void importUrlException() throws Exception {
    when(mealieService.importFromUrl(anyString())).thenThrow(new RuntimeException("Mealie down"));
    ResponseEntity<?> response = controller.importUrl(Map.of("url", "https://example.com/r"));
    assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
  }

  @Test
  @DisplayName("save success returns 200 with slug and the name it was saved under")
  void saveSuccess() throws Exception {
    when(mealieService.saveRecipe("{\"name\":\"Pasta\"}"))
        .thenReturn(new MealieService.SavedRecipe("pasta-2", "Pasta (2)"));
    ResponseEntity<?> response = controller.save("{\"name\":\"Pasta\"}");
    assertEquals(HttpStatus.OK, response.getStatusCode());
    @SuppressWarnings("unchecked")
    Map<String, String> body = (Map<String, String>) response.getBody();
    assertEquals("pasta-2", body.get("slug"));
    assertEquals("Pasta (2)", body.get("name"));
  }

  @Test
  @DisplayName("save with exception returns 500")
  void saveException() throws Exception {
    when(mealieService.saveRecipe(anyString())).thenThrow(new RuntimeException("save failed"));
    ResponseEntity<?> response = controller.save("{\"name\":\"Pasta\"}");
    assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
  }

  /** Submits via the controller, then reads the finished job back through the jobs endpoint. */
  @SuppressWarnings("unchecked")
  private Map<String, Object> jobResult(ResponseEntity<?> submitted) {
    assertEquals(HttpStatus.ACCEPTED, submitted.getStatusCode());
    String jobId = (String) ((Map<String, Object>) submitted.getBody()).get("jobId");
    ResponseEntity<?> polled = controller.job(jobId);
    assertEquals(HttpStatus.OK, polled.getStatusCode());
    return (Map<String, Object>) polled.getBody();
  }

  @Test
  @DisplayName("transcribe with empty file returns 400")
  void transcribeEmptyFile() {
    MockMultipartFile file = new MockMultipartFile("file", "video.mp4", "video/mp4", new byte[0]);
    ResponseEntity<?> response = controller.transcribe(file);
    assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
  }

  @Test
  @DisplayName("transcribe with unreadable upload returns 500")
  void transcribeUnreadableFile() throws Exception {
    MultipartFile file = mock(MultipartFile.class);
    when(file.isEmpty()).thenReturn(false);
    when(file.getBytes()).thenThrow(new java.io.IOException("disk gone"));
    ResponseEntity<?> response = controller.transcribe(file);
    assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
  }

  @Test
  @DisplayName("transcribe job with no speech and no on-screen text ends in error")
  void transcribeNothingFound() throws Exception {
    MockMultipartFile file =
        new MockMultipartFile("file", "video.mp4", "video/mp4", new byte[] {1, 2, 3});
    when(whisperService.transcribe(any(), anyString())).thenReturn("   ");
    when(frameService.describe(any(), anyString())).thenReturn("");
    Map<String, Object> job = jobResult(controller.transcribe(file));
    assertEquals("error", job.get("status"));
    assertEquals(FriendlyErrors.NO_RECIPE, job.get("error"));
    verifyNoInteractions(recipeWriter);
  }

  @Test
  @DisplayName("transcribe job success sends transcript and on-screen text, adds no orgURL")
  void transcribeSuccess() throws Exception {
    MockMultipartFile file =
        new MockMultipartFile("file", "video.mp4", "video/mp4", new byte[] {1, 2, 3});
    when(whisperService.transcribe(any(), eq("video.mp4"))).thenReturn("mix flour and water");
    when(frameService.describe(any(), eq("video.mp4"))).thenReturn("2 cups flour");
    when(recipeWriter.generateRecipeJson(anyString())).thenReturn("{\"name\":\"Bread\"}");
    Map<String, Object> job = jobResult(controller.transcribe(file));
    assertEquals("done", job.get("status"));
    assertEquals(Map.of("name", "Bread"), job.get("recipe"));
    verify(recipeWriter)
        .generateRecipeJson(
            RecipeController.buildVideoPrompt(
                new RecipeController.VideoText("mix flour and water", "2 cups flour", "", "")));
  }

  @Test
  @DisplayName("transcribe job with music-only video still uses on-screen text")
  void transcribeOnScreenOnly() throws Exception {
    MockMultipartFile file =
        new MockMultipartFile("file", "video.mp4", "video/mp4", new byte[] {1, 2, 3});
    when(whisperService.transcribe(any(), anyString())).thenReturn("");
    when(frameService.describe(any(), anyString())).thenReturn("half an onion");
    when(recipeWriter.generateRecipeJson(anyString())).thenReturn("{\"name\":\"Soup\"}");
    assertEquals("done", jobResult(controller.transcribe(file)).get("status"));
  }

  @Test
  @DisplayName("transcribe job with whisper exception ends in error")
  void transcribeWhisperException() throws Exception {
    MockMultipartFile file =
        new MockMultipartFile("file", "video.mp4", "video/mp4", new byte[] {1, 2, 3});
    when(whisperService.transcribe(any(), anyString()))
        .thenThrow(new RuntimeException("Whisper down"));
    Map<String, Object> job = jobResult(controller.transcribe(file));
    assertEquals("error", job.get("status"));
    assertEquals(RecipeJobService.FALLBACK_ERROR, job.get("error"));
    assertEquals("Whisper down", job.get("detail"));
  }

  private static VideoDownloadService.DownloadedMedia media(String caption) {
    return new VideoDownloadService.DownloadedMedia(
        new byte[] {1, 2, 3}, "media.mp4", "Reel", caption);
  }

  @Test
  @DisplayName("transcribeUrl with null url returns 400")
  void transcribeUrlNullUrl() {
    assertEquals(
        HttpStatus.BAD_REQUEST, controller.transcribeUrl(Map.of(), base()).getStatusCode());
  }

  @Test
  @DisplayName("transcribeUrl with blank url returns 400")
  void transcribeUrlBlankUrl() {
    assertEquals(
        HttpStatus.BAD_REQUEST,
        controller.transcribeUrl(Map.of("url", " "), base()).getStatusCode());
  }

  @Test
  @DisplayName("transcribeUrl with a non-http url returns 400 without starting a job")
  void transcribeUrlInvalidUrl() throws Exception {
    assertEquals(
        HttpStatus.BAD_REQUEST,
        controller.transcribeUrl(Map.of("url", "ftp://x"), base()).getStatusCode());
    verifyNoInteractions(videoDownloadService);
  }

  @Test
  @DisplayName("transcribeUrl job sends everything to the model and records the source link")
  void transcribeUrlSuccess() throws Exception {
    when(videoDownloadService.download("https://fb.com/reel/1")).thenReturn(media("2 eggs"));
    when(whisperService.transcribe(any(), eq("media.mp4"))).thenReturn("whisk the eggs");
    when(frameService.describe(any(), eq("media.mp4"))).thenReturn("fry 2 minutes");
    when(recipeWriter.generateRecipeJson(anyString())).thenReturn("{\"name\":\"Omelette\"}");

    Map<String, Object> job =
        jobResult(controller.transcribeUrl(Map.of("url", " https://fb.com/reel/1 "), base()));

    assertEquals("done", job.get("status"));
    assertEquals(Map.of("name", "Omelette", "orgURL", "https://fb.com/reel/1"), job.get("recipe"));
    verify(recipeWriter)
        .generateRecipeJson(
            RecipeController.buildVideoPrompt(
                new RecipeController.VideoText(
                    "whisk the eggs", "fry 2 minutes", "2 eggs", "Reel")));
  }

  @Test
  @DisplayName("transcribeUrl job with only a caption still generates")
  void transcribeUrlCaptionOnly() throws Exception {
    when(videoDownloadService.download(anyString())).thenReturn(media("2 eggs, whisk, fry"));
    when(whisperService.transcribe(any(), anyString())).thenReturn("");
    when(frameService.describe(any(), anyString())).thenReturn("");
    when(recipeWriter.generateRecipeJson(anyString())).thenReturn("{\"name\":\"Omelette\"}");

    Map<String, Object> job =
        jobResult(controller.transcribeUrl(Map.of("url", "https://fb.com/reel/1"), base()));

    assertEquals("done", job.get("status"));
  }

  @Test
  @DisplayName("transcribeUrl job with only on-screen text still generates")
  void transcribeUrlOnScreenOnly() throws Exception {
    when(videoDownloadService.download(anyString())).thenReturn(media(""));
    when(whisperService.transcribe(any(), anyString())).thenReturn("");
    when(frameService.describe(any(), anyString())).thenReturn("half an onion");
    when(recipeWriter.generateRecipeJson(anyString())).thenReturn("{\"name\":\"Soup\"}");

    Map<String, Object> job =
        jobResult(controller.transcribeUrl(Map.of("url", "https://fb.com/reel/1"), base()));

    assertEquals("done", job.get("status"));
  }

  @Test
  @DisplayName("transcribeUrl job with non-object model output adds no orgURL")
  void transcribeUrlNonObject() throws Exception {
    when(videoDownloadService.download(anyString())).thenReturn(media("1 egg"));
    when(whisperService.transcribe(any(), anyString())).thenReturn("");
    when(frameService.describe(any(), anyString())).thenReturn("");
    when(recipeWriter.generateRecipeJson(anyString())).thenReturn("[\"not a recipe\"]");

    Map<String, Object> job =
        jobResult(controller.transcribeUrl(Map.of("url", "https://fb.com/reel/1"), base()));

    assertEquals(java.util.List.of("not a recipe"), job.get("recipe"));
  }

  @Test
  @DisplayName("transcribeUrl job with nothing to use ends in error")
  void transcribeUrlNothingToUse() throws Exception {
    when(videoDownloadService.download(anyString())).thenReturn(media(""));
    when(whisperService.transcribe(any(), anyString())).thenReturn("  ");
    when(frameService.describe(any(), anyString())).thenReturn("");

    Map<String, Object> job =
        jobResult(controller.transcribeUrl(Map.of("url", "https://fb.com/reel/1"), base()));

    assertEquals("error", job.get("status"));
    verifyNoInteractions(recipeWriter);
  }

  @Test
  @DisplayName("transcribeUrl job with download failure ends in error")
  void transcribeUrlDownloadFailure() throws Exception {
    when(videoDownloadService.download(anyString()))
        .thenThrow(new RuntimeException("yt-dlp failed"));

    Map<String, Object> job =
        jobResult(controller.transcribeUrl(Map.of("url", "https://fb.com/reel/1"), base()));

    assertEquals("error", job.get("status"));
    assertEquals(FriendlyErrors.PRIVATE_POST, job.get("error"));
    assertEquals("yt-dlp failed", job.get("detail"));
  }

  @Test
  @DisplayName("buildVideoPrompt includes each available section and skips blank ones")
  void buildVideoPromptSections() {
    String all =
        RecipeController.buildVideoPrompt(
            new RecipeController.VideoText("spoken", "overlay", "caption", "Title"));
    assertTrue(all.startsWith("the recipe in this cooking video. Keep the ingredients"));
    assertTrue(all.contains("read from video frames in order"));
    assertTrue(all.contains("overlay"));
    assertTrue(all.contains("Speech transcript (ignore it if it is song lyrics"));
    assertTrue(all.contains("spoken"));
    assertTrue(
        all.contains("The post's caption, which may list the ingredients and steps:\n\ncaption"));
    assertTrue(all.endsWith("not a dish name): Title"));
    assertTrue(all.indexOf("overlay") < all.indexOf("spoken"));

    String none = RecipeController.buildVideoPrompt(new RecipeController.VideoText("", "", "", ""));
    assertEquals(
        "the recipe in this cooking video. Keep the ingredients and amounts the video gives;"
            + " fill in only what it leaves out.",
        none);
  }

  @Test
  @DisplayName("job reports running while work is in progress")
  void jobRunning() {
    RecipeJobService held =
        new RecipeJobService(
            new DirectExecutorService() {
              @Override
              public void execute(Runnable command) {
                // never run: job stays RUNNING
              }
            },
            java.time.Clock.systemUTC());
    RecipeController c =
        new RecipeController(
            recipeWriter,
            mealieService,
            imageService,
            whisperService,
            videoDownloadService,
            held,
            frameService,
            new ObjectMapper(),
            props());
    String id = held.submit(() -> "x");
    assertEquals(Map.of("status", "running"), c.job(id).getBody());
  }

  @Test
  @DisplayName("job with unknown id returns 404")
  void jobUnknown() {
    assertEquals(HttpStatus.NOT_FOUND, controller.job("nope").getStatusCode());
  }

  @Test
  @DisplayName("generateImage with null slug returns 400")
  void generateImageNullSlug() {
    ResponseEntity<?> response = controller.generateImage(Map.of());
    assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
  }

  @Test
  @DisplayName("generateImage with blank slug returns 400")
  void generateImageBlankSlug() {
    ResponseEntity<?> response = controller.generateImage(Map.of("slug", ""));
    assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
  }

  @Test
  @DisplayName("generateImage exception returns 500")
  void generateImageException() throws Exception {
    when(imageService.generatePng(anyString())).thenThrow(new RuntimeException("Flux down"));
    ResponseEntity<?> response =
        controller.generateImage(Map.of("slug", "pasta", "name", "Pasta", "description", "Yum"));
    assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
  }

  @Test
  @DisplayName("buildImagePrompt includes name and description")
  void buildImagePromptWithDescription() {
    String prompt = RecipeController.buildImagePrompt("Pasta", "A creamy dish");
    assertTrue(prompt.contains("Pasta"));
    assertTrue(prompt.contains("A creamy dish"));
    assertTrue(prompt.contains("NOT photographic"));
  }

  @Test
  @DisplayName("buildImagePrompt falls back to 'the recipe' when name is null")
  void buildImagePromptNullName() {
    String prompt = RecipeController.buildImagePrompt(null, null);
    assertTrue(prompt.contains("the recipe"));
  }

  @Test
  @DisplayName("buildImagePrompt falls back to 'the recipe' when name is blank")
  void buildImagePromptBlankName() {
    String prompt = RecipeController.buildImagePrompt("  ", null);
    assertTrue(prompt.contains("the recipe"));
  }

  @Test
  @DisplayName("buildImagePrompt omits description detail when description is blank")
  void buildImagePromptBlankDescription() {
    String withDesc = RecipeController.buildImagePrompt("Pasta", "cheesy");
    String noDesc = RecipeController.buildImagePrompt("Pasta", "");
    assertTrue(withDesc.contains("cheesy"));
    assertFalse(noDesc.contains("cheesy"));
  }

  @Test
  @DisplayName("buildImagePrompt adds no detail sentence for a null or blank description")
  void buildImagePromptExactWithoutDescription() {
    String expected =
        "Stylized food illustration of Pasta. Colorful flat design cookbook art, warm inviting"
            + " colors, illustrated style, NOT photographic, NOT realistic photo.";
    assertEquals(expected, RecipeController.buildImagePrompt("Pasta", null));
    assertEquals(expected, RecipeController.buildImagePrompt("Pasta", " "));
  }

  @Test
  @DisplayName("transcribeUrl with blank url says the url is required")
  void transcribeUrlBlankUrlMessage() {
    assertEquals(
        Map.of("error", "url is required"),
        controller.transcribeUrl(Map.of("url", " "), base()).getBody());
  }

  @Test
  @DisplayName("transcribe job with speech but no on-screen text still generates")
  void transcribeSpeechOnly() throws Exception {
    MockMultipartFile file =
        new MockMultipartFile("file", "video.mp4", "video/mp4", new byte[] {1, 2, 3});
    when(whisperService.transcribe(any(), anyString())).thenReturn("chop the onion");
    when(frameService.describe(any(), anyString())).thenReturn(" ");
    when(recipeWriter.generateRecipeJson(anyString())).thenReturn("{\"name\":\"Soup\"}");
    assertEquals("done", jobResult(controller.transcribe(file)).get("status"));
  }

  @Test
  @DisplayName("transcribeUrl job with only speech still generates")
  void transcribeUrlSpeechOnly() throws Exception {
    when(videoDownloadService.download(anyString())).thenReturn(media(""));
    when(whisperService.transcribe(any(), anyString())).thenReturn("chop the onion");
    when(frameService.describe(any(), anyString())).thenReturn("");
    when(recipeWriter.generateRecipeJson(anyString())).thenReturn("{\"name\":\"Soup\"}");

    Map<String, Object> job =
        jobResult(controller.transcribeUrl(Map.of("url", "https://fb.com/reel/1"), base()));

    assertEquals("done", job.get("status"));
  }

  @Test
  @DisplayName("generateImage success uploads the drawn PNG and returns 200")
  void generateImageSuccess() throws Exception {
    byte[] png = {1, 2, 3};
    when(imageService.generatePng(contains("Pasta. Yum"))).thenReturn(png);
    ResponseEntity<?> response =
        controller.generateImage(Map.of("slug", "pasta", "name", "Pasta", "description", "Yum"));
    assertEquals(HttpStatus.OK, response.getStatusCode());
    verify(mealieService).uploadRecipeImage("pasta", png);
  }

  @Test
  @DisplayName("transcribeUrl replies with the page to open, marked as a video job")
  void transcribeUrlOpenAddress() throws Exception {
    when(videoDownloadService.download("https://fb.com/reel/1")).thenReturn(media("flour"));
    when(whisperService.transcribe(any(), anyString())).thenReturn("");
    when(frameService.describe(any(), anyString())).thenReturn("");
    when(recipeWriter.generateRecipeJson(anyString())).thenReturn("{\"name\":\"Bread\"}");

    ResponseEntity<?> response =
        controller.transcribeUrl(Map.of("url", "Look at this! https://fb.com/reel/1 yum"), base());

    @SuppressWarnings("unchecked")
    Map<String, Object> body = (Map<String, Object>) response.getBody();
    assertEquals("working", body.get("status"));
    assertEquals("http://helper:8084/?job=" + body.get("jobId") + "&kind=video", body.get("open"));
    assertEquals(
        Map.of("name", "Bread", "orgURL", "https://fb.com/reel/1"),
        jobResult(response).get("recipe"));
  }

  @Test
  @DisplayName("firstLink picks the link out of shared text, or returns the text for the check")
  void firstLink() {
    assertEquals("https://fb.com/r/1", RecipeController.firstLink(" https://fb.com/r/1 "));
    assertEquals("HTTPS://fb.com/r/1", RecipeController.firstLink("See HTTPS://fb.com/r/1 now"));
    assertEquals(
        "http://a.example/x?y=1", RecipeController.firstLink("a\nhttp://a.example/x?y=1\nb"));
    assertEquals(
        "https://one.example",
        RecipeController.firstLink("https://one.example https://two.example"));
    assertEquals("no link here", RecipeController.firstLink(" no link here "));
    assertEquals("ftp://x", RecipeController.firstLink("ftp://x"));
  }

  // ── importPage ─────────────────────────────────────────────────────────────

  @Test
  @DisplayName("importPage with missing or blank html returns 400")
  void importPageNoHtml() {
    assertEquals(HttpStatus.BAD_REQUEST, controller.importPage(Map.of(), base()).getStatusCode());
    assertEquals(
        HttpStatus.BAD_REQUEST,
        controller.importPage(Map.of("html", "  "), base()).getStatusCode());
    verifyNoInteractions(mealieService);
  }

  @Test
  @DisplayName("importPage saves through Mealie's scraper and links to the saved recipe")
  void importPageSavedByMealie() throws Exception {
    when(mealieService.importFromHtml("<html>r</html>", "https://site.example/r"))
        .thenReturn("my pasta");
    ResponseEntity<?> response =
        controller.importPage(
            Map.of("html", "<html>r</html>", "url", " https://site.example/r "), base());
    assertEquals(HttpStatus.OK, response.getStatusCode());
    assertEquals(
        Map.of(
            "status", "saved",
            "slug", "my pasta",
            "open", "http://mealie:9925/g/home/r/my%20pasta"),
        response.getBody());
    verifyNoInteractions(recipeWriter);
  }

  @Test
  @DisplayName("importPage falls back to the page's text when Mealie finds no recipe")
  void importPageFallsBackToText() throws Exception {
    String html =
        "<html><head><title>t</title><script>var x</script></head><body><nav>Menu</nav>"
            + "<p>2 cups flour</p><footer>About us</footer></body></html>";
    when(mealieService.importFromHtml(html, "https://site.example/r"))
        .thenThrow(new IllegalStateException("No recipe found in the page's HTML"));
    when(recipeWriter.generateRecipeJson(anyString())).thenReturn("{\"name\":\"Bread\"}");

    ResponseEntity<?> response =
        controller.importPage(
            Map.of("html", html, "url", "https://site.example/r", "title", " Best Bread "), base());

    @SuppressWarnings("unchecked")
    Map<String, Object> body = (Map<String, Object>) response.getBody();
    assertEquals("working", body.get("status"));
    assertEquals("http://helper:8084/?job=" + body.get("jobId"), body.get("open"));
    Map<String, Object> job = jobResult(response);
    assertEquals("done", job.get("status"));
    assertEquals(Map.of("name", "Bread", "orgURL", "https://site.example/r"), job.get("recipe"));
    verify(recipeWriter)
        .generateRecipeJson(
            RecipeController.buildTextPrompt("a web page", " Best Bread ", "2 cups flour"));
  }

  @Test
  @DisplayName("importPage job with no text on the page ends in a plain error")
  void importPageNoText() throws Exception {
    when(mealieService.importFromHtml(anyString(), isNull()))
        .thenThrow(new RuntimeException("Mealie API error (400): " + "x".repeat(400)));
    Map<String, Object> job =
        jobResult(
            controller.importPage(
                Map.of("html", "<html><body><script>1</script></body></html>"), base()));
    assertEquals("error", job.get("status"));
    assertEquals(FriendlyErrors.NO_RECIPE_TEXT, job.get("error"));
    verifyNoInteractions(recipeWriter);
  }

  @Test
  @DisplayName("importPage job reports the page message when the recipe can't be written")
  void importPageModelFails() throws Exception {
    when(mealieService.importFromHtml(anyString(), isNull())).thenThrow(new RuntimeException("no"));
    when(recipeWriter.generateRecipeJson(anyString())).thenThrow(new RuntimeException("odd"));
    Map<String, Object> job =
        jobResult(controller.importPage(Map.of("html", "<p>flour</p>", "url", "nope"), base()));
    assertEquals(RecipeController.PAGE_FAILED, job.get("error"));
    // The page embeds no recipe, so Mealie is asked once, about the HTML only.
    verify(mealieService, times(1)).importFromHtml(any(), any());
  }

  private static final String LD_PAGE =
      "<html><head><script type=\"application/ld+json\">{\"@context\":{\"@vocab\":"
          + "\"https://schema.org/\"},\"@type\":\"Recipe\",\"name\":\"Soup\"}</script></head>"
          + "<body><p>Ingredients: water</p></body></html>";
  private static final String LD_RECIPE =
      "{\"@context\":\"https://schema.org\",\"@type\":\"Recipe\",\"name\":\"Soup\"}";

  @Test
  @DisplayName("importPage hands Mealie the page's embedded recipe when it can't read the HTML")
  void importPageEmbeddedRecipe() throws Exception {
    when(mealieService.importFromHtml(LD_PAGE, "https://site.example/r"))
        .thenThrow(new IllegalStateException("No recipe found in the page's HTML"));
    when(mealieService.importFromHtml(LD_RECIPE, "https://site.example/r")).thenReturn("soup");

    ResponseEntity<?> response =
        controller.importPage(Map.of("html", LD_PAGE, "url", "https://site.example/r"), base());

    assertEquals(HttpStatus.OK, response.getStatusCode());
    assertEquals(
        Map.of("status", "saved", "slug", "soup", "open", "http://mealie:9925/g/home/r/soup"),
        response.getBody());
    verifyNoInteractions(recipeWriter);
  }

  @Test
  @DisplayName("importPage adds the page's notes to the recipe Mealie saved, and only if any")
  void importPageAddsNotes() throws Exception {
    String html = "<html><body><h2>Chef notes</h2><p>Use biscuit dough.</p></body></html>";
    when(mealieService.importFromHtml(anyString(), isNull())).thenReturn("soup");

    assertEquals(
        HttpStatus.OK, controller.importPage(Map.of("html", html), base()).getStatusCode());
    verify(mealieService)
        .addNotes(
            "soup", java.util.List.of(new RecipeText.Note("Chef notes", "Use biscuit dough.")));

    controller.importPage(Map.of("html", "<p>no notes here</p>"), base());
    verify(mealieService, times(1)).addNotes(anyString(), any());
  }

  @Test
  @DisplayName("importPage reads the text when Mealie refuses the embedded recipe too")
  void importPageEmbeddedRecipeRefused() throws Exception {
    when(mealieService.importFromHtml(anyString(), isNull())).thenThrow(new RuntimeException("no"));
    when(recipeWriter.generateRecipeJson(anyString())).thenReturn("{\"name\":\"Soup\"}");

    Map<String, Object> job = jobResult(controller.importPage(Map.of("html", LD_PAGE), base()));

    assertEquals("done", job.get("status"));
    verify(mealieService).importFromHtml(LD_PAGE, null);
    verify(mealieService).importFromHtml(LD_RECIPE, null);
  }

  @Test
  @DisplayName("a reply that is not JSON ends the job with the reply kept in the detail")
  void importPageReplyNotJson() throws Exception {
    when(mealieService.importFromHtml(anyString(), isNull())).thenThrow(new RuntimeException("no"));
    when(recipeWriter.generateRecipeJson(anyString()))
        .thenReturn("!I found no recipe here")
        .thenReturn("!" + "x".repeat(600));
    Map<String, Object> job =
        jobResult(controller.importPage(Map.of("html", "<p>Ingredients: none</p>"), base()));
    assertEquals(RecipeController.PAGE_FAILED, job.get("error"));
    assertEquals("The model's reply was not a recipe: !I found no recipe here", job.get("detail"));

    job = jobResult(controller.importPage(Map.of("html", "<p>flour</p>"), base()));
    assertEquals("The model's reply was not a recipe: !" + "x".repeat(499), job.get("detail"));
  }

  @Test
  @DisplayName("httpUrlOrNull keeps only http(s) links with a host")
  void httpUrlOrNull() {
    assertEquals(
        "https://a.example/r?x=1", RecipeController.httpUrlOrNull(" https://a.example/r?x=1"));
    assertEquals("HTTP://a.example", RecipeController.httpUrlOrNull("HTTP://a.example"));
    assertNull(RecipeController.httpUrlOrNull(null));
    assertNull(RecipeController.httpUrlOrNull("  "));
    assertNull(RecipeController.httpUrlOrNull(""));
    assertNull(RecipeController.httpUrlOrNull("ftp://a.example/r"));
    assertNull(RecipeController.httpUrlOrNull("file:///etc/passwd"));
    assertNull(RecipeController.httpUrlOrNull("javascript:alert(1)"));
    assertNull(RecipeController.httpUrlOrNull("/relative/path"));
    assertNull(RecipeController.httpUrlOrNull("http:///nohost"));
    assertNull(RecipeController.httpUrlOrNull("not a url"));
  }

  @Test
  @DisplayName("buildTextPrompt names the source, adds a title only when there is one")
  void buildTextPrompt() {
    String withTitle = RecipeController.buildTextPrompt("a PDF", " Soup ", "boil");
    assertTrue(withTitle.startsWith("the recipe in the text below, which was copied from a PDF."));
    assertTrue(withTitle.contains("\n\nThe page's title: Soup\n\nThe text:\n\nboil"));
    assertFalse(RecipeController.buildTextPrompt("a PDF", null, "boil").contains("title"));
    assertFalse(RecipeController.buildTextPrompt("a PDF", " ", "boil").contains("title"));
  }

  // ── importPdf ──────────────────────────────────────────────────────────────

  @Test
  @DisplayName("importPdf with empty file returns 400")
  void importPdfEmpty() {
    MockMultipartFile file = new MockMultipartFile("file", "r.pdf", "application/pdf", new byte[0]);
    assertEquals(HttpStatus.BAD_REQUEST, controller.importPdf(file, base()).getStatusCode());
  }

  @Test
  @DisplayName("importPdf with unreadable upload returns 500")
  void importPdfUnreadable() throws Exception {
    MultipartFile file = mock(MultipartFile.class);
    when(file.isEmpty()).thenReturn(false);
    when(file.getBytes()).thenThrow(new java.io.IOException("disk gone"));
    ResponseEntity<?> response = controller.importPdf(file, base());
    assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
  }

  @Test
  @DisplayName("importPdf job writes the recipe from the PDF's text, with no orgURL")
  void importPdfSuccess() throws Exception {
    MockMultipartFile file =
        new MockMultipartFile(
            "file", "r.pdf", "application/pdf", RecipeTextTest.pdf("2 cups flour"));
    when(recipeWriter.generateRecipeJson(anyString())).thenReturn("{\"name\":\"Bread\"}");

    ResponseEntity<?> response = controller.importPdf(file, base());

    @SuppressWarnings("unchecked")
    Map<String, Object> body = (Map<String, Object>) response.getBody();
    assertEquals("http://helper:8084/?job=" + body.get("jobId"), body.get("open"));
    Map<String, Object> job = jobResult(response);
    assertEquals("done", job.get("status"));
    assertEquals(Map.of("name", "Bread"), job.get("recipe"));
    verify(recipeWriter)
        .generateRecipeJson(RecipeController.buildTextPrompt("a PDF", null, "2 cups flour"));
  }

  @Test
  @DisplayName("importPdf job with a picture-only PDF or a non-PDF ends in a plain error")
  void importPdfNoTextOrNotPdf() throws Exception {
    MockMultipartFile blank =
        new MockMultipartFile("file", "r.pdf", "application/pdf", RecipeTextTest.pdf(null));
    assertEquals(
        FriendlyErrors.NO_RECIPE_TEXT, jobResult(controller.importPdf(blank, base())).get("error"));
    MockMultipartFile junk =
        new MockMultipartFile("file", "r.pdf", "application/pdf", new byte[] {1, 2, 3});
    assertEquals(
        FriendlyErrors.NOT_A_PDF, jobResult(controller.importPdf(junk, base())).get("error"));
    verifyNoInteractions(recipeWriter);
  }

  @Test
  @DisplayName("importPdf job reports the PDF message when the recipe can't be written")
  void importPdfModelFails() throws Exception {
    MockMultipartFile file =
        new MockMultipartFile("file", "r.pdf", "application/pdf", RecipeTextTest.pdf("flour"));
    when(recipeWriter.generateRecipeJson(anyString())).thenThrow(new RuntimeException("odd"));
    assertEquals(
        RecipeController.PDF_FAILED, jobResult(controller.importPdf(file, base())).get("error"));
  }
}
