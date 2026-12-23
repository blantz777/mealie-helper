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

@DisplayName("RecipeAnthropicService")
class RecipeAnthropicServiceTest {

  private WireMockServer wireMock;
  private RecipeAnthropicService service;

  @BeforeEach
  void setUp() {
    wireMock =
        new WireMockServer(WireMockConfiguration.options().dynamicPort().bindAddress(LOOPBACK));
    wireMock.start();

    MealieProperties props = new MealieProperties();
    props.setAnthropicUrl("http://" + LOOPBACK + ":" + wireMock.port() + "/v1/messages");
    props.setAnthropicApiKey("test-key");
    props.setAnthropicModel("brainiac");
    props.setAnthropicMaxTokens(100);

    service = new RecipeAnthropicService(props, new ObjectMapper());
  }

  @AfterEach
  void tearDown() {
    wireMock.stop();
  }

  @Test
  @DisplayName("generateRecipeJson success returns text content from response")
  void generateRecipeJsonSuccess() throws Exception {
    String body =
        """
        {
          "content": [
            {"type": "text", "text": "{\\"name\\":\\"Pasta\\"}"}
          ]
        }
        """;
    wireMock.stubFor(
        post(urlEqualTo("/v1/messages")).willReturn(aResponse().withStatus(200).withBody(body)));

    String result = service.generateRecipeJson("make pasta");
    assertEquals("{\"name\":\"Pasta\"}", result);
  }

  @Test
  @DisplayName("generateRecipeJson non-200 throws RuntimeException")
  void generateRecipeJsonNon200() {
    wireMock.stubFor(
        post(urlEqualTo("/v1/messages"))
            .willReturn(aResponse().withStatus(401).withBody("unauthorized")));

    assertThrows(RuntimeException.class, () -> service.generateRecipeJson("make pasta"));
  }

  @Test
  @DisplayName("generateRecipeJson empty content array throws RuntimeException")
  void generateRecipeJsonEmptyContent() {
    wireMock.stubFor(
        post(urlEqualTo("/v1/messages"))
            .willReturn(aResponse().withStatus(200).withBody("{\"content\":[]}")));

    assertThrows(RuntimeException.class, () -> service.generateRecipeJson("make pasta"));
  }

  @Test
  @DisplayName("generateRecipeJson null content throws RuntimeException")
  void generateRecipeJsonNullContent() {
    wireMock.stubFor(
        post(urlEqualTo("/v1/messages"))
            .willReturn(aResponse().withStatus(200).withBody("{\"id\":\"msg_123\"}")));

    assertThrows(RuntimeException.class, () -> service.generateRecipeJson("make pasta"));
  }

  @Test
  @DisplayName("generateRecipeJson with no text block throws RuntimeException")
  void generateRecipeJsonNoTextBlock() {
    String body =
        """
        {
          "content": [
            {"type": "tool_use", "id": "tool_1", "name": "fn", "input": {}}
          ]
        }
        """;
    wireMock.stubFor(
        post(urlEqualTo("/v1/messages")).willReturn(aResponse().withStatus(200).withBody(body)));

    assertThrows(RuntimeException.class, () -> service.generateRecipeJson("make pasta"));
  }

  @Test
  @DisplayName("generateRecipeJson strips markdown code fences from model response")
  void generateRecipeJsonStripsMarkdownFences() throws Exception {
    String body =
        """
        {
          "content": [
            {"type": "text", "text": "```json\\n{\\"name\\":\\"Pasta\\"}\\n```"}
          ]
        }
        """;
    wireMock.stubFor(
        post(urlEqualTo("/v1/messages")).willReturn(aResponse().withStatus(200).withBody(body)));

    String result = service.generateRecipeJson("make pasta");
    assertEquals("{\"name\":\"Pasta\"}", result);
  }

  @Test
  @DisplayName("extractJson removes markdown fences")
  void extractJsonFences() {
    String input = "```json\n{\"name\":\"Pasta\"}\n```";
    assertEquals("{\"name\":\"Pasta\"}", RecipeAnthropicService.extractJson(input));
  }

  @Test
  @DisplayName("extractJson leaves plain JSON untouched")
  void extractJsonPlain() {
    String input = "{\"name\":\"Pasta\"}";
    assertEquals("{\"name\":\"Pasta\"}", RecipeAnthropicService.extractJson(input));
  }

