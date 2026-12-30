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

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static net.blantz.mealiehelper.TestNet.LOOPBACK;
import static org.junit.jupiter.api.Assertions.*;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

@DisplayName("MealieService")
class MealieServiceTest {

  private static final String RECIPE_UUID = "11111111-2222-3333-4444-555555555555";

  private WireMockServer wireMock;
  private MealieService service;

  @BeforeEach
  void setUp() {
    wireMock =
        new WireMockServer(WireMockConfiguration.options().dynamicPort().bindAddress(LOOPBACK));
    wireMock.start();

    MealieProperties props = new MealieProperties();
    props.setBaseUrl("http://" + LOOPBACK + ":" + wireMock.port());
    props.setToken("test-token");

    service = new MealieService(props, new ObjectMapper());
  }

  @AfterEach
  void tearDown() {
    wireMock.stop();
  }

  // ── importFromUrl ──────────────────────────────────────────────────────────

  @Test
  @DisplayName("importFromUrl success returns slug with quotes stripped")
  void importFromUrlSuccess() throws Exception {
    wireMock.stubFor(
        post(urlEqualTo("/api/recipes/create/url"))
            .willReturn(aResponse().withStatus(200).withBody("\"my-pasta\"")));

    String slug = service.importFromUrl("https://example.com/recipe");
    assertEquals("my-pasta", slug);
  }

  @Test
  @DisplayName("importFromUrl non-2xx throws RuntimeException")
  void importFromUrlNon2xx() {
    wireMock.stubFor(
        post(urlEqualTo("/api/recipes/create/url"))
            .willReturn(aResponse().withStatus(400).withBody("bad request")));

    assertThrows(RuntimeException.class, () -> service.importFromUrl("https://example.com/r"));
  }

  // ── importFromHtml ─────────────────────────────────────────────────────────

  private void stubHtmlImport(String recipeJson, int getStatus) {
    wireMock.stubFor(
        post(urlEqualTo("/api/recipes/create/html-or-json"))
            .willReturn(aResponse().withStatus(201).withBody("\"my-pasta\"")));
    wireMock.stubFor(
        get(urlEqualTo("/api/recipes/my-pasta"))
            .willReturn(aResponse().withStatus(getStatus).withBody(recipeJson)));
    wireMock.stubFor(
        delete(urlEqualTo("/api/recipes/my-pasta")).willReturn(aResponse().withStatus(200)));
  }

  @Test
  @DisplayName("importFromHtml sends the HTML and the page address, returns the slug")
  void importFromHtmlSuccess() throws Exception {
    stubHtmlImport(
        "{\"recipeIngredient\":[{\"note\":\"flour\"}],"
            + "\"recipeInstructions\":[{\"text\":\"Mix\"}]}",
        200);

    assertEquals("my-pasta", service.importFromHtml("<html>r</html>", "https://site.example/r"));

    wireMock.verify(
        postRequestedFor(urlEqualTo("/api/recipes/create/html-or-json"))
            .withHeader("Authorization", equalTo("Bearer test-token"))
            .withHeader("Content-Type", equalTo("application/json"))
            .withRequestBody(
                equalToJson(
                    "{\"data\":\"<html>r</html>\",\"url\":\"https://site.example/r\","
                        + "\"includeCategories\":true,\"includeTags\":true}")));
    wireMock.verify(
        getRequestedFor(urlEqualTo("/api/recipes/my-pasta"))
            .withHeader("Authorization", equalTo("Bearer test-token")));
    wireMock.verify(0, deleteRequestedFor(urlEqualTo("/api/recipes/my-pasta")));
  }

  @Test
  @DisplayName("importFromHtml without an address sends none")
  void importFromHtmlNoUrl() throws Exception {
    stubHtmlImport(
        "{\"recipeIngredient\":[{\"note\":\"\",\"display\":\"2 eggs\"}],"
            + "\"recipeInstructions\":[{\"text\":\"Boil\"}]}",
        200);

    assertEquals("my-pasta", service.importFromHtml("<html>r</html>", null));

    wireMock.verify(
        postRequestedFor(urlEqualTo("/api/recipes/create/html-or-json"))
            .withRequestBody(
                equalToJson(
                    "{\"data\":\"<html>r</html>\",\"includeCategories\":true,"
                        + "\"includeTags\":true}")));
  }

  @Test
  @DisplayName("importFromHtml deletes a recipe saved with no ingredients and no steps")
  void importFromHtmlEmptyRecipe() {
    stubHtmlImport("{\"recipeIngredient\":[],\"recipeInstructions\":null}", 200);

    IllegalStateException e =
        assertThrows(IllegalStateException.class, () -> service.importFromHtml("<html/>", null));

    assertEquals("No recipe found in the page's HTML", e.getMessage());
    wireMock.verify(
        deleteRequestedFor(urlEqualTo("/api/recipes/my-pasta"))
            .withHeader("Authorization", equalTo("Bearer test-token")));
  }

  @Test
  @DisplayName("importFromHtml deletes a recipe holding only Mealie's 'Could not detect' stand-ins")
  void importFromHtmlUndetected() {
    stubHtmlImport(
        "{\"recipeIngredient\":[{\"note\":\"Could not detect ingredients\","
            + "\"display\":\"Could not detect ingredients\"}],"
            + "\"recipeInstructions\":[{\"text\":\"Could not detect instructions\"}]}",
        200);

    assertThrows(IllegalStateException.class, () -> service.importFromHtml("<html/>", null));
    wireMock.verify(deleteRequestedFor(urlEqualTo("/api/recipes/my-pasta")));
  }

