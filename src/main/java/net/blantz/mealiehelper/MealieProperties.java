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

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Spring {@code @ConfigurationProperties} binding for all {@code mealie.*} entries in {@code
 * application.properties}.
 *
 * <p>Covers the Mealie instance connection, the model that writes recipe JSON (through the router's
 * Ollama gateway), the Whisper transcription service used for video/audio recipe imports, and the
 * {@code yt-dlp} tool used to download recipe videos from social-media links, and the {@code
 * ffmpeg} + vision-model settings used to read on-screen text from video frames, and the image-only
 * Ollama that draws recipe pictures.
 */
@ConfigurationProperties(prefix = "mealie")
// One flat binding per mealie.* key; splitting it would only scatter the config.
@SuppressWarnings({"PMD.TooManyFields", "PMD.ExcessivePublicCount"})
public class MealieProperties {

  /** Creates the properties holder; Spring populates its fields via {@code mealie.*} binding. */
  public MealieProperties() {}

  private String baseUrl = "";
  private String token = "";
  private String recipeGatewayUrl = "http://localhost:8080/ollama/ultra128";
  private String recipeModel = "gpt-oss:120b";
  private int recipeNumCtx = 32_768;
  private String recipeThink = "medium";
  private int recipeMaxTokens = 4096;
  private long recipeTimeoutSeconds = 300;
  private String whisperBaseUrl = "";
  private String ytDlpPath = "yt-dlp";
  private long ytDlpTimeoutSeconds = 300;
  private String ffmpegPath = "ffmpeg";
  private long ffmpegTimeoutSeconds = 120;
  private String visionUrl = "http://localhost:8080/v1/chat/completions";
  private String visionModel = "vision";
  private long visionTimeoutSeconds = 180;
  private int maxFrames = 60;
  private int framesPerBatch = 10;
  private String imageUrl = "";
  private String imageModel = "";
  private long imageTimeoutSeconds = 300;
  private int imageWidth;
  private int imageHeight;

  /**
   * Base URL of the Mealie instance.
   *
   * @return the configured Mealie base URL
   */
  public String getBaseUrl() {
    return baseUrl;
  }

  /**
   * Sets the base URL of the Mealie instance.
   *
   * @param baseUrl the Mealie base URL
   */
  public void setBaseUrl(String baseUrl) {
    this.baseUrl = baseUrl;
  }

  /**
   * API token used to authenticate against the Mealie instance.
   *
   * @return the configured Mealie API token
   */
  public String getToken() {
    return token;
  }

  /**
   * Sets the API token used to authenticate against the Mealie instance.
   *
   * @param token the Mealie API token
   */
  public void setToken(String token) {
    this.token = token;
  }

  /**
   * The router's gateway to the Ollama node whose model writes recipes ({@code .../ollama/<node>}).
   *
   * @return the configured gateway URL
   */
  public String getRecipeGatewayUrl() {
    return recipeGatewayUrl;
  }

  /**
   * Sets the router's gateway to the Ollama node whose model writes recipes.
   *
   * @param recipeGatewayUrl the gateway URL
   */
  public void setRecipeGatewayUrl(String recipeGatewayUrl) {
    this.recipeGatewayUrl = recipeGatewayUrl;
  }

  /**
   * The Ollama model that writes recipes (a real model name, not a router alias).
   *
   * @return the configured model name
   */
  public String getRecipeModel() {
    return recipeModel;
  }

  /**
   * Sets the Ollama model that writes recipes.
   *
   * @param recipeModel the model name
   */
  public void setRecipeModel(String recipeModel) {
    this.recipeModel = recipeModel;
  }

  /**
   * The model's context window. It must be the one every other client of that model sends, or
   * Ollama loads the model anew.
   *
   * @return the configured context window in tokens
   */
  public int getRecipeNumCtx() {
    return recipeNumCtx;
  }

  /**
   * Sets the model's context window.
   *
   * @param recipeNumCtx the context window in tokens
   */
  public void setRecipeNumCtx(int recipeNumCtx) {
    this.recipeNumCtx = recipeNumCtx;
  }

  /**
   * How much the model thinks before it answers: "true", "false", a level the model knows ("low",
   * "medium"), or blank for the model's own default.
   *
   * @return the configured thinking setting
   */
  public String getRecipeThink() {
    return recipeThink;
  }

