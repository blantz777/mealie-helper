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
    assertThat(mealie.getRecipeGatewayUrl())
        .isEqualTo("http://defiant.blantz.net:8080/ollama/ultra128");
    assertThat(mealie.getRecipeModel()).isEqualTo("gpt-oss:120b");
    assertThat(mealie.getRecipeNumCtx()).isEqualTo(32_768);
    assertThat(mealie.getRecipeThink()).isEqualTo("medium");
    assertThat(mealie.getRecipeMaxTokens()).isEqualTo(4096);
    assertThat(mealie.getVisionUrl())
        .isEqualTo("http://defiant.blantz.net:8080/v1/chat/completions");
    assertThat(mealie.getWhisperBaseUrl()).isEqualTo("http://10.0.1.247:9000");
    assertThat(mealie.getImageUrl()).isEqualTo("http://defiant.blantz.net:11435");
    assertThat(mealie.getImageModel()).isEqualTo("x/flux2-klein:4b");
  }
}