  @Test
  @DisplayName("importFromHtml deletes a recipe with ingredients but no steps, or steps but none")
  void importFromHtmlHalfRecipe() {
    stubHtmlImport(
        "{\"recipeIngredient\":[{\"note\":\"flour\"}],"
            + "\"recipeInstructions\":[{\"text\":\"Could not detect instructions\"}]}",
        200);
    assertThrows(IllegalStateException.class, () -> service.importFromHtml("<html/>", null));
    stubHtmlImport("{\"recipeIngredient\":[],\"recipeInstructions\":[{\"text\":\"Boil\"}]}", 200);
    assertThrows(IllegalStateException.class, () -> service.importFromHtml("<html/>", null));
    wireMock.verify(2, deleteRequestedFor(urlEqualTo("/api/recipes/my-pasta")));
  }

  @Test
  @DisplayName("hasRealEntry reads the first key with text and ignores stand-ins and odd entries")
  void hasRealEntry() {
    java.util.Map<String, Object> standIn =
        java.util.Map.of("note", " COULD NOT DETECT ingredients");
    java.util.Map<String, Object> real = java.util.Map.of("note", " ", "display", "2 eggs");
    // The stand-in in the first key with text decides; a later key is not consulted.
    java.util.Map<String, Object> shadowed =
        java.util.Map.of("note", "Could not detect ingredients", "display", "2 eggs");
    assertFalse(MealieService.hasRealEntry(null, "note"));
    assertFalse(MealieService.hasRealEntry("flour", "note"));
    assertFalse(MealieService.hasRealEntry(java.util.List.of(), "note"));
    assertFalse(MealieService.hasRealEntry(java.util.List.of("flour", 3), "note"));
    assertFalse(MealieService.hasRealEntry(java.util.List.of(standIn), "note", "display"));
    assertFalse(MealieService.hasRealEntry(java.util.List.of(shadowed), "note", "display"));
    assertFalse(MealieService.hasRealEntry(java.util.List.of(java.util.Map.of("note", 7)), "note"));
    assertFalse(MealieService.hasRealEntry(java.util.List.of(real), "note"));
    assertTrue(MealieService.hasRealEntry(java.util.List.of(real), "note", "display"));
    assertTrue(MealieService.hasRealEntry(java.util.List.of(standIn, real), "note", "display"));
  }

  @Test
  @DisplayName("importFromHtml keeps a recipe it can't read back")
  void importFromHtmlUnreadable() throws Exception {
    stubHtmlImport("oops", 500);
    assertEquals("my-pasta", service.importFromHtml("<html/>", null));
    stubHtmlImport("not json", 200);
    assertEquals("my-pasta", service.importFromHtml("<html/>", null));
    // Any answer from 300 up is "can't read", whatever its body says.
    String empty = "{\"recipeIngredient\":[],\"recipeInstructions\":[]}";
    stubHtmlImport(empty, 500);
    assertEquals("my-pasta", service.importFromHtml("<html/>", null));
    stubHtmlImport(empty, 300);
    assertEquals("my-pasta", service.importFromHtml("<html/>", null));
    wireMock.verify(0, deleteRequestedFor(urlEqualTo("/api/recipes/my-pasta")));
  }

  @Test
  @DisplayName("importFromHtml non-2xx throws with Mealie's status and body")
  void importFromHtmlNon2xx() {
    wireMock.stubFor(
        post(urlEqualTo("/api/recipes/create/html-or-json"))
            .willReturn(aResponse().withStatus(400).withBody("bad recipe data")));

    RuntimeException e =
        assertThrows(RuntimeException.class, () -> service.importFromHtml("<html/>", null));
    assertEquals("Mealie API error (400): bad recipe data", e.getMessage());

    wireMock.stubFor(
        post(urlEqualTo("/api/recipes/create/html-or-json"))
            .willReturn(aResponse().withStatus(300).withBody("elsewhere")));
    e = assertThrows(RuntimeException.class, () -> service.importFromHtml("<html/>", null));
    assertEquals("Mealie API error (300): elsewhere", e.getMessage());
  }

  // ── addNotes ───────────────────────────────────────────────────────────────

  @Test
  @DisplayName("addNotes patches only the notes, in order")
  void addNotes() {
    wireMock.stubFor(
        patch(urlEqualTo("/api/recipes/soup")).willReturn(aResponse().withStatus(200)));

    assertEquals(
        java.util.List.of(),
        warningsDuring(
            () ->
                service.addNotes(
                    "soup",
                    java.util.List.of(
                        new RecipeText.Note("Chef notes", "One.\n\nTwo."),
                        new RecipeText.Note("Tips", "Stir.")))));

    wireMock.verify(
        patchRequestedFor(urlEqualTo("/api/recipes/soup"))
            .withHeader("Authorization", equalTo("Bearer test-token"))
            .withHeader("Content-Type", equalTo("application/json"))
            .withRequestBody(
                equalToJson(
                    "{\"notes\":[{\"title\":\"Chef notes\",\"text\":\"One.\\n\\nTwo.\"},"
                        + "{\"title\":\"Tips\",\"text\":\"Stir.\"}]}")));
  }