  /**
   * Sets how much the model thinks before it answers.
   *
   * @param recipeThink "true", "false", a level, or blank
   */
  public void setRecipeThink(String recipeThink) {
    this.recipeThink = recipeThink;
  }

  /**
   * Maximum tokens requested per recipe-generation call.
   *
   * @return the configured max-tokens value
   */
  public int getRecipeMaxTokens() {
    return recipeMaxTokens;
  }

  /**
   * Sets the maximum tokens requested per recipe-generation call.
   *
   * @param recipeMaxTokens the max-tokens value
   */
  public void setRecipeMaxTokens(int recipeMaxTokens) {
    this.recipeMaxTokens = recipeMaxTokens;
  }

  /**
   * Maximum seconds to wait for a recipe-generation response. Long video transcripts sent to a
   * reasoning model can take several minutes.
   *
   * @return the configured recipe-generation timeout in seconds
   */
  public long getRecipeTimeoutSeconds() {
    return recipeTimeoutSeconds;
  }

  /**
   * Sets the maximum seconds to wait for a recipe-generation response.
   *
   * @param recipeTimeoutSeconds the recipe-generation timeout in seconds
   */
  public void setRecipeTimeoutSeconds(long recipeTimeoutSeconds) {
    this.recipeTimeoutSeconds = recipeTimeoutSeconds;
  }

  /**
   * Base URL of the Whisper ASR webservice used to transcribe recipe videos/audio.
   *
   * @return the configured Whisper base URL
   */
  public String getWhisperBaseUrl() {
    return whisperBaseUrl;
  }

  /**
   * Sets the base URL of the Whisper ASR webservice used to transcribe recipe videos/audio.
   *
   * @param whisperBaseUrl the Whisper base URL
   */
  public void setWhisperBaseUrl(String whisperBaseUrl) {
    this.whisperBaseUrl = whisperBaseUrl;
  }

  /**
   * Path to the {@code yt-dlp} executable used to download videos from links.
   *
   * @return the configured yt-dlp path
   */
  public String getYtDlpPath() {
    return ytDlpPath;
  }

  /**
   * Sets the path to the {@code yt-dlp} executable used to download videos from links.
   *
   * @param ytDlpPath the yt-dlp path
   */
  public void setYtDlpPath(String ytDlpPath) {
    this.ytDlpPath = ytDlpPath;
  }

  /**
   * Maximum seconds a single yt-dlp download may run before it is killed.
   *
   * @return the configured yt-dlp timeout in seconds
   */
  public long getYtDlpTimeoutSeconds() {
    return ytDlpTimeoutSeconds;
  }

  /**
   * Sets the maximum seconds a single yt-dlp download may run before it is killed.
   *
   * @param ytDlpTimeoutSeconds the yt-dlp timeout in seconds
   */
  public void setYtDlpTimeoutSeconds(long ytDlpTimeoutSeconds) {
    this.ytDlpTimeoutSeconds = ytDlpTimeoutSeconds;
  }

  /**
   * Path to the {@code ffmpeg} executable used to sample frames from recipe videos.
   *
   * @return the configured ffmpeg path
   */
  public String getFfmpegPath() {
    return ffmpegPath;
  }

  /**
   * Sets the path to the {@code ffmpeg} executable used to sample frames from recipe videos.
   *
   * @param ffmpegPath the ffmpeg path
   */
  public void setFfmpegPath(String ffmpegPath) {
    this.ffmpegPath = ffmpegPath;
  }

  /**
   * Maximum seconds a single ffmpeg run may take before it is killed.
   *
   * @return the configured ffmpeg timeout in seconds
   */
  public long getFfmpegTimeoutSeconds() {
    return ffmpegTimeoutSeconds;
  }

  /**
   * Sets the maximum seconds a single ffmpeg run may take before it is killed.
   *
   * @param ffmpegTimeoutSeconds the ffmpeg timeout in seconds
   */
  public void setFfmpegTimeoutSeconds(long ffmpegTimeoutSeconds) {
    this.ffmpegTimeoutSeconds = ffmpegTimeoutSeconds;
  }

