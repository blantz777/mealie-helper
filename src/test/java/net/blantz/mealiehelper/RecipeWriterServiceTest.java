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

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("RecipeWriterService")
class RecipeWriterServiceTest {

  private static final String CHAT = "/ollama/ultra128/api/chat";

  private static String reply(String content) {
    return "{\"message\":{\"role\":\"assistant\",\"content\":"
        + new com.fasterxml.jackson.databind.node.TextNode(content)
        + "},\"done_reason\":\"stop\"}";
  }

  private WireMockServer wireMock;
  private RecipeWriterService service;

  @BeforeEach
  void setUp() {
    wireMock =
        new WireMockServer(WireMockConfiguration.options().dynamicPort().bindAddress(LOOPBACK));
    wireMock.start();

    MealieProperties props = new MealieProperties();
    props.setRecipeGatewayUrl("http://" + LOOPBACK + ":" + wireMock.port() + "/ollama/ultra128/");
    props.setRecipeModel("gpt-oss:120b");
    props.setRecipeNumCtx(4096);
    props.setRecipeThink(" medium ");
    props.setRecipeMaxTokens(100);

    service = new RecipeWriterService(props, new ObjectMapper());
  }

  @AfterEach
  void tearDown() {
    wireMock.stop();
  }

  @Test
  @DisplayName("generateRecipeJson success returns text content from response")
  void generateRecipeJsonSuccess() throws Exception {
    String body = reply("{\"name\":\"Pasta\"}");
    wireMock.stubFor(post(urlEqualTo(CHAT)).willReturn(aResponse().withStatus(200).withBody(body)));

    String result = service.generateRecipeJson("make pasta");
    assertEquals("{\"name\":\"Pasta\"}", result);
  }

  @Test
  @DisplayName("the request names the model, its context window, thinking level and token limit")
  void requestShape() throws Exception {
    wireMock.stubFor(post(urlEqualTo(CHAT)).willReturn(okJson(reply("{\"name\":\"Pasta\"}"))));

    service.generateRecipeJson("make pasta");

    wireMock.verify(
        postRequestedFor(urlEqualTo(CHAT))
            .withRequestBody(matchingJsonPath("$.model", equalTo("gpt-oss:120b")))
            .withRequestBody(matchingJsonPath("$.stream", equalTo("false")))
            .withRequestBody(matchingJsonPath("$.think", equalTo("medium")))
            .withRequestBody(matchingJsonPath("$.options.num_ctx", equalTo("4096")))
            .withRequestBody(matchingJsonPath("$.options.num_predict", equalTo("100")))
            .withRequestBody(matchingJsonPath("$.messages[0].role", equalTo("user")))
            .withRequestBody(
                matchingJsonPath(
                    "$.messages[0].content",
                    containing("Generate a complete, detailed recipe for: make pasta")))
            .withRequestBody(matchingJsonPath("$.messages.length()", equalTo("1"))));
  }

  @Test
  @DisplayName("an empty or missing answer is an error naming how the model stopped")
  void emptyAnswer() {
    wireMock.stubFor(
        post(urlEqualTo(CHAT))
            .willReturn(okJson("{\"message\":{\"content\":\" \"},\"done_reason\":\"length\"}")));
    Exception e = assertThrows(RuntimeException.class, () -> service.generateRecipeJson("x"));
    assertTrue(e.getMessage().contains("stop_reason=length"), e.getMessage());

    wireMock.resetAll();
    wireMock.stubFor(post(urlEqualTo(CHAT)).willReturn(okJson("{}")));
    e = assertThrows(RuntimeException.class, () -> service.generateRecipeJson("x"));
    assertTrue(e.getMessage().contains("stop_reason=stop"), e.getMessage());
  }

  @Test
  @DisplayName("generateRecipeJson non-200 throws RuntimeException")
  void generateRecipeJsonNon200() {
    wireMock.stubFor(
        post(urlEqualTo(CHAT)).willReturn(aResponse().withStatus(401).withBody("unauthorized")));

    assertThrows(RuntimeException.class, () -> service.generateRecipeJson("make pasta"));
  }

  @Test
  @DisplayName("generateRecipeJson strips markdown code fences from model response")
  void generateRecipeJsonStripsMarkdownFences() throws Exception {
    String body = reply("```json\n{\"name\":\"Pasta\"}\n```");
    wireMock.stubFor(post(urlEqualTo(CHAT)).willReturn(aResponse().withStatus(200).withBody(body)));

    String result = service.generateRecipeJson("make pasta");
    assertEquals("{\"name\":\"Pasta\"}", result);
  }

