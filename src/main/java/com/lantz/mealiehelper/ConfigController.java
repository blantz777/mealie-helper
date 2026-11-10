package com.lantz.mealiehelper;

import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Tells the recipe page where the Mealie cookbook is ({@code mealie.base-url}), for its "Open in
 * Mealie" link, instead of a URL baked into the page.
 */
@RestController
public class ConfigController {

  private final String mealieUrl;

  /**
   * Creates the controller.
   *
   * @param props the Mealie connection properties
   */
  public ConfigController(final MealieProperties props) {
    this.mealieUrl = props.getBaseUrl() == null ? "" : props.getBaseUrl().replaceAll("/+$", "");
  }

  /**
   * Client configuration for the recipe page.
   *
   * @return {@code {"mealieUrl": ...}}
   */
  @GetMapping("/api/config")
  public Map<String, String> config() {
    return Map.of("mealieUrl", mealieUrl);
  }
}
