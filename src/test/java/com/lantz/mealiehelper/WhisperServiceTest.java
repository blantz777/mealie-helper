package com.lantz.mealiehelper;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static com.lantz.mealiehelper.TestNet.LOOPBACK;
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
