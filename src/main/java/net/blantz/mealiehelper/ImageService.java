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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpClient.Version;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Draws recipe pictures on the cluster's image-only Ollama ({@code cluster.ollama.image.url}, model
 * {@code cluster.model.image}) through its public {@code /api/generate} API, and returns the PNG
 * bytes.
 *
 * <p>Called directly rather than through the router's {@code generate_image} MCP tool: that tool
 * answers with text naming a URL on the router and saves the file on the router's disk, so using it
 * would tie this service to the router's MCP envelope, its result wording and its image folder. The
 * recipe prompt ({@link RecipeController#buildImagePrompt}) already spells out the style, so the
 * router's prompt enhancement is not needed.
 */
@Service
public class ImageService {

  private static final Logger log = LoggerFactory.getLogger(ImageService.class);

  private final MealieProperties props;
  private final ObjectMapper objectMapper;
  // HTTP/1.1: Ollama's HTTP/2 handling has dropped large image responses (see the router's
  // GenerateImageTool).
  private final HttpClient http =
      HttpClient.newBuilder()
          .connectTimeout(Duration.ofSeconds(10))
          .version(Version.HTTP_1_1)
          .build();

  /**
   * Creates the service.
   *
   * @param props image Ollama URL, model, size and timeout, bound from {@code mealie.image-*}
   * @param objectMapper shared Jackson mapper
   */
  public ImageService(MealieProperties props, ObjectMapper objectMapper) {
    this.props = props;
    this.objectMapper = objectMapper;
  }

  /**
   * Generates one picture.
   *
   * @param prompt the picture description
   * @return the PNG bytes
   * @throws Exception if the call fails, Ollama answers with a non-200 status, or the reply holds
   *     no image
   */
  public byte[] generatePng(String prompt) throws Exception {
    ObjectNode body = objectMapper.createObjectNode();
    body.put("model", props.getImageModel());
    body.put("prompt", prompt);
    body.put("stream", false);
    if (props.getImageWidth() > 0 || props.getImageHeight() > 0) {
      ObjectNode options = body.putObject("options");
      if (props.getImageWidth() > 0) {
        options.put("width", props.getImageWidth());
      }
      if (props.getImageHeight() > 0) {
        options.put("height", props.getImageHeight());
      }
    }
    HttpRequest request =
        HttpRequest.newBuilder()
            .uri(URI.create(props.getImageUrl().replaceAll("/+$", "") + "/api/generate"))
            .header("Content-Type", "application/json; charset=utf-8")
            .timeout(Duration.ofSeconds(props.getImageTimeoutSeconds()))
            .POST(
                HttpRequest.BodyPublishers.ofString(
                    objectMapper.writeValueAsString(body), StandardCharsets.UTF_8))
            .build();
    HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
    if (response.statusCode() != 200) {
      throw new IllegalStateException(
          "Image API error (" + response.statusCode() + "): " + response.body());
    }
    JsonNode reply = objectMapper.readTree(response.body());
    // Image models answer in "image"; older builds put the base64 data in "response".
    String data = reply.path("image").asText("").strip();
    if (data.isEmpty()) {
      data = reply.path("response").asText("").strip();
    }
    if (data.isEmpty()) {
      throw new IllegalStateException(
          "Image API error: no image in the reply; is "
              + props.getImageModel()
              + " an image model?");
    }
    data = data.substring(data.indexOf(',') + 1); // drops a data: URL prefix; no comma keeps all
    byte[] png = Base64.getDecoder().decode(data);
    log.info("ImageService: {} drew {} bytes", props.getImageModel(), png.length);
    return png;
  }
}
