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
import java.time.Duration;
import java.util.List;
import net.blantz.cloudchat.CloudChatRequest;
import net.blantz.cloudchat.CloudChatResponse;
import net.blantz.cloudchat.CloudHttp;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("OllamaChat")
class OllamaChatTest {

  private static final String CHAT = "/ollama/n/api/chat";

  private WireMockServer wireMock;

  @BeforeEach
  void setUp() {
    wireMock =
        new WireMockServer(WireMockConfiguration.options().dynamicPort().bindAddress(LOOPBACK));
    wireMock.start();
    wireMock.stubFor(
        post(urlEqualTo(CHAT))
            .willReturn(okJson("{\"message\":{\"content\":\" hi \"},\"done_reason\":\"length\"}")));
  }

  @AfterEach
  void tearDown() {
    wireMock.stop();
  }

  private OllamaChat chat(String think) {
    return new OllamaChat(
        "http://" + LOOPBACK + ":" + wireMock.port() + "/ollama/n",
        8192,
        think,
        Duration.ofSeconds(5),
        new CloudHttp(new ObjectMapper()));
  }

  private static CloudChatRequest request() {
    return CloudChatRequest.of("m:1b", null, List.of(), "hello");
  }

  @Test
  @DisplayName("returns the answer stripped, with how the model stopped, under its name")
  void reply() {
    OllamaChat chat = chat("");
    assertEquals("Ollama API", chat.name());
    CloudChatResponse response = chat.send(request());
    assertEquals("hi", response.text());
    assertEquals("length", response.stopReason());
  }

  @Test
  @DisplayName("blank thinking sends no think field, and no token limit unless one is asked for")
  void defaults() {
    chat(" ").send(request());
    wireMock.verify(
        postRequestedFor(urlEqualTo(CHAT))
            .withRequestBody(notMatching(".*\"think\".*"))
            .withRequestBody(notMatching(".*num_predict.*"))
            .withRequestBody(matchingJsonPath("$.options.num_ctx", equalTo("8192")))
            .withRequestBody(matchingJsonPath("$.messages[0].content", equalTo("hello"))));
  }

  @Test
  @DisplayName("true and false are sent as booleans, a level as its word")
  void think() {
    chat("true").send(request());
    wireMock.verify(
        postRequestedFor(urlEqualTo(CHAT)).withRequestBody(containing("\"think\":true")));
    chat("false").send(request());
    wireMock.verify(
        postRequestedFor(urlEqualTo(CHAT)).withRequestBody(containing("\"think\":false")));
    chat("low").send(request().withMaxTokens(7));
    wireMock.verify(
        postRequestedFor(urlEqualTo(CHAT))
            .withRequestBody(containing("\"think\":\"low\""))
            .withRequestBody(matchingJsonPath("$.options.num_predict", equalTo("7"))));
  }
}
