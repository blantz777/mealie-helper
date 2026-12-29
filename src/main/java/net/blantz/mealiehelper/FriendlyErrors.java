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

import java.net.ConnectException;
import java.net.http.HttpTimeoutException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Turns technical failures (yt-dlp output, HTTP errors, timeouts) into plain sentences for the
 * recipe page, which is used by people who should never see a stack trace. The original message is
 * kept alongside as {@code detail} for the page's Advanced view.
 */
final class FriendlyErrors {

  static final String PRIVATE_POST =
      "This post is private, or Facebook wouldn't share it, so it can't be imported. If you can,"
          + " save the video to your phone and upload the file instead.";
  static final String NOT_A_VIDEO =
      "That link isn't a video we can open. Use the Share button on the video, tap Copy link,"
          + " and paste that.";
  static final String TOO_SLOW = "This took too long. Please try again in a few minutes.";
  static final String NO_RECIPE =
      "We couldn't find a recipe in this video. Nothing was said or written on screen.";
  static final String NO_RECIPE_TEXT =
      "We couldn't find any recipe text in that. If it's a scan or a photo, the words can't be"
          + " read yet.";
  static final String NOT_A_PDF = "That file isn't a PDF we can open. Please try a different one.";
  static final String HELPER_DOWN =
      "The recipe helper isn't responding right now. Please try again in a few minutes.";
  static final String COOKBOOK_DOWN =
      "We couldn't reach your Mealie cookbook. Please try again in a few minutes.";
  static final String NEEDS_NAME = "Please give the recipe a name before saving.";

  private FriendlyErrors() {}

  /**
   * Builds the JSON error body for a failed request.
   *
   * @param e the failure
   * @param fallback the sentence to show when no specific explanation applies
   * @return {@code {"error": <plain sentence>, "detail": <original message>}}
   */
  static Map<String, Object> body(Throwable e, String fallback) {
    Map<String, Object> body = new HashMap<>();
    body.put("error", explain(e, fallback));
    body.put("detail", detail(e));
    return body;
  }

  /**
   * The original, technical message of {@code e} (or its class name when it has none).
   *
   * @param e the failure
   * @return the message for logs and the Advanced view
   */
  static String detail(Throwable e) {
    return e.getMessage() != null ? e.getMessage() : e.toString();
  }

  /**
   * A plain-language explanation of {@code e}.
   *
   * @param e the failure
   * @param fallback the sentence to use when nothing more specific matches
   * @return a sentence suitable for a non-technical reader
   */
  static String explain(Throwable e, String fallback) {
    String msg = detail(e).toLowerCase(Locale.ROOT);
    if (msg.contains("yt-dlp")) {
      if (msg.contains("unsupported url")) {
        return NOT_A_VIDEO;
      }
      if (msg.contains("timed out")) {
        return TOO_SLOW;
      }
      return PRIVATE_POST;
    }
    if (e instanceof IllegalArgumentException && msg.contains("http(s)")
        || msg.startsWith("invalid url")) {
      return NOT_A_VIDEO;
    }
    if (msg.startsWith("no speech")) {
      return NO_RECIPE;
    }
    if (msg.startsWith("no recipe text")) {
      return NO_RECIPE_TEXT;
    }
    if (msg.startsWith("not a pdf")) {
      return NOT_A_PDF;
    }
    if (msg.contains("must have a name")) {
      return NEEDS_NAME;
    }
    if (e instanceof HttpTimeoutException || msg.contains("timed out")) {
      return TOO_SLOW;
    }
    if (msg.startsWith("mealie")) {
      // A 4xx is about the content (e.g. a page Mealie can't read), not an outage.
      return msg.matches("(?s)mealie \\w+ error \\(4\\d\\d\\).*") ? fallback : COOKBOOK_DOWN;
    }
    if (e instanceof ConnectException
        || msg.startsWith("whisper api error")
        || msg.startsWith("anthropic api error")
        || msg.startsWith("vision api error")) {
      return HELPER_DOWN;
    }
    return fallback;
  }
}
