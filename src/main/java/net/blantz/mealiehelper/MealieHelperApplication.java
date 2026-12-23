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

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Mealie recipe helper: serves the recipe page at {@code /} and its API at {@code /api}. Recipes
 * are written by the router's {@code brainiac} route, video frames are read by its {@code vision}
 * route, speech goes to Whisper, pictures come from the image Ollama, and everything is saved to
 * the Mealie cookbook.
 */
@SpringBootApplication
// Not a utility class: Spring instantiates (and CGLIB-proxies) it as a @Configuration, so it needs
// a non-private constructor. Same targeted suppression as the other apps in this workspace.
@SuppressWarnings("PMD.UseUtilityClass")
public class MealieHelperApplication {

  /**
   * Starts the application.
   *
   * @param args command-line arguments
   */
  public static void main(final String[] args) {
    SpringApplication.run(MealieHelperApplication.class, args);
  }
}