  @Test
  @DisplayName("extractJson removes markdown fences")
  void extractJsonFences() {
    String input = "```json\n{\"name\":\"Pasta\"}\n```";
    assertEquals("{\"name\":\"Pasta\"}", RecipeWriterService.extractJson(input));
  }

  @Test
  @DisplayName("extractJson leaves plain JSON untouched")
  void extractJsonPlain() {
    String input = "{\"name\":\"Pasta\"}";
    assertEquals("{\"name\":\"Pasta\"}", RecipeWriterService.extractJson(input));
  }

  @Test
  @DisplayName("extractJson extracts JSON from surrounding prose")
  void extractJsonFromProse() {
    String input = "For a delicious dish, here is the recipe: {\"name\":\"Pasta\"} Enjoy!";
    assertEquals("{\"name\":\"Pasta\"}", RecipeWriterService.extractJson(input));
  }

  @Test
  @DisplayName("extractJson handles malformed fence by falling through to brace extraction")
  void extractJsonMalformedFence() {
    String input = "```json\n{\"name\":\"Pasta\"}";
    assertEquals("{\"name\":\"Pasta\"}", RecipeWriterService.extractJson(input));
  }

  @Test
  @DisplayName("extractJson cuts prose after a JSON object that starts the text")
  void extractJsonObjectAtStartThenProse() {
    assertEquals(
        "{\"name\":\"Pasta\"}",
        RecipeWriterService.extractJson("{\"name\":\"Pasta\"} Hope that helps!"));
  }

  @Test
  @DisplayName("extractJson returns trimmed text when no braces found")
  void extractJsonNoBraces() {
    String input = "  no json here  ";
    assertEquals("no json here", RecipeWriterService.extractJson(input));
  }

  @Test
  @DisplayName("extractJson falls through to brace extraction when fence has no newline")
  void extractJsonFenceNoNewline() {
    // ``` with no newline — firstNewline == -1, so fence strip is skipped
    String input = "```{\"name\":\"Pasta\"}";
    assertEquals("{\"name\":\"Pasta\"}", RecipeWriterService.extractJson(input));
  }

  @Test
  @DisplayName("extractJson strips a fence even when its content has no braces")
  void extractJsonFenceWithoutBraces() {
    assertEquals("hello", RecipeWriterService.extractJson("```text\nhello\n```"));
    // Only a leading fence is stripped.
    assertEquals("abc\nxyz```", RecipeWriterService.extractJson("abc\nxyz```"));
    // A fence that never closes is left alone.
    assertEquals("```\nhello", RecipeWriterService.extractJson("```\nhello"));
  }

  @Test
  @DisplayName("extractJson cuts trailing text after a leading object")
  void extractJsonLeadingObject() {
    assertEquals("{\"a\":1}", RecipeWriterService.extractJson("{\"a\":1} trailing words"));
  }

  @Test
  @DisplayName("extractJson returns the text when braces are missing or out of order")
  void extractJsonUnbalancedBraces() {
    assertEquals("x}y", RecipeWriterService.extractJson("x}y"));
    assertEquals("x{y", RecipeWriterService.extractJson("x{y"));
    assertEquals("}{", RecipeWriterService.extractJson("}{"));
  }

  @Test
  @DisplayName("HTTP error keeps the 'Ollama API error' prefix FriendlyErrors maps to HELPER_DOWN")
  void httpErrorPrefix() {
    wireMock.stubFor(
        post(urlEqualTo(CHAT)).willReturn(aResponse().withStatus(503).withBody("down")));
    Exception ex = assertThrows(Exception.class, () -> service.generateRecipeJson("x"));
    assertEquals(FriendlyErrors.HELPER_DOWN, FriendlyErrors.explain(ex, "fallback"));
    assertTrue(ex.getMessage().startsWith("Ollama API error"), ex.getMessage());
  }

  @Test
  @DisplayName("timeout maps to TOO_SLOW; malformed body is an error")
  void timeoutAndMalformed() {
    MealieProperties props = new MealieProperties();
    props.setRecipeGatewayUrl("http://" + LOOPBACK + ":" + wireMock.port() + "/ollama/ultra128");
    props.setRecipeTimeoutSeconds(1);
    RecipeWriterService slow = new RecipeWriterService(props, new ObjectMapper());
    wireMock.stubFor(post(urlEqualTo(CHAT)).willReturn(okJson("{}").withFixedDelay(2500)));
    Exception ex = assertThrows(Exception.class, () -> slow.generateRecipeJson("x"));
    assertEquals(FriendlyErrors.TOO_SLOW, FriendlyErrors.explain(ex, "fallback"));

    wireMock.resetAll();
    wireMock.stubFor(post(urlEqualTo(CHAT)).willReturn(okJson("not-json")));
    assertThrows(RuntimeException.class, () -> service.generateRecipeJson("x"));
  }
}
