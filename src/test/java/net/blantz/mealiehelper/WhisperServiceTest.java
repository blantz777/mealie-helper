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

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("WhisperService")
class WhisperServiceTest {

  private WireMockServer wireMock;
  private WhisperService service;

  @BeforeEach
  void setUp() {
    wireMock =
        new WireMockServer(WireMockConfiguration.options().dynamicPort().bindAddress(LOOPBACK));
    wireMock.start();

    MealieProperties props = new MealieProperties();
    props.setWhisperBaseUrl("http://" + LOOPBACK + ":" + wireMock.port());

    service = new WhisperService(props);
  }

  @AfterEach
  void tearDown() {
    wireMock.stop();
  }

  @Test
  @DisplayName("transcribe success returns trimmed transcript text")
  void transcribeSuccess() throws Exception {
    wireMock.stubFor(
        post(urlPathEqualTo("/asr"))
            .willReturn(aResponse().withStatus(200).withBody("  mix flour and water  \n")));

    String transcript = service.transcribe(new byte[] {1, 2, 3}, "video.mp4");
    assertEquals("mix flour and water", transcript);
  }

  @Test
  @DisplayName("transcribe non-2xx throws RuntimeException")
  void transcribeNon2xx() {
    wireMock.stubFor(
        post(urlPathEqualTo("/asr")).willReturn(aResponse().withStatus(500).withBody("oops")));

    assertThrows(
        RuntimeException.class, () -> service.transcribe(new byte[] {1, 2, 3}, "video.mp4"));
  }

  @Test
  @DisplayName("transcribe sends the exact multipart body with the file's name")
  void transcribeBody() throws Exception {
    wireMock.stubFor(post(urlPathEqualTo("/asr")).willReturn(aResponse().withStatus(200)));

    service.transcribe(new byte[] {'A', 'V'}, "clip.mp4");

    var request = wireMock.findAll(postRequestedFor(urlPathEqualTo("/asr"))).get(0);
    String boundary = request.getHeader("Content-Type").replaceFirst(".*boundary=", "");
    assertEquals(
        "--"
            + boundary
            + "\r\n"
            + "Content-Disposition: form-data; name=\"audio_file\"; filename=\"clip.mp4\"\r\n"
            + "Content-Type: application/octet-stream\r\n"
            + "\r\n"
            + "AV\r\n"
            + "--"
            + boundary
            + "--\r\n",
        request.getBodyAsString());
  }

  @Test
  @DisplayName("transcribe treats a 300 response as an error")
  void transcribeStatus300() {
    wireMock.stubFor(
        post(urlPathEqualTo("/asr")).willReturn(aResponse().withStatus(300).withBody("moved")));

    Exception e =
        assertThrows(RuntimeException.class, () -> service.transcribe(new byte[] {1}, "v.mp4"));
    assertEquals("Whisper API error (300): moved", e.getMessage());
  }

  @org.junit.jupiter.api.Test
  void filenamesCannotBreakTheMultipartHeader() {
    org.assertj.core.api.Assertions.assertThat(WhisperService.safeFilename("a\"b\\c\r\nd.mp3"))
        .isEqualTo("a_b_c__d.mp3");
    org.assertj.core.api.Assertions.assertThat(WhisperService.safeFilename(null))
        .isEqualTo("audio");
    org.assertj.core.api.Assertions.assertThat(WhisperService.safeFilename(" ")).isEqualTo("audio");
    org.assertj.core.api.Assertions.assertThat(WhisperService.safeFilename("clip.mp4"))
        .isEqualTo("clip.mp4");
  }
}
