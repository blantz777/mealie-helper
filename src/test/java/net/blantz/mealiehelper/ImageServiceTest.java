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
import java.util.Base64;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("ImageService")
class ImageServiceTest {

  private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G'};
  private static final String B64 = Base64.getEncoder().encodeToString(PNG);

  private WireMockServer wireMock;
  private MealieProperties props;
  private ImageService service;

  @BeforeEach
  void setUp() {
    wireMock =
        new WireMockServer(WireMockConfiguration.options().dynamicPort().bindAddress(LOOPBACK));
    wireMock.start();
    props = new MealieProperties();
    props.setImageUrl("http://" + LOOPBACK + ":" + wireMock.port() + "/");
    props.setImageModel("flux");
    service = new ImageService(props, new ObjectMapper());
  }

  @AfterEach
  void tearDown() {
    wireMock.stop();
  }

  private void reply(String body) {
    wireMock.stubFor(post(urlEqualTo("/api/generate")).willReturn(okJson(body)));
  }

  @Test
  @DisplayName("sends model, prompt and stream:false with no size options by default")
  void defaultRequest() throws Exception {
    reply("{\"image\":\"" + B64 + "\"}");

    assertArrayEquals(PNG, service.generatePng("a pie"));
    wireMock.verify(
        postRequestedFor(urlEqualTo("/api/generate"))
            .withRequestBody(matchingJsonPath("$.model", equalTo("flux")))
            .withRequestBody(matchingJsonPath("$.prompt", equalTo("a pie")))
            .withRequestBody(matchingJsonPath("$.stream", equalTo("false")))
            .withRequestBody(notMatching(".*options.*")));
  }

  @Test
  @DisplayName("width and height go in options; each only when set")
  void sizeOptions() throws Exception {
    reply("{\"image\":\"" + B64 + "\"}");
    props.setImageWidth(512);
    service.generatePng("w");
    wireMock.verify(
        postRequestedFor(urlEqualTo("/api/generate"))
            .withRequestBody(matchingJsonPath("$.options.width", equalTo("512")))
            .withRequestBody(notMatching(".*height.*")));

    wireMock.resetRequests();
    props.setImageWidth(0);
    props.setImageHeight(384);
    service.generatePng("h");
    wireMock.verify(
        postRequestedFor(urlEqualTo("/api/generate"))
            .withRequestBody(matchingJsonPath("$.options.height", equalTo("384")))
            .withRequestBody(notMatching(".*width.*")));
  }

  @Test
  @DisplayName("falls back to the response field and strips a data: URL prefix")
  void responseFieldAndDataUrl() throws Exception {
    reply("{\"response\":\"data:image/png;base64," + B64 + "\"}");
    assertArrayEquals(PNG, service.generatePng("x"));
  }

  @Test
  @DisplayName("a reply without image data is an error naming the model")
  void noImage() {
    reply("{\"response\":\"  \"}");
    Exception e = assertThrows(IllegalStateException.class, () -> service.generatePng("x"));
    assertTrue(e.getMessage().contains("flux"));
  }

  @Test
  @DisplayName("a non-200 status is an Image API error")
  void httpError() {
    wireMock.stubFor(
        post(urlEqualTo("/api/generate")).willReturn(aResponse().withStatus(500).withBody("boom")));
    Exception e = assertThrows(IllegalStateException.class, () -> service.generatePng("x"));
    assertEquals("Image API error (500): boom", e.getMessage());
    assertEquals(
        RecipeController.IMAGE_FAILED, FriendlyErrors.explain(e, RecipeController.IMAGE_FAILED));
  }
}
