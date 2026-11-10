package com.lantz.mealiehelper;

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
