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
