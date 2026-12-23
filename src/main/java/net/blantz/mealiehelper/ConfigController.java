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
    this.mealieUrl = props.getBaseUrl().replaceAll("/+$", "");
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