  @Test
  @DisplayName("addNotes only warns when Mealie refuses or can't be reached")
  void addNotesFailure() {
    wireMock.stubFor(
        patch(urlEqualTo("/api/recipes/soup")).willReturn(aResponse().withStatus(500)));
    java.util.List<RecipeText.Note> notes = java.util.List.of(new RecipeText.Note("Tips", "x"));
    assertEquals(1, warningsDuring(() -> service.addNotes("soup", notes)).size());
    wireMock.stubFor(
        patch(urlEqualTo("/api/recipes/soup")).willReturn(aResponse().withStatus(300)));
    assertEquals(1, warningsDuring(() -> service.addNotes("soup", notes)).size());
    wireMock.stubFor(
        patch(urlEqualTo("/api/recipes/soup")).willReturn(aResponse().withStatus(299)));
    assertEquals(0, warningsDuring(() -> service.addNotes("soup", notes)).size());
    wireMock.stop();
    assertEquals(1, warningsDuring(() -> service.addNotes("soup", notes)).size());
  }

  // ── saveRecipe ─────────────────────────────────────────────────────────────

  /** Stub the pre-save search to return no conflicting recipes. */
  private void stubEmptySearch(String name) {
    wireMock.stubFor(
        get(urlPathEqualTo("/api/recipes"))
            .withQueryParam("search", equalTo(name))
            .willReturn(
                aResponse().withStatus(200).withBody("{\"items\":[],\"total\":0,\"page\":1}")));
  }

  /** Stub GET /api/recipes/{tempSlug} returning a recipe with a fixed UUID. */
  private void stubGetRecipe(String tempSlug) {
    wireMock.stubFor(
        get(urlEqualTo("/api/recipes/" + tempSlug))
            .willReturn(
                aResponse()
                    .withStatus(200)
                    .withBody(
                        "{\"id\":\""
                            + RECIPE_UUID
                            + "\",\"name\":\"Temp\",\"slug\":\""
                            + tempSlug
                            + "\"}")));
  }

  /** Stub PATCH /api/recipes/{tempSlug} returning a renamed recipe with the real slug. */
  private void stubPatch(String tempSlug, String realSlug) {
    wireMock.stubFor(
        patch(urlEqualTo("/api/recipes/" + tempSlug))
            .willReturn(
                aResponse()
                    .withStatus(200)
                    .withBody("{\"slug\":\"" + realSlug + "\",\"name\":\"Pasta Carbonara\"}")));
  }

  @Test
  @DisplayName("saveRecipe creates stub with temp name, PATCHes real name, returns final slug")
  void saveRecipeSuccess() throws Exception {
    stubEmptySearch("Pasta Carbonara");
    // Match any POST to /api/recipes (temp name contains a sequence number)
    wireMock.stubFor(
        post(urlEqualTo("/api/recipes"))
            .willReturn(aResponse().withStatus(201).withBody("\"tmp-1-pasta-carbonara\"")));
    stubGetRecipe("tmp-1-pasta-carbonara");
    stubPatch("tmp-1-pasta-carbonara", "pasta-carbonara");

    MealieService.SavedRecipe saved =
        service.saveRecipe("{\"name\":\"Pasta Carbonara\",\"description\":\"Creamy\"}");
    assertEquals("pasta-carbonara", saved.slug());
  }

  @Test
  @DisplayName("saveRecipe POST body uses temp name not the real name")
  void saveRecipePostUsesTempName() throws Exception {
    stubEmptySearch("Pasta");
    wireMock.stubFor(
        post(urlEqualTo("/api/recipes"))
            .willReturn(aResponse().withStatus(201).withBody("\"tmp-2-pasta\"")));
    stubGetRecipe("tmp-2-pasta");
    stubPatch("tmp-2-pasta", "pasta");

    service.saveRecipe("{\"name\":\"Pasta\"}");

    // POST body must start with "tmp-" and contain the real name
    wireMock.verify(
        postRequestedFor(urlEqualTo("/api/recipes"))
            .withRequestBody(matchingJsonPath("$.name", matching("tmp-\\d+-Pasta"))));
  }

  @Test
  @DisplayName("saveRecipe PATCH body includes the real name")
  void saveRecipePatchBodyIncludesRealName() throws Exception {
    stubEmptySearch("Pasta");
    wireMock.stubFor(
        post(urlEqualTo("/api/recipes"))
            .willReturn(aResponse().withStatus(201).withBody("\"tmp-3-pasta\"")));
    stubGetRecipe("tmp-3-pasta");
    stubPatch("tmp-3-pasta", "pasta");

    service.saveRecipe("{\"name\":\"Pasta\",\"description\":\"Yum\"}");

    wireMock.verify(
        patchRequestedFor(urlEqualTo("/api/recipes/tmp-3-pasta"))
            .withRequestBody(matchingJsonPath("$.name", equalTo("Pasta"))));
  }

  @Test
  @DisplayName("saveRecipe PATCH body includes the recipe UUID")
  void saveRecipePatchBodyIncludesId() throws Exception {
    stubEmptySearch("Pasta");
    wireMock.stubFor(
        post(urlEqualTo("/api/recipes"))
            .willReturn(aResponse().withStatus(201).withBody("\"tmp-4-pasta\"")));
    stubGetRecipe("tmp-4-pasta");
    stubPatch("tmp-4-pasta", "pasta");

    service.saveRecipe("{\"name\":\"Pasta\",\"description\":\"Yum\"}");

    wireMock.verify(
        patchRequestedFor(urlEqualTo("/api/recipes/tmp-4-pasta"))
            .withRequestBody(matchingJsonPath("$.id", equalTo(RECIPE_UUID))));
  }

