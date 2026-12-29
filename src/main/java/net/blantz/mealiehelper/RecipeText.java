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

import java.io.IOException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;

/**
 * Pulls the readable text out of a web page's HTML or a PDF, for the recipe prompt.
 *
 * <p>Only text is read: a scanned PDF (pictures of pages) yields nothing.
 */
final class RecipeText {

  /** Longest text handed to the model; a recipe page's own text is far shorter than this. */
  static final int MAX_CHARS = 24_000;

  /** Pages read from one PDF. */
  static final int MAX_PDF_PAGES = 30;

  /** Parts of a page that never hold the recipe. */
  private static final String NOISE =
      "script, style, noscript, template, svg, iframe, nav, header, footer, aside, form, button";

  private RecipeText() {}

  /**
   * The visible text of a web page's body, without scripts, navigation, headers, footers and forms.
   *
   * @param html the page's HTML
   * @return the text, at most {@link #MAX_CHARS} long; blank if the page has none
   */
  static String fromHtml(String html) {
    Document doc = Jsoup.parse(html);
    doc.select(NOISE).remove();
    return clip(doc.body().text());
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

  private static String clip(String text) {
    String stripped = text.strip();
    return stripped.length() > MAX_CHARS ? stripped.substring(0, MAX_CHARS) : stripped;
  }
}