  /**
   * URL of the OpenAI-compatible endpoint used to read on-screen text from video frames.
   *
   * @return the configured vision endpoint URL
   */
  public String getVisionUrl() {
    return visionUrl;
  }

  /**
   * Sets the uRL of the OpenAI-compatible endpoint used to read on-screen text from video frames.
   *
   * @param visionUrl the vision endpoint URL
   */
  public void setVisionUrl(String visionUrl) {
    this.visionUrl = visionUrl;
  }

  /**
   * Model name (or router alias) used to read video frames.
   *
   * @return the configured vision model name or router alias
   */
  public String getVisionModel() {
    return visionModel;
  }

  /**
   * Sets the model name (or router alias) used to read video frames.
   *
   * @param visionModel the vision model name or router alias
   */
  public void setVisionModel(String visionModel) {
    this.visionModel = visionModel;
  }

  /**
   * Maximum seconds to wait for one batch of frames from the vision model.
   *
   * @return the configured vision timeout in seconds
   */
  public long getVisionTimeoutSeconds() {
    return visionTimeoutSeconds;
  }

  /**
   * Sets the maximum seconds to wait for one batch of frames from the vision model.
   *
   * @param visionTimeoutSeconds the vision timeout in seconds
   */
  public void setVisionTimeoutSeconds(long visionTimeoutSeconds) {
    this.visionTimeoutSeconds = visionTimeoutSeconds;
  }

  /**
   * Maximum frames sampled from one video (at most one per second).
   *
   * @return the configured maximum frame count
   */
  public int getMaxFrames() {
    return maxFrames;
  }

  /**
   * Sets the maximum frames sampled from one video (at most one per second).
   *
   * @param maxFrames the maximum frame count
   */
  public void setMaxFrames(int maxFrames) {
    this.maxFrames = maxFrames;
  }

  /**
   * Frames sent to the vision model per request.
   *
   * @return the configured frames per vision request
   */
  public int getFramesPerBatch() {
    return framesPerBatch;
  }

  /**
   * Sets the frames sent to the vision model per request.
   *
   * @param framesPerBatch the frames per vision request
   */
  public void setFramesPerBatch(int framesPerBatch) {
    this.framesPerBatch = framesPerBatch;
  }

  /**
   * Base URL of the Ollama instance that serves the image model (its {@code /api/generate}).
   *
   * @return the configured image Ollama base URL
   */
  public String getImageUrl() {
    return imageUrl;
  }

  /**
   * Sets the base URL of the Ollama instance that serves the image model.
   *
   * @param imageUrl the image Ollama base URL
   */
  public void setImageUrl(String imageUrl) {
    this.imageUrl = imageUrl;
  }

  /**
   * Image-generation model used for recipe pictures.
   *
   * @return the configured image model
   */
  public String getImageModel() {
    return imageModel;
  }

  /**
   * Sets the image-generation model used for recipe pictures.
   *
   * @param imageModel the image model
   */
  public void setImageModel(String imageModel) {
    this.imageModel = imageModel;
  }

  /**
   * Maximum seconds to wait for one picture.
   *
   * @return the configured image timeout in seconds
   */
  public long getImageTimeoutSeconds() {
    return imageTimeoutSeconds;
  }

  /**
   * Sets the maximum seconds to wait for one picture.
   *
   * @param imageTimeoutSeconds the image timeout in seconds
   */
  public void setImageTimeoutSeconds(long imageTimeoutSeconds) {
    this.imageTimeoutSeconds = imageTimeoutSeconds;
  }

  /**
   * Picture width in pixels; {@code 0} keeps the model's default.
   *
   * @return the configured width
   */
  public int getImageWidth() {
    return imageWidth;
  }

  /**
   * Sets the picture width in pixels ({@code 0} keeps the model's default).
   *
   * @param imageWidth the width
   */
  public void setImageWidth(int imageWidth) {
    this.imageWidth = imageWidth;
  }

  /**
   * Picture height in pixels; {@code 0} keeps the model's default.
   *
   * @return the configured height
   */
  public int getImageHeight() {
    return imageHeight;
  }

  /**
   * Sets the picture height in pixels ({@code 0} keeps the model's default).
   *
   * @param imageHeight the height
   */
  public void setImageHeight(int imageHeight) {
    this.imageHeight = imageHeight;
  }
}