  @Test
  @DisplayName("saveRecipe PATCH body does not contain slug field")
  void saveRecipePatchBodyExcludesSlug() throws Exception {
    stubEmptySearch("Pasta");
    wireMock.stubFor(
        post(urlEqualTo("/api/recipes"))
            .willReturn(aResponse().withStatus(201).withBody("\"tmp-5-pasta\"")));
    stubGetRecipe("tmp-5-pasta");
    stubPatch("tmp-5-pasta", "pasta");

    service.saveRecipe("{\"name\":\"Pasta\",\"slug\":\"pasta\",\"description\":\"Yum\"}");

    wireMock.verify(
        patchRequestedFor(urlEqualTo("/api/recipes/tmp-5-pasta"))
            .withRequestBody(notMatching(".*\"slug\".*")));
  }

  @Test
  @DisplayName("saveRecipe keeps existing recipes and saves under the next free name")
  void saveRecipeRenamesWhenNameTaken() throws Exception {
    wireMock.stubFor(
        get(urlPathEqualTo("/api/recipes"))
            .withQueryParam("search", equalTo("Pasta"))
            .willReturn(
                aResponse()
                    .withStatus(200)
                    .withBody(
                        "{\"items\":["
                            + "{\"name\":\"Pasta\",\"slug\":\"pasta\"},"
                            + "{\"name\":\"pasta (2)\",\"slug\":\"pasta-2\"}"
                            + "],\"total\":2,\"page\":1}")));
    wireMock.stubFor(
        post(urlEqualTo("/api/recipes"))
            .willReturn(aResponse().withStatus(201).withBody("\"tmp-6-pasta-3\"")));
    stubGetRecipe("tmp-6-pasta-3");
    stubPatch("tmp-6-pasta-3", "pasta-3");

    MealieService.SavedRecipe saved = service.saveRecipe("{\"name\":\" Pasta \"}");

    assertEquals("pasta-3", saved.slug());
    assertEquals("Pasta (3)", saved.name());
    wireMock.verify(0, deleteRequestedFor(anyUrl()));
    wireMock.verify(
        patchRequestedFor(urlEqualTo("/api/recipes/tmp-6-pasta-3"))
            .withRequestBody(matchingJsonPath("$.name", equalTo("Pasta (3)"))));
  }

  @Test
  @DisplayName("saveRecipe keeps the name when only similar names exist")
  void saveRecipeKeepsNameWhenOnlySimilar() throws Exception {
    wireMock.stubFor(
        get(urlPathEqualTo("/api/recipes"))
            .withQueryParam("search", equalTo("Pasta"))
            .willReturn(
                aResponse()
                    .withStatus(200)
                    .withBody(
                        "{\"items\":["
                            + "{\"name\":\"Pasta Primavera\",\"slug\":\"pasta-primavera\"},"
                            + "\"not-a-map\",{\"name\":42}"
                            + "],\"total\":3,\"page\":1}")));
    wireMock.stubFor(
        post(urlEqualTo("/api/recipes"))
            .willReturn(aResponse().withStatus(201).withBody("\"tmp-7-pasta\"")));
    stubGetRecipe("tmp-7-pasta");
    stubPatch("tmp-7-pasta", "pasta");

    assertEquals("Pasta", service.saveRecipe("{\"name\":\"Pasta\"}").name());
    wireMock.verify(0, deleteRequestedFor(anyUrl()));
  }

  @Test
  @DisplayName("saveRecipe create step non-2xx throws RuntimeException")
  void saveRecipeCreateNon2xx() {
    stubEmptySearch("Pasta");
    wireMock.stubFor(
        post(urlEqualTo("/api/recipes"))
            .willReturn(aResponse().withStatus(500).withBody("server error")));

    assertThrows(RuntimeException.class, () -> service.saveRecipe("{\"name\":\"Pasta\"}"));
  }

  @Test
  @DisplayName("saveRecipe PATCH step non-2xx deletes temp stub and throws")
  void saveRecipePatchNon2xx() {
    stubEmptySearch("Pasta");
    wireMock.stubFor(
        post(urlEqualTo("/api/recipes"))
            .willReturn(aResponse().withStatus(201).withBody("\"tmp-8-pasta\"")));
    stubGetRecipe("tmp-8-pasta");
    wireMock.stubFor(
        patch(urlEqualTo("/api/recipes/tmp-8-pasta"))
            .willReturn(aResponse().withStatus(400).withBody("{\"detail\":\"error\"}")));
    wireMock.stubFor(
        delete(urlEqualTo("/api/recipes/tmp-8-pasta"))
            .willReturn(aResponse().withStatus(200).withBody("")));

    assertThrows(RuntimeException.class, () -> service.saveRecipe("{\"name\":\"Pasta\"}"));

    wireMock.verify(deleteRequestedFor(urlEqualTo("/api/recipes/tmp-8-pasta")));
  }

