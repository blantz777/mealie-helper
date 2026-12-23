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
