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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jspecify.annotations.Nullable;

/**
 * Pulls the readable text out of a web page's HTML or a PDF, for the recipe prompt, and the recipe
 * data a page embeds.
 *
 * <p>Only text is read: a scanned PDF (pictures of pages) yields nothing.
 */
final class RecipeText {

  /** Longest text handed to the model; a recipe page's own text is far shorter than this. */
  static final int MAX_CHARS = 24_000;

  /** Pages read from one PDF. */
  static final int MAX_PDF_PAGES = 30;

  /** Text kept ahead of the word "ingredients" when a long page is cut: the name and blurb. */
  static final int LEAD_CHARS = 3_000;

  /** Parts of a page that never hold the recipe. */
  private static final String NOISE =
      "script, style, noscript, template, svg, iframe, nav, header, footer, aside, form, button";

  private static final ObjectMapper JSON = new ObjectMapper();

  /** Headings that open a recipe's notes: "Chef notes", "Recipe Notes", "Cook's Notes", "Tips". */
  private static final Pattern NOTE_HEADING =
      Pattern.compile(
          "(?i)((chef|cook)(['\u2019]?s)? notes?|recipe notes?|notes?|(recipe )?tips?)[:.]?");

  private static final Pattern HEADING_TAG = Pattern.compile("h[1-6]");

  /** Longest text kept for one note, and the most notes taken from one page. */
  static final int MAX_NOTE_CHARS = 2_000;

  static final int MAX_NOTES = 3;

  /**
   * A note for the saved recipe.
   *
   * @param title the heading it stood under on the page, e.g. "Chef notes"
   * @param text its paragraphs, separated by blank lines
   */
  record Note(String title, String text) {}

  /**
   * The notes a recipe page shows under a heading such as "Chef notes", "Recipe Notes" or "Tips".
   * Sites keep these outside the recipe data they embed, so Mealie's scraper never sees them
   * (today.com's two paragraphs above the ingredients are its "Chef notes").
   *
   * @param html the page's HTML
   * @return up to {@link #MAX_NOTES} notes in page order, each with its paragraphs separated by a
   *     blank line; empty if the page has no such heading with text under it
   */
  static List<Note> notes(String html) {
    List<Note> notes = new ArrayList<>();
    for (Element heading : Jsoup.parse(html).select("h2, h3, h4")) {
      String title = heading.text().strip();
      if (!NOTE_HEADING.matcher(title).matches()) {
        continue;
      }
      String text = textUnder(heading);
      // A page can carry the same block twice (one for phones, one for print).
      if (!text.isEmpty() && notes.stream().noneMatch(n -> n.text().equals(text))) {
        notes.add(new Note(title, text));
        if (notes.size() == MAX_NOTES) {
          break;
        }
      }
    }
    return notes;
  }

  /** The paragraphs and list items between {@code heading} and the next heading beside it. */
  private static String textUnder(Element heading) {
    List<String> parts = new ArrayList<>();
    for (Element next = heading.nextElementSibling();
        next != null && !HEADING_TAG.matcher(next.tagName()).matches();
        next = next.nextElementSibling()) {
      List<Element> blocks = next.select("p, li");
      if (blocks.isEmpty()) {
        blocks = List.of(next);
      }
      for (Element block : blocks) {
        String part = block.text().strip();
        if (!part.isEmpty()) {
          parts.add(part);
        }
      }
    }
    String text = String.join("\n\n", parts);
    return text.length() > MAX_NOTE_CHARS ? text.substring(0, MAX_NOTE_CHARS) : text;
  }

  /** How deep a schema.org Recipe is looked for inside a page's embedded data. */
  private static final int MAX_DEPTH = 6;

  private RecipeText() {}

  /**
   * The schema.org Recipe a page embeds as JSON-LD, with a plain {@code "@context":
   * "https://schema.org"}.
   *
   * <p>Mealie's scraper finds no recipe when the page declares its context another way (today.com
   * writes {@code {"@vocab": "https://schema.org/", ...}}), although the data is complete. Handed
   * the recipe object alone with the usual context, it reads it.
   *
   * @param html the page's HTML
   * @return the Recipe object as a JSON string, or empty if the page embeds none that can be read
   */
  static Optional<String> embeddedRecipe(String html) {
    for (Element script : Jsoup.parse(html).select("script[type=application/ld+json]")) {
      JsonNode root;
      try {
        root = JSON.readTree(script.data());
      } catch (IOException e) {
        continue; // malformed data in this block; another may be fine
      }
      JsonNode recipe = findRecipe(root, 0);
      if (recipe instanceof ObjectNode object) {
        ObjectNode copy = object.deepCopy();
        copy.put("@context", "https://schema.org");
        return Optional.of(copy.toString());
      }
    }
    return Optional.empty();
  }

  /** The first object typed Recipe in {@code node}: itself, or inside its arrays and fields. */
  private static @Nullable JsonNode findRecipe(@Nullable JsonNode node, int depth) {
    if (node == null || depth > MAX_DEPTH || !node.isContainerNode()) {
      return null;
    }
    if (node.isObject() && isRecipeType(node.get("@type"))) {
      return node;
    }
    for (JsonNode child : node) {
      JsonNode found = findRecipe(child, depth + 1);
      if (found != null) {
        return found;
      }
    }
    return null;
  }

  private static boolean isRecipeType(@Nullable JsonNode type) {
    if (type == null) {
      return false;
    }
    if (type.isArray()) {
      for (JsonNode one : type) {
        if (isRecipeType(one)) {
          return true;
        }
      }
      return false;
    }
    return "Recipe".equals(type.asText());
  }

  /**
   * The visible text of a web page's body, without scripts, navigation, headers, footers and forms.
   *
   * @param html the page's HTML
   *     <p>A page longer than {@link #MAX_CHARS} (a long story or hundreds of comments around the
   *     recipe) is cut to the stretch that starts shortly before its first "ingredients", rather
   *     than to its opening.
   * @return the text, at most {@link #MAX_CHARS} long; blank if the page has none
   */
  static String fromHtml(String html) {
    Document doc = Jsoup.parse(html);
    doc.select(NOISE).remove();
    return aroundIngredients(doc.body().text().strip());
  }

  /**
   * The text of a PDF's first {@link #MAX_PDF_PAGES} pages.
   *
   * @param pdf the PDF file's bytes
   * @return the text, at most {@link #MAX_CHARS} long; blank if the PDF holds only pictures
   * @throws IllegalArgumentException if the bytes are not a PDF that can be opened
   */
  static String fromPdf(byte[] pdf) {
    try (PDDocument doc = Loader.loadPDF(pdf)) {
      PDFTextStripper stripper = new PDFTextStripper();
      stripper.setEndPage(MAX_PDF_PAGES);
      return clip(stripper.getText(doc));
    } catch (IOException e) {
      throw new IllegalArgumentException("Not a PDF that can be read: " + e.getMessage(), e);
    }
  }

  /** At most {@link #MAX_CHARS} of {@code text}, starting a little before "ingredients". */
  static String aroundIngredients(String text) {
    if (text.length() <= MAX_CHARS) {
      return text;
    }
    int at = text.toLowerCase(Locale.ROOT).indexOf("ingredients");
    int start = Math.min(Math.max(0, at - LEAD_CHARS), text.length() - MAX_CHARS);
    return text.substring(start, start + MAX_CHARS);
  }

  private static String clip(String text) {
    String stripped = text.strip();
    return stripped.length() > MAX_CHARS ? stripped.substring(0, MAX_CHARS) : stripped;
  }
}