  @Test
  @DisplayName("extractJson extracts JSON from surrounding prose")
  void extractJsonFromProse() {
    String input = "For a delicious dish, here is the recipe: {\"name\":\"Pasta\"} Enjoy!";
    assertEquals("{\"name\":\"Pasta\"}", RecipeAnthropicService.extractJson(input));
  }

  @Test
  @DisplayName("extractJson handles malformed fence by falling through to brace extraction")
  void extractJsonMalformedFence() {
    String input = "```json\n{\"name\":\"Pasta\"}";
    assertEquals("{\"name\":\"Pasta\"}", RecipeAnthropicService.extractJson(input));
  }

  @Test
  @DisplayName("extractJson cuts prose after a JSON object that starts the text")
  void extractJsonObjectAtStartThenProse() {
    assertEquals(
        "{\"name\":\"Pasta\"}",
        RecipeAnthropicService.extractJson("{\"name\":\"Pasta\"} Hope that helps!"));
  }

  @Test
  @DisplayName("extractJson returns trimmed text when no braces found")
  void extractJsonNoBraces() {
    String input = "  no json here  ";
    assertEquals("no json here", RecipeAnthropicService.extractJson(input));
  }

  @Test
  @DisplayName("extractJson falls through to brace extraction when fence has no newline")
  void extractJsonFenceNoNewline() {
    // ``` with no newline — firstNewline == -1, so fence strip is skipped
    String input = "```{\"name\":\"Pasta\"}";
    assertEquals("{\"name\":\"Pasta\"}", RecipeAnthropicService.extractJson(input));
  }

  @Test
  @DisplayName("extractJson strips a fence even when its content has no braces")
  void extractJsonFenceWithoutBraces() {
    assertEquals("hello", RecipeAnthropicService.extractJson("```text\nhello\n```"));
    // Only a leading fence is stripped.
    assertEquals("abc\nxyz```", RecipeAnthropicService.extractJson("abc\nxyz```"));
    // A fence that never closes is left alone.
    assertEquals("```\nhello", RecipeAnthropicService.extractJson("```\nhello"));
  }

  @Test
  @DisplayName("extractJson cuts trailing text after a leading object")
  void extractJsonLeadingObject() {
    assertEquals("{\"a\":1}", RecipeAnthropicService.extractJson("{\"a\":1} trailing words"));
  }

  @Test
  @DisplayName("extractJson returns the text when braces are missing or out of order")
  void extractJsonUnbalancedBraces() {
    assertEquals("x}y", RecipeAnthropicService.extractJson("x}y"));
    assertEquals("x{y", RecipeAnthropicService.extractJson("x{y"));
    assertEquals("}{", RecipeAnthropicService.extractJson("}{"));
  }

  @Test
  @DisplayName(
      "HTTP error keeps the 'Anthropic API error' prefix FriendlyErrors maps to HELPER_DOWN")
  void httpErrorPrefix() {
    wireMock.stubFor(
        post(urlEqualTo("/v1/messages")).willReturn(aResponse().withStatus(503).withBody("down")));
    Exception ex = assertThrows(Exception.class, () -> service.generateRecipeJson("x"));
    assertEquals(FriendlyErrors.HELPER_DOWN, FriendlyErrors.explain(ex, "fallback"));
  }

  @Test
  @DisplayName("timeout maps to TOO_SLOW; malformed body is an error")
  void timeoutAndMalformed() {
    MealieProperties props = new MealieProperties();
    props.setAnthropicUrl("http://" + LOOPBACK + ":" + wireMock.port() + "/v1/messages");
    props.setAnthropicTimeoutSeconds(1);
    RecipeAnthropicService slow = new RecipeAnthropicService(props, new ObjectMapper());
    wireMock.stubFor(
        post(urlEqualTo("/v1/messages")).willReturn(okJson("{}").withFixedDelay(2500)));
    Exception ex = assertThrows(Exception.class, () -> slow.generateRecipeJson("x"));
    assertEquals(FriendlyErrors.TOO_SLOW, FriendlyErrors.explain(ex, "fallback"));

    wireMock.resetAll();
    wireMock.stubFor(post(urlEqualTo("/v1/messages")).willReturn(okJson("not-json")));
    assertThrows(RuntimeException.class, () -> service.generateRecipeJson("x"));
  }
}