  @Test
  @DisplayName("saveRecipe falls back to toSlug when PATCH response has no slug field")
  void saveRecipeFallsBackToToSlug() throws Exception {
    stubEmptySearch("Pasta");
    wireMock.stubFor(
        post(urlEqualTo("/api/recipes"))
            .willReturn(aResponse().withStatus(201).withBody("\"tmp-9-pasta\"")));
    stubGetRecipe("tmp-9-pasta");
    wireMock.stubFor(
        patch(urlEqualTo("/api/recipes/tmp-9-pasta"))
            .willReturn(aResponse().withStatus(200).withBody("{}")));

    MealieService.SavedRecipe saved = service.saveRecipe("{\"name\":\"Pasta\"}");
    assertEquals("pasta", saved.slug());
  }

  @Test
  @DisplayName("saveRecipe falls back to toSlug when PATCH response slug is blank")
  void saveRecipeFallsBackToToSlugWhenBlank() throws Exception {
    stubEmptySearch("Pasta");
    wireMock.stubFor(
        post(urlEqualTo("/api/recipes"))
            .willReturn(aResponse().withStatus(201).withBody("\"tmp-9b-pasta\"")));
    stubGetRecipe("tmp-9b-pasta");
    wireMock.stubFor(
        patch(urlEqualTo("/api/recipes/tmp-9b-pasta"))
            .willReturn(aResponse().withStatus(200).withBody("{\"slug\":\"   \"}")));

    MealieService.SavedRecipe saved = service.saveRecipe("{\"name\":\"Pasta\"}");
    assertEquals("pasta", saved.slug());
  }

  @Test
  @DisplayName("saveRecipe proceeds when fetchRecipeId returns 4xx (id omitted from PATCH)")
  void saveRecipeFetchIdFails() throws Exception {
    stubEmptySearch("Pasta");
    wireMock.stubFor(
        post(urlEqualTo("/api/recipes"))
            .willReturn(aResponse().withStatus(201).withBody("\"tmp-10-pasta\"")));
    wireMock.stubFor(
        get(urlEqualTo("/api/recipes/tmp-10-pasta"))
            .willReturn(aResponse().withStatus(404).withBody("not found")));
    stubPatch("tmp-10-pasta", "pasta");

    MealieService.SavedRecipe saved = service.saveRecipe("{\"name\":\"Pasta\"}");
    assertEquals("pasta", saved.slug());
  }

  @Test
  @DisplayName("saveRecipe with missing name throws IllegalArgumentException")
  void saveRecipeMissingName() {
    assertThrows(
        IllegalArgumentException.class,
        () -> service.saveRecipe("{\"description\":\"no name here\"}"));
  }

  @Test
  @DisplayName("saveRecipe with blank name throws IllegalArgumentException")
  void saveRecipeBlankName() {
    assertThrows(IllegalArgumentException.class, () -> service.saveRecipe("{\"name\":\"   \"}"));
  }

