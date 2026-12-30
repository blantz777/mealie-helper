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

import java.io.ByteArrayOutputStream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("RecipeText")
class RecipeTextTest {

  /** A PDF whose every page shows {@code line}; {@code null} gives one page with no text. */
  static byte[] pdf(@Nullable String line, int pages) throws Exception {
    try (PDDocument doc = new PDDocument()) {
      for (int i = 0; i < pages; i++) {
        PDPage page = new PDPage();
        doc.addPage(page);
        if (line != null) {
          try (PDPageContentStream content = new PDPageContentStream(doc, page)) {
            content.beginText();
            content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
            content.newLineAtOffset(72, 700);
            content.showText(line + (pages > 1 ? " p" + (i + 1) : ""));
            content.endText();
          }
        }
      }
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      doc.save(out);
      return out.toByteArray();
    }
  }

  static byte[] pdf(@Nullable String line) throws Exception {
    return pdf(line, 1);
  }

  @Test
  @DisplayName("fromHtml keeps the page's words and drops scripts, menus and footers")
  void fromHtml() {
    String html =
        "<html><head><title>T</title><style>p{}</style></head><body>"
            + "<header>Site</header><nav>Menu</nav><aside>Ad</aside>"
            + "<h1>Bread</h1><p>2 cups   flour</p><ul><li>Mix</li></ul>"
            + "<form><button>Join</button></form><script>track()</script>"
            + "<footer>Legal</footer></body></html>";
    assertEquals("Bread 2 cups flour Mix", RecipeText.fromHtml(html));
  }

  @Test
  @DisplayName("fromHtml of a page with no words is blank")
  void fromHtmlEmpty() {
    assertEquals("", RecipeText.fromHtml("<html><body><script>x</script></body></html>"));
  }

  @Test
  @DisplayName("fromHtml cuts very long pages to the limit")
  void fromHtmlClips() {
    String atLimit = "a".repeat(RecipeText.MAX_CHARS);
    assertEquals(atLimit, RecipeText.fromHtml("<p>" + atLimit + "</p>"));
    assertEquals(atLimit, RecipeText.fromHtml("<p>" + atLimit + "b</p>"));
    assertEquals(atLimit, RecipeText.fromHtml("<p> " + atLimit + " </p>"));
  }

  @Test
  @DisplayName("a long page is cut to the stretch that starts shortly before 'ingredients'")
  void aroundIngredients() {
    int max = RecipeText.MAX_CHARS;
    int lead = RecipeText.LEAD_CHARS;
    String shortText = "story Ingredients flour";
    assertSame(shortText, RecipeText.aroundIngredients(shortText));
    String exact = "a".repeat(max);
    assertSame(exact, RecipeText.aroundIngredients(exact));

    // Recipe deep in the page: the cut starts LEAD_CHARS before the word.
    String deep = "s".repeat(40_000) + "INGREDIENTS flour" + "c".repeat(60_000);
    String cut = RecipeText.aroundIngredients(deep);
    assertEquals(max, cut.length());
    assertEquals(lead, cut.indexOf("INGREDIENTS"));

    // Recipe near the top: nothing before it is lost.
    String top = "name Ingredients flour" + "c".repeat(max);
    assertTrue(RecipeText.aroundIngredients(top).startsWith("name Ingredients flour"));
    assertEquals(max, RecipeText.aroundIngredients(top).length());

    // Recipe near the end: the last MAX_CHARS, not a short tail.
    String end = "s".repeat(max + 5_000) + "Ingredients flour";
    assertEquals(max, RecipeText.aroundIngredients(end).length());
    assertTrue(RecipeText.aroundIngredients(end).endsWith("Ingredients flour"));

    // The word nowhere: the opening.
    String none = "x" + "y".repeat(max);
    assertEquals(none.substring(0, max), RecipeText.aroundIngredients(none));

    // Through fromHtml.
    String html = "<p>" + "s".repeat(40_000) + " Ingredients flour " + "c".repeat(60_000) + "</p>";
    assertEquals(lead, RecipeText.fromHtml(html).indexOf("Ingredients"));
  }

  private static String ld(String json) {
    return "<html><head><script type=\"application/ld+json\">" + json + "</script></head></html>";
  }

  private static final String PLAIN =
      "{\"@context\":\"https://schema.org\",\"@type\":\"Recipe\",\"name\":\"Soup\"}";

