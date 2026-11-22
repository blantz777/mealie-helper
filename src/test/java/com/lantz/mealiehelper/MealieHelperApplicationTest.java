package com.lantz.mealiehelper;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.client.RestTestClient;

@AutoConfigureRestTestClient
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MealieHelperApplicationTest {

  @DynamicPropertySource
  static void props(final DynamicPropertyRegistry registry) {
    registry.add("cluster.config", () -> "/nonexistent/cluster.properties");
  }

  @Autowired private RestTestClient http;
  @Autowired private MealieProperties mealie;

  @Test
  void servesConfigJobsAndHealth() {
    assertThat(get("/api/config")).contains("\"mealieUrl\":\"http://synology.blantz.net:9925\"");
    http.get().uri("/api/jobs/nope").exchange().expectStatus().isNotFound();
    assertThat(get("/actuator/health")).contains("UP");
  }

  private String get(final String uri) {
    return http.get().uri(uri).exchange().expectBody(String.class).returnResult().getResponseBody();
  }

  @Test
  void routerAndImageUrlsComeFromTheClusterKeys() {
    assertThat(mealie.getAnthropicUrl()).isEqualTo("http://defiant.blantz.net:8080/v1/messages");
    assertThat(mealie.getVisionUrl())
        .isEqualTo("http://defiant.blantz.net:8080/v1/chat/completions");
    assertThat(mealie.getWhisperBaseUrl()).isEqualTo("http://10.0.1.247:9000");
    assertThat(mealie.getImageUrl()).isEqualTo("http://defiant.blantz.net:11435");
    assertThat(mealie.getImageModel()).isEqualTo("x/flux2-klein:4b");
  }
}
