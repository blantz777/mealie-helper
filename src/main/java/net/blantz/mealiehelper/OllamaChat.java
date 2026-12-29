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
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Duration;
import java.util.Map;
import net.blantz.cloudchat.CloudChatProvider;
import net.blantz.cloudchat.CloudChatRequest;
import net.blantz.cloudchat.CloudChatResponse;
import net.blantz.cloudchat.CloudHttp;

/**
 * Asks a model of the cluster directly, through the router's gateway to a node's Ollama ({@code
 * /ollama/<node>/api/chat}): the model alone, in the node's line with the chats.
 *
 * <p>The router's chat routes are not used for recipes. They run a keyword step before any model
 * that answers with a tool when the prompt reads like a request for one, and a recipe prompt
 * ("Generate a complete recipe for ...") followed by a page or caption that mentions a photo or
 * picture reads like a request to draw: the reply was then a painted picture, not a recipe.
 */
final class OllamaChat implements CloudChatProvider {

  /** Prefix of this provider's error messages, which {@link FriendlyErrors} knows. */
  static final String NAME = "Ollama API";

  private final String gatewayUrl;
  private final int numCtx;
  private final String think;
  private final Duration timeout;
  private final CloudHttp http;

  /**
   * @param gatewayUrl the router's gateway to the node ({@code .../ollama/ultra128})
   * @param numCtx the model's context window, which must be the one every other client of that
   *     model sends, or Ollama loads the model anew
   * @param think how much the model thinks before it answers: "true", "false", a level the model
   *     knows ("medium"), or blank for the model's own default
   * @param timeout how long one answer may take
   * @param http sends the request
   */
  OllamaChat(String gatewayUrl, int numCtx, String think, Duration timeout, CloudHttp http) {
    this.gatewayUrl = gatewayUrl.replaceAll("/+$", "");
    this.numCtx = numCtx;
    this.think = think.strip();
    this.timeout = timeout;
    this.http = http;
  }

  @Override
  public String name() {
    return NAME;
  }

  @Override
  public CloudChatResponse send(CloudChatRequest request) {
    ObjectNode body = http.mapper().createObjectNode();
    body.put("model", request.model()).put("stream", false);
    body.putArray("messages").addObject().put("role", "user").put("content", request.userPrompt());
    if ("true".equals(think) || "false".equals(think)) {
      body.put("think", Boolean.parseBoolean(think));
    } else if (!think.isEmpty()) {
      body.put("think", think);
    }
    ObjectNode options = body.putObject("options");
    options.put("num_ctx", numCtx);
    if (request.maxTokens() != null) {
      options.put("num_predict", request.maxTokens());
    }
    JsonNode reply = http.postJson(NAME, gatewayUrl + "/api/chat", Map.of(), body, timeout);
    return new CloudChatResponse(
        reply.path("message").path("content").asText().strip(),
        reply.path("done_reason").asText("stop"));
  }
}