  @Test
  @DisplayName("embeddedRecipe returns the page's Recipe with a plain schema.org context")
  void embeddedRecipe() {
    // today.com's form: the context is an object, which Mealie's scraper does not recognise.
    String today =
        "{\"@context\":{\"@vocab\":\"https://schema.org/\",\"articleId\":{\"@id\":\"Text\"}},"
            + "\"@type\":\"Recipe\",\"name\":\"Soup\"}";
    assertEquals(PLAIN, RecipeText.embeddedRecipe(ld(today)).orElseThrow());
    // No context at all gains one.
    assertEquals(
        "{\"@type\":\"Recipe\",\"name\":\"Soup\",\"@context\":\"https://schema.org\"}",
        RecipeText.embeddedRecipe(ld("{\"@type\":\"Recipe\",\"name\":\"Soup\"}")).orElseThrow());
  }

  @Test
  @DisplayName("embeddedRecipe finds a Recipe in a list, a @graph, a nested field or a type list")
  void embeddedRecipeNested() {
    String recipe = "{\"@type\":\"Recipe\",\"name\":\"Soup\"}";
    String typed = "{\"@type\":[\"Article\",\"Recipe\"],\"name\":\"Soup\"}";
    for (String json :
        new String[] {
          "[{\"@type\":\"WebSite\"}," + recipe + "]",
          "{\"@context\":\"https://schema.org\",\"@graph\":[{\"@type\":\"Person\"},"
              + recipe
              + "]}",
          "{\"@type\":\"WebPage\",\"mainEntity\":" + recipe + "}",
          typed
        }) {
      String found = RecipeText.embeddedRecipe(ld(json)).orElseThrow();
      assertTrue(found.contains("\"name\":\"Soup\""), json);
      assertTrue(found.endsWith("\"@context\":\"https://schema.org\"}"), json);
      assertFalse(found.contains("WebSite") || found.contains("mainEntity"), json);
    }
  }

  @Test
  @DisplayName("embeddedRecipe skips malformed blocks and other types, and can find nothing")
  void embeddedRecipeNone() {
    String twoBlocks =
        "<script type=\"application/ld+json\">{\"@type\":\"Recipe\", oops</script>"
            + "<script type=\"application/ld+json\">{\"@type\":\"VideoObject\"}</script>"
            + "<script type=\"application/ld+json\">"
            + PLAIN
            + "</script>";
    assertEquals(PLAIN, RecipeText.embeddedRecipe(twoBlocks).orElseThrow());
    assertTrue(RecipeText.embeddedRecipe("<html><body>Soup</body></html>").isEmpty());
    assertTrue(RecipeText.embeddedRecipe(ld("{\"@type\":\"Article\"}")).isEmpty());
    assertTrue(RecipeText.embeddedRecipe(ld("\"Recipe\"")).isEmpty());
    assertTrue(RecipeText.embeddedRecipe(ld("{\"@type\":[\"Article\"],\"name\":7}")).isEmpty());
    assertTrue(RecipeText.embeddedRecipe(ld("{\"name\":\"Recipe\"}")).isEmpty());
    // A script of another type is not looked at.
    assertTrue(
        RecipeText.embeddedRecipe("<script type=\"application/json\">" + PLAIN + "</script>")
            .isEmpty());
  }

  @Test
  @DisplayName("embeddedRecipe stops looking below six levels")
  void embeddedRecipeDepth() {
    String recipe = "{\"@type\":\"Recipe\"}";
    String six = recipe;
    for (int i = 0; i < 6; i++) {
      six = "{\"a\":" + six + "}";
    }
    assertTrue(RecipeText.embeddedRecipe(ld(six)).isPresent());
    assertTrue(RecipeText.embeddedRecipe(ld("{\"a\":" + six + "}")).isEmpty());
  }

  @Test
  @DisplayName("notes takes the paragraphs under a notes heading, up to the next heading")
  void notes() {
    // today.com's shape: a heading shown only in print, then the paragraphs beside it.
    String html =
        "<div><h2 class=\"dn\">Chef notes</h2><p>Good for the soul.</p><p> Use biscuit dough. </p>"
            + "<p> </p><h2>Ingredients</h2><p>flour</p></div>";
    assertEquals(
        java.util.List.of(
            new RecipeText.Note("Chef notes", "Good for the soul.\n\nUse biscuit dough.")),
        RecipeText.notes(html));
  }