  @Test
  @DisplayName("saveRecipe rewrites recipeInstructions ids to valid UUIDs")
  void saveRecipeRewritesStepUuids() throws Exception {
    stubEmptySearch("Pasta");
    wireMock.stubFor(
        post(urlEqualTo("/api/recipes"))
            .willReturn(aResponse().withStatus(201).withBody("\"tmp-11-pasta\"")));
    stubGetRecipe("tmp-11-pasta");
    stubPatch("tmp-11-pasta", "pasta");

    String input =
        "{\"name\":\"Pasta\",\"recipeInstructions\":[{\"id\":\"step-1\",\"type\":\"HowToStep\",\"text\":\"Boil water.\"}]}";
    service.saveRecipe(input);

    wireMock.verify(
        patchRequestedFor(urlEqualTo("/api/recipes/tmp-11-pasta"))
            .withRequestBody(
                matchingJsonPath(
                    "$.recipeInstructions[0].id",
                    matching("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))));
  }

  // ── existingNames / uniqueName ─────────────────────────────────────────────

  @Test
  @DisplayName("existingNames returns an empty set when the search fails")
  void existingNamesSearchError() {
    wireMock.stubFor(
        get(urlPathEqualTo("/api/recipes"))
            .willReturn(aResponse().withStatus(500).withBody("error")));

    assertTrue(service.existingNames("Anything").isEmpty());
  }

  @Test
  @DisplayName("existingNames handles null or non-list items")
  void existingNamesOddItems() {
    wireMock.stubFor(
        get(urlPathEqualTo("/api/recipes"))
            .willReturn(aResponse().withStatus(200).withBody("{\"items\":null,\"total\":0}")));
    assertTrue(service.existingNames("Pasta").isEmpty());

    wireMock.stubFor(
        get(urlPathEqualTo("/api/recipes"))
            .willReturn(aResponse().withStatus(200).withBody("{\"items\":42,\"total\":0}")));
    assertTrue(service.existingNames("Pasta").isEmpty());
  }

  @Test
  @DisplayName("existingNames returns an empty set on unparseable responses")
  void existingNamesBadJson() {
    wireMock.stubFor(
        get(urlPathEqualTo("/api/recipes")).willReturn(aResponse().withStatus(200).withBody("<")));
    assertTrue(service.existingNames("Pasta").isEmpty());
  }

  @Test
  @DisplayName("uniqueName returns the name, or the first free numbered variant")
  void uniqueName() {
    assertEquals("Pasta", MealieService.uniqueName("Pasta", java.util.Set.of("soup")));
    assertEquals("Pasta (2)", MealieService.uniqueName("Pasta", java.util.Set.of("pasta")));
    assertEquals(
        "Pasta (4)",
        MealieService.uniqueName("Pasta", java.util.Set.of("pasta", "pasta (2)", "pasta (3)")));
  }

  @Test
  @DisplayName("saveRecipe with a non-string name throws IllegalArgumentException")
  void saveRecipeNonStringName() {
    assertThrows(IllegalArgumentException.class, () -> service.saveRecipe("{\"name\":42}"));
  }

  @Test
  @DisplayName("saveRecipe omits id when fetchRecipeId gets a non-String id")
  void fetchRecipeIdNonStringId() throws Exception {
    stubEmptySearch("Pasta");
    wireMock.stubFor(
        post(urlEqualTo("/api/recipes"))
            .willReturn(aResponse().withStatus(201).withBody("\"tmp-20-pasta\"")));
    // Return recipe with numeric id — fetchRecipeId should return null gracefully
    wireMock.stubFor(
        get(urlEqualTo("/api/recipes/tmp-20-pasta"))
            .willReturn(
                aResponse().withStatus(200).withBody("{\"id\":42,\"slug\":\"tmp-20-pasta\"}")));
    stubPatch("tmp-20-pasta", "pasta");

    MealieService.SavedRecipe saved = service.saveRecipe("{\"name\":\"Pasta\"}");
    assertEquals("pasta", saved.slug());

    // PATCH body must NOT contain an id field when fetchRecipeId returned null
    wireMock.verify(
        patchRequestedFor(urlEqualTo("/api/recipes/tmp-20-pasta"))
            .withRequestBody(notMatching(".*\"id\".*")));
  }

  // ── buildPatchBody ─────────────────────────────────────────────────────────

  @Test
  @DisplayName("buildPatchBody keeps name, strips slug/category/tags/tools, rewrites step UUIDs")
  void buildPatchBodyStripsProblematicFields() throws Exception {
    String input =
        "{\"name\":\"Pasta\",\"slug\":\"pasta\","
            + "\"recipeCategory\":[{\"id\":\"abc\",\"name\":\"main course\"}],"
            + "\"tags\":[{\"id\":\"def\",\"name\":\"pork\"}],"
            + "\"tools\":[{\"id\":\"ghi\",\"name\":\"skillet\"}],"
            + "\"recipeInstructions\":[{\"id\":\"step-1\",\"text\":\"Boil.\"}]}";
    String result = service.buildPatchBody(input, null);

    assertTrue(result.contains("\"name\":\"Pasta\""));
    assertFalse(result.contains("\"slug\""));
    assertFalse(result.contains("\"recipeCategory\""));
    assertFalse(result.contains("\"tags\""));
    assertFalse(result.contains("\"tools\""));
    assertTrue(result.contains("\"text\":\"Boil.\""));
  }

  @Test
  @DisplayName("buildPatchBody skips non-Map entries in recipeInstructions")
  void buildPatchBodySkipsNonMapSteps() throws Exception {
    String input =
        "{\"name\":\"Pasta\",\"recipeInstructions\":[\"not-a-map\",{\"id\":\"step-1\",\"text\":\"Boil.\"}]}";
    String result = service.buildPatchBody(input, null);

    assertTrue(result.contains("\"text\":\"Boil.\""));
  }

  @Test
  @DisplayName("buildPatchBody includes id when provided")
  void buildPatchBodyIncludesId() throws Exception {
    String result = service.buildPatchBody("{\"name\":\"Pasta\"}", RECIPE_UUID);

    assertTrue(result.contains("\"id\":\"" + RECIPE_UUID + "\""));
  }

  @Test
  @DisplayName("buildPatchBody omits id key when null")
  void buildPatchBodyNullId() throws Exception {
    String result = service.buildPatchBody("{\"name\":\"Pasta\"}", null);

    assertFalse(result.contains("\"id\""));
  }

  // ── uploadRecipeImage ──────────────────────────────────────────────────────

  @Test
  @DisplayName("uploadRecipeImage success sends multipart PUT to Mealie")
  void uploadRecipeImageSuccess() throws Exception {
    wireMock.stubFor(
        put(urlEqualTo("/api/recipes/pasta/image"))
            .willReturn(aResponse().withStatus(200).withBody("{}")));

    service.uploadRecipeImage("pasta", new byte[] {1, 2, 3});

    wireMock.verify(
        putRequestedFor(urlEqualTo("/api/recipes/pasta/image"))
            .withHeader("Content-Type", containing("multipart/form-data")));
  }

  @Test
  @DisplayName("uploadRecipeImage non-2xx throws RuntimeException")
  void uploadRecipeImageNon2xx() {
    wireMock.stubFor(
        put(urlEqualTo("/api/recipes/pasta/image"))
            .willReturn(aResponse().withStatus(422).withBody("error")));

    assertThrows(
        RuntimeException.class, () -> service.uploadRecipeImage("pasta", new byte[] {1, 2, 3}));
  }

  // ── toSlug ─────────────────────────────────────────────────────────────────

  @Test
  @DisplayName("toSlug converts name to lowercase hyphenated slug")
  void toSlugBasic() {
    assertEquals(
        "star-spangled-pork-carnitas", MealieService.toSlug("Star-Spangled Pork Carnitas"));
  }

  @Test
  @DisplayName("toSlug strips leading and trailing hyphens")
  void toSlugStripsEdgeHyphens() {
    assertEquals("pasta", MealieService.toSlug("  pasta  "));
  }

  // ── status boundaries and response handling ────────────────────────────────

  @Test
  @DisplayName("importFromUrl treats a 300 response as an error")
  void importFromUrlStatus300() {
    wireMock.stubFor(
        post(urlEqualTo("/api/recipes/create/url"))
            .willReturn(aResponse().withStatus(300).withBody("\"x\"")));

    Exception e =
        assertThrows(RuntimeException.class, () -> service.importFromUrl("https://example.com/r"));
    assertEquals("Mealie API error (300): \"x\"", e.getMessage());
  }

  @Test
  @DisplayName("saveRecipe create step reports Mealie's status; 300 counts as an error")
  void saveRecipeCreateErrorMessage() {
    stubEmptySearch("Pasta");
    wireMock.stubFor(
        post(urlEqualTo("/api/recipes"))
            .willReturn(aResponse().withStatus(500).withBody("server error")));
    Exception e =
        assertThrows(RuntimeException.class, () -> service.saveRecipe("{\"name\":\"Pasta\"}"));
    assertEquals("Mealie API error (500): server error", e.getMessage());

    wireMock.stubFor(
        post(urlEqualTo("/api/recipes"))
            .willReturn(aResponse().withStatus(300).withBody("\"tmp-x\"")));
    e = assertThrows(RuntimeException.class, () -> service.saveRecipe("{\"name\":\"Pasta\"}"));
    assertEquals("Mealie API error (300): \"tmp-x\"", e.getMessage());
    wireMock.verify(0, patchRequestedFor(anyUrl()));
  }

  @Test
  @DisplayName("saveRecipe PATCH step treats 300 as an error and deletes the stub")
  void saveRecipePatchStatus300() {
    stubEmptySearch("Pasta");
    wireMock.stubFor(
        post(urlEqualTo("/api/recipes"))
            .willReturn(aResponse().withStatus(201).withBody("\"tmp-30-pasta\"")));
    stubGetRecipe("tmp-30-pasta");
    wireMock.stubFor(
        patch(urlEqualTo("/api/recipes/tmp-30-pasta"))
            .willReturn(aResponse().withStatus(300).withBody("{\"slug\":\"pasta\"}")));
    wireMock.stubFor(
        delete(urlEqualTo("/api/recipes/tmp-30-pasta")).willReturn(aResponse().withStatus(200)));

    Exception e =
        assertThrows(RuntimeException.class, () -> service.saveRecipe("{\"name\":\"Pasta\"}"));
    assertEquals("Mealie PATCH error (300): {\"slug\":\"pasta\"}", e.getMessage());
    wireMock.verify(deleteRequestedFor(urlEqualTo("/api/recipes/tmp-30-pasta")));
  }

  @Test
  @DisplayName("saveRecipe returns the slug Mealie assigned, not one derived from the name")
  void saveRecipeUsesMealieSlug() throws Exception {
    stubEmptySearch("Pasta");
    wireMock.stubFor(
        post(urlEqualTo("/api/recipes"))
            .willReturn(aResponse().withStatus(201).withBody("\"tmp-31-pasta\"")));
    stubGetRecipe("tmp-31-pasta");
    stubPatch("tmp-31-pasta", "pasta-from-mealie");

    MealieService.SavedRecipe saved = service.saveRecipe("{\"name\":\"Pasta\"}");

    assertEquals(new MealieService.SavedRecipe("pasta-from-mealie", "Pasta"), saved);
  }

  @Test
  @DisplayName("saveRecipe omits the id when fetching the stub answers 300 or 404")
  void fetchRecipeIdNon2xxWithBody() throws Exception {
    for (int status : new int[] {300, 404}) {
      wireMock.resetAll();
      stubEmptySearch("Pasta");
      wireMock.stubFor(
          post(urlEqualTo("/api/recipes"))
              .willReturn(aResponse().withStatus(201).withBody("\"tmp-32-pasta\"")));
      wireMock.stubFor(
          get(urlEqualTo("/api/recipes/tmp-32-pasta"))
              .willReturn(
                  aResponse().withStatus(status).withBody("{\"id\":\"" + RECIPE_UUID + "\"}")));
      stubPatch("tmp-32-pasta", "pasta");

      service.saveRecipe("{\"name\":\"Pasta\"}");

      wireMock.verify(
          patchRequestedFor(urlEqualTo("/api/recipes/tmp-32-pasta"))
              .withRequestBody(notMatching(".*\"id\".*")));
    }
  }

  @Test
  @DisplayName("existingNames ignores a non-2xx answer even when it carries items")
  void existingNamesNon2xxWithItems() {
    for (int status : new int[] {300, 500}) {
      wireMock.stubFor(
          get(urlPathEqualTo("/api/recipes"))
              .willReturn(
                  aResponse().withStatus(status).withBody("{\"items\":[{\"name\":\"Pasta\"}]}")));
      assertTrue(service.existingNames("Pasta").isEmpty(), "status " + status);
    }
  }

  @Test
  @DisplayName("existingNames skips odd items but keeps the names after them")
  void existingNamesSkipsOddItems() {
    wireMock.stubFor(
        get(urlPathEqualTo("/api/recipes"))
            .withQueryParam("search", equalTo("Pasta"))
            .withQueryParam("perPage", equalTo("100"))
            .withHeader("Authorization", equalTo("Bearer test-token"))
            .willReturn(
                aResponse()
                    .withStatus(200)
                    .withBody("{\"items\":[\"not-a-map\",{\"name\":42},{\"name\":\" Pasta \"}]}")));

    assertEquals(java.util.Set.of("pasta"), service.existingNames("Pasta"));
  }

  @Test
  @DisplayName("uploadRecipeImage sends the exact multipart body; 300 counts as an error")
  void uploadRecipeImageBody() throws Exception {
    wireMock.stubFor(
        put(urlEqualTo("/api/recipes/pasta/image")).willReturn(aResponse().withStatus(200)));

    service.uploadRecipeImage("pasta", new byte[] {'P', 'N', 'G'});

    var request = wireMock.findAll(putRequestedFor(urlEqualTo("/api/recipes/pasta/image"))).get(0);
    assertEquals("Bearer test-token", request.getHeader("Authorization"));
    String boundary = request.getHeader("Content-Type").replaceFirst(".*boundary=", "");
    String expected =
        "--"
            + boundary
            + "\r\n"
            + "Content-Disposition: form-data; name=\"image\"; filename=\"recipe.png\"\r\n"
            + "Content-Type: image/png\r\n"
            + "\r\n"
            + "PNG\r\n"
            + "--"
            + boundary
            + "\r\n"
            + "Content-Disposition: form-data; name=\"extension\"\r\n"
            + "\r\n"
            + "png\r\n"
            + "--"
            + boundary
            + "--\r\n";
    assertEquals(expected, request.getBodyAsString());

    wireMock.stubFor(
        put(urlEqualTo("/api/recipes/pasta/image"))
            .willReturn(aResponse().withStatus(300).withBody("moved")));
    Exception e =
        assertThrows(
            RuntimeException.class, () -> service.uploadRecipeImage("pasta", new byte[] {1}));
    assertEquals("Mealie image upload error (300): moved", e.getMessage());
  }

  // ── absent fields are not errors ───────────────────────────────────────────

  /** The warnings MealieService logs while {@code action} runs. */
  private java.util.List<String> warningsDuring(Runnable action) {
    Logger logger = (Logger) LoggerFactory.getLogger(MealieService.class);
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    logger.addAppender(appender);
    try {
      action.run();
    } finally {
      logger.detachAppender(appender);
    }
    return appender.list.stream()
        .filter(e -> e.getLevel() == Level.WARN)
        .map(ILoggingEvent::getFormattedMessage)
        .toList();
  }

  @Test
  @DisplayName("existingNames answers a mutable set and logs nothing for an answer without items")
  void existingNamesNoItemsIsQuiet() {
    for (String body : new String[] {"{}", "{\"items\":\"none\"}", "{\"items\":null}"}) {
      wireMock.stubFor(
          get(urlPathEqualTo("/api/recipes"))
              .willReturn(aResponse().withStatus(200).withBody(body)));
      java.util.Set<String>[] names = new java.util.Set[1];
      assertEquals(
          java.util.List.of(), warningsDuring(() -> names[0] = service.existingNames("Pasta")));
      assertTrue(names[0].isEmpty());
      assertTrue(names[0].add("x"), "the set is the caller's to add to");
    }
  }

  @Test
  @DisplayName("existingNames answers a mutable set when the search fails")
  void existingNamesFailureIsMutable() {
    wireMock.stubFor(get(urlPathEqualTo("/api/recipes")).willReturn(aResponse().withStatus(500)));
    assertTrue(service.existingNames("Pasta").add("x"));
  }

  @Test
  @DisplayName("saveRecipe logs no warning for a PATCH answer without a slug")
  void saveRecipeNoSlugIsQuiet() throws Exception {
    stubEmptySearch("Pasta");
    wireMock.stubFor(
        post(urlEqualTo("/api/recipes"))
            .willReturn(aResponse().withStatus(201).withBody("\"tmp-40-pasta\"")));
    stubGetRecipe("tmp-40-pasta");
    wireMock.stubFor(
        patch(urlEqualTo("/api/recipes/tmp-40-pasta"))
            .willReturn(aResponse().withStatus(200).withBody("{}")));

    assertEquals(
        java.util.List.of(),
        warningsDuring(
            () -> {
              try {
                assertEquals("pasta", service.saveRecipe("{\"name\":\"Pasta\"}").slug());
              } catch (Exception e) {
                throw new AssertionError(e);
              }
            }));
  }

  @Test
  @DisplayName("saveRecipe logs no warning when the stub's id is not a string")
  void fetchRecipeIdNonStringIsQuiet() throws Exception {
    stubEmptySearch("Pasta");
    wireMock.stubFor(
        post(urlEqualTo("/api/recipes"))
            .willReturn(aResponse().withStatus(201).withBody("\"tmp-41-pasta\"")));
    wireMock.stubFor(
        get(urlEqualTo("/api/recipes/tmp-41-pasta"))
            .willReturn(aResponse().withStatus(200).withBody("{\"id\":42}")));
    stubPatch("tmp-41-pasta", "pasta");

    assertEquals(
        java.util.List.of(),
        warningsDuring(
            () -> {
              try {
                service.saveRecipe("{\"name\":\"Pasta\"}");
              } catch (Exception e) {
                throw new AssertionError(e);
              }
            }));
  }
}
