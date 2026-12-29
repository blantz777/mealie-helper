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

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("MealieProperties")
class MealiePropertiesTest {

  @Test
  @DisplayName("recipe model settings default to the cluster's strong model and round-trip")
  void recipeModelSettings() {
    MealieProperties props = new MealieProperties();
    assertEquals("http://localhost:8080/ollama/ultra128", props.getRecipeGatewayUrl());
    assertEquals("gpt-oss:120b", props.getRecipeModel());
    assertEquals(32_768, props.getRecipeNumCtx());
    assertEquals("medium", props.getRecipeThink());
    props.setRecipeGatewayUrl("http://other:9090/ollama/x");
    props.setRecipeModel("other:1b");
    props.setRecipeNumCtx(8192);
    props.setRecipeThink("low");
    assertEquals("http://other:9090/ollama/x", props.getRecipeGatewayUrl());
    assertEquals("other:1b", props.getRecipeModel());
    assertEquals(8192, props.getRecipeNumCtx());
    assertEquals("low", props.getRecipeThink());
  }

  @Test
  @DisplayName("default recipeMaxTokens is 4096")
  void defaultRecipeMaxTokens() {
    assertEquals(4096, new MealieProperties().getRecipeMaxTokens());
  }

  @Test
  @DisplayName("baseUrl getter/setter round-trips")
  void baseUrl() {
    MealieProperties props = new MealieProperties();
    props.setBaseUrl("http://mealie.local");
    assertEquals("http://mealie.local", props.getBaseUrl());
  }

  @Test
  @DisplayName("token getter/setter round-trips")
  void token() {
    MealieProperties props = new MealieProperties();
    props.setToken("my-token");
    assertEquals("my-token", props.getToken());
  }

  @Test
  @DisplayName("recipeMaxTokens getter/setter round-trips")
  void recipeMaxTokens() {
    MealieProperties props = new MealieProperties();
    props.setRecipeMaxTokens(4096);
    assertEquals(4096, props.getRecipeMaxTokens());
  }

  @Test
  @DisplayName("ytDlpPath defaults to yt-dlp and round-trips")
  void ytDlpPath() {
    MealieProperties props = new MealieProperties();
    assertEquals("yt-dlp", props.getYtDlpPath());
    props.setYtDlpPath("/opt/homebrew/bin/yt-dlp");
    assertEquals("/opt/homebrew/bin/yt-dlp", props.getYtDlpPath());
  }

  @Test
  @DisplayName("ytDlpTimeoutSeconds defaults to 300 and round-trips")
  void ytDlpTimeoutSeconds() {
    MealieProperties props = new MealieProperties();
    assertEquals(300, props.getYtDlpTimeoutSeconds());
    props.setYtDlpTimeoutSeconds(60);
    assertEquals(60, props.getYtDlpTimeoutSeconds());
  }

  @Test
  @DisplayName("recipeTimeoutSeconds defaults to 300 and round-trips")
  void recipeTimeoutSeconds() {
    MealieProperties props = new MealieProperties();
    assertEquals(300, props.getRecipeTimeoutSeconds());
    props.setRecipeTimeoutSeconds(600);
    assertEquals(600, props.getRecipeTimeoutSeconds());
  }

  @Test
  @DisplayName("frame/vision properties have sensible defaults and round-trip")
  void frameAndVisionProperties() {
    MealieProperties props = new MealieProperties();
    assertEquals("ffmpeg", props.getFfmpegPath());
    assertEquals(120, props.getFfmpegTimeoutSeconds());
    assertEquals("http://localhost:8080/v1/chat/completions", props.getVisionUrl());
    assertEquals("vision", props.getVisionModel());
    assertEquals(180, props.getVisionTimeoutSeconds());
    assertEquals(60, props.getMaxFrames());
    assertEquals(10, props.getFramesPerBatch());

    props.setFfmpegPath("/opt/homebrew/bin/ffmpeg");
    props.setFfmpegTimeoutSeconds(30);
    props.setVisionUrl("http://x/v1/chat/completions");
    props.setVisionModel("qwen");
    props.setVisionTimeoutSeconds(60);
    props.setMaxFrames(20);
    props.setFramesPerBatch(5);
    assertEquals("/opt/homebrew/bin/ffmpeg", props.getFfmpegPath());
    assertEquals(30, props.getFfmpegTimeoutSeconds());
    assertEquals("http://x/v1/chat/completions", props.getVisionUrl());
    assertEquals("qwen", props.getVisionModel());
    assertEquals(60, props.getVisionTimeoutSeconds());
    assertEquals(20, props.getMaxFrames());
    assertEquals(5, props.getFramesPerBatch());
  }

  @Test
  @DisplayName("image settings round-trip; size defaults to the model's own, timeout to 300 s")
  void imageSettings() {
    MealieProperties props = new MealieProperties();
    assertEquals(0, props.getImageWidth());
    assertEquals(0, props.getImageHeight());
    assertEquals(300, props.getImageTimeoutSeconds());
    props.setImageUrl("http://img:11435");
    props.setImageModel("flux");
    props.setImageTimeoutSeconds(5);
    props.setImageWidth(512);
    props.setImageHeight(384);
    assertEquals("http://img:11435", props.getImageUrl());
    assertEquals("flux", props.getImageModel());
    assertEquals(5, props.getImageTimeoutSeconds());
    assertEquals(512, props.getImageWidth());
    assertEquals(384, props.getImageHeight());
  }
}