  @Test
  @DisplayName("notes reads a wrapper beside the heading, its list items, or its bare text")
  void notesShapes() {
    String wprm =
        "<h3>Notes</h3><div><p>Keeps 3 days.</p><ul><li>Freeze it.</li></ul></div><span>Stir.</span>"
            + "<h3>Nutrition</h3><p>200 kcal</p>";
    assertEquals(
        java.util.List.of(new RecipeText.Note("Notes", "Keeps 3 days.\n\nFreeze it.\n\nStir.")),
        RecipeText.notes(wprm));
  }

  @Test
  @DisplayName("notes knows the usual headings and ignores others and empty ones")
  void notesHeadings() {
    for (String title :
        new String[] {
          "Chef notes",
          "CHEF'S NOTES",
          "Chef\u2019s Note",
          "Cook's Notes",
          "Cooks note",
          "Recipe Notes",
          "Recipe note",
          "Notes:",
          "Note",
          "Tips",
          "Tip.",
          "Recipe Tips"
        }) {
      assertEquals(1, RecipeText.notes("<h4>" + title + "</h4><p>x</p>").size(), title);
    }
    for (String title :
        new String[] {"Ingredients", "Notes from readers", "My notes", "Tips and more", "Chef"}) {
      assertTrue(RecipeText.notes("<h2>" + title + "</h2><p>x</p>").isEmpty(), title);
    }
    assertTrue(RecipeText.notes("<h2>Notes</h2><h2>Next</h2><p>x</p>").isEmpty());
    assertTrue(RecipeText.notes("<h2>Notes</h2>").isEmpty());
    assertTrue(RecipeText.notes("<h1>Notes</h1><p>x</p>").isEmpty());
    assertTrue(RecipeText.notes("<h5>Notes</h5><p>x</p>").isEmpty());
    assertTrue(RecipeText.notes("<p>Notes</p><p>x</p>").isEmpty());
  }

  @Test
  @DisplayName("notes drops a repeated block, stops at three and cuts a very long one")
  void notesLimits() {
    String twice = "<div><h2>Notes</h2><p>same</p></div><div><h3>Tips</h3><p>same</p></div>";
    assertEquals(java.util.List.of(new RecipeText.Note("Notes", "same")), RecipeText.notes(twice));

    StringBuilder many = new StringBuilder();
    for (int i = 1; i <= 4; i++) {
      many.append("<div><h2>Notes</h2><p>n").append(i).append("</p></div>");
    }
    java.util.List<RecipeText.Note> three = RecipeText.notes(many.toString());
    assertEquals(RecipeText.MAX_NOTES, three.size());
    assertEquals("n3", three.get(2).text());

    String atLimit = "a".repeat(RecipeText.MAX_NOTE_CHARS);
    assertEquals(atLimit, RecipeText.notes("<h2>Notes</h2><p>" + atLimit + "</p>").get(0).text());
    assertEquals(atLimit, RecipeText.notes("<h2>Notes</h2><p>" + atLimit + "b</p>").get(0).text());
  }

  @Test
  @DisplayName("fromPdf reads the text of a PDF")
  void fromPdf() throws Exception {
    assertEquals("2 cups flour", RecipeText.fromPdf(pdf("2 cups flour")));
  }

  @Test
  @DisplayName("fromPdf of a PDF without text is blank")
  void fromPdfNoText() throws Exception {
    assertEquals("", RecipeText.fromPdf(pdf(null)));
  }

  @Test
  @DisplayName("fromPdf cuts a very long PDF to the limit")
  void fromPdfClips() throws Exception {
    String text = RecipeText.fromPdf(pdf("a".repeat(1000), RecipeText.MAX_PDF_PAGES));
    assertEquals(RecipeText.MAX_CHARS, text.length());
    assertTrue(text.startsWith("aaaa"));
  }

  @Test
  @DisplayName("fromPdf stops after the page limit")
  void fromPdfPageLimit() throws Exception {
    String text = RecipeText.fromPdf(pdf("flour", RecipeText.MAX_PDF_PAGES + 1));
    assertTrue(text.contains("flour p" + RecipeText.MAX_PDF_PAGES));
    assertFalse(text.contains("flour p" + (RecipeText.MAX_PDF_PAGES + 1)));
  }

  @Test
  @DisplayName("fromPdf rejects bytes that are not a PDF")
  void fromPdfNotPdf() {
    IllegalArgumentException e =
        assertThrows(IllegalArgumentException.class, () -> RecipeText.fromPdf(new byte[] {1, 2}));
    assertTrue(e.getMessage().startsWith("Not a PDF that can be read: "));
    assertNotNull(e.getCause());
  }
}
