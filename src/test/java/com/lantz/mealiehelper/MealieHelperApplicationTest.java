package com.lantz.mealiehelper;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class MealieHelperApplicationTest {

  @DynamicPropertySource
  static void props(final DynamicPropertyRegistry registry) {
    registry.add("cluster.config", () -> "/nonexistent/cluster.properties");
  }

  @Autowired private TestRestTemplate http;
  @Autowired private MealieProperties mealie;

  @Test
  void servesConfigJobsAndHealth() {
    assertThat(http.getForObject("/api/config", String.class))
        .contains("\"mealieUrl\":\"http://synology.blantz.net:9925\"");
    assertThat(http.getForEntity("/api/jobs/nope", String.class).getStatusCode().value())
        .isEqualTo(404);
    assertThat(http.getForObject("/actuator/health", String.class)).contains("UP");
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
