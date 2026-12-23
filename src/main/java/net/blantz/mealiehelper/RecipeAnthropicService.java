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

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import net.blantz.cloudchat.AnthropicMessagesChatProvider;
import net.blantz.cloudchat.CloudChatProvider;
import net.blantz.cloudchat.CloudChatRequest;
import net.blantz.cloudchat.CloudHttp;
import org.springframework.stereotype.Service;

/**
 * Generates complete recipe JSON from a free-text description by calling an Anthropic-compatible
 * endpoint (typically the {@code brainiac} route on this router itself) with a strict JSON-only
 * prompt template.
 */
@Service
public class RecipeAnthropicService {

  private static final String USER_TEMPLATE =
      """
            Generate a complete, detailed recipe for: %s

            You MUST respond with ONLY a raw JSON object — no preamble, no explanation, no markdown, no backticks. \
            Start your response with { and end with }.

            Required JSON fields (all values must be real content for THIS recipe, not placeholders):
            - "name": the recipe name
            - "description": an appetizing 1-2 sentence description
            - "recipeYield": e.g. "4 servings"
            - "totalTime": ISO 8601 duration, e.g. "PT1H30M"
            - "prepTime": ISO 8601 duration
            - "performTime": ISO 8601 duration (cook time)
            - "recipeIngredient": array of ingredient strings (full list, with quantities)
            - "recipeInstructions": array of step objects, each with "id" (string), "type": "HowToStep", and "text" (the full step). Include ALL steps needed to complete the recipe.
            - "notes": array of objects with "id", "title", and "text" for tips or variations

            Do not include nutrition, tags, or categories.

            YOUR ENTIRE RESPONSE MUST BE THE JSON OBJECT AND NOTHING ELSE.
            """;

  private final MealieProperties props;
  private final CloudChatProvider provider;

  /**
   * Creates the service with the Anthropic connection properties and shared Jackson mapper.
   *
   * @param props Anthropic endpoint URL, API key, model, and max-tokens, bound from {@code
   *     mealie.*} properties
   * @param objectMapper shared Jackson mapper
   */
  public RecipeAnthropicService(MealieProperties props, ObjectMapper objectMapper) {
    this.props = props;
    this.provider =
        new AnthropicMessagesChatProvider(
            "Anthropic API",
            props.getAnthropicUrl(),
            props.getAnthropicApiKey(),
            Duration.ofSeconds(props.getAnthropicTimeoutSeconds()),
            Map.of(),
            new CloudHttp(objectMapper));
  }

  /**
   * Asks the configured Anthropic-compatible endpoint to generate a complete recipe as JSON.
   *
   * @param prompt free-text description of the recipe to generate (or a video/audio transcript)
   * @return the recipe as a raw JSON object string, with any prose or markdown fences stripped
   * @throws Exception if the HTTP call fails, returns a non-200 status, or contains no text block
   */
  public String generateRecipeJson(String prompt) throws Exception {
    String text =
        provider.answer(
            CloudChatRequest.of(
                    props.getAnthropicModel(), null, List.of(), USER_TEMPLATE.formatted(prompt))
                .withMaxTokens(props.getAnthropicMaxTokens()));
    return extractJson(text);
  }

  // Extract the JSON object from the model response, tolerating prose, markdown fences,
  // and chain-of-thought text that precedes or follows the actual JSON.
  static String extractJson(String text) {
    String trimmed = text.strip();

    // Strip ```...``` fences first
    if (trimmed.startsWith("```")) {
      int firstNewline = trimmed.indexOf('\n');
      int lastFence = trimmed.lastIndexOf("```");
      if (firstNewline > 0 && lastFence > firstNewline) {
        trimmed = trimmed.substring(firstNewline + 1, lastFence).strip();
      }
    }

    // Find the outermost { ... } block
    int start = trimmed.indexOf('{');
    int end = trimmed.lastIndexOf('}');
    if (start >= 0 && end > start) {
      return trimmed.substring(start, end + 1);
    }

    return trimmed;
  }
}
