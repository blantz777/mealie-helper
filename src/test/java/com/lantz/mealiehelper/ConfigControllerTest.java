package com.lantz.mealiehelper;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("ConfigController")
class ConfigControllerTest {

  @Test
  @DisplayName("gives the Mealie URL without a trailing slash")
  void mealieUrl() {
    MealieProperties props = new MealieProperties();
    props.setBaseUrl("http://mealie:9925/");
    assertEquals(Map.of("mealieUrl", "http://mealie:9925"), new ConfigController(props).config());
  }

  @Test
  @DisplayName("an unset Mealie URL is empty")
  void unset() {
    assertEquals(Map.of("mealieUrl", ""), new ConfigController(new MealieProperties()).config());
  }
}
