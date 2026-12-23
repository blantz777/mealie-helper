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

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

@DisplayName("VideoDownloadService")
class VideoDownloadServiceTest {

  private static final String URL = "https://www.facebook.com/reel/123";

  @TempDir Path scripts;

  private MealieProperties props;
  private VideoDownloadService service;

  @BeforeEach
  void setUp() {
    props = new MealieProperties();
    service = new VideoDownloadService(props, new ObjectMapper());
  }

  /** Installs a fake yt-dlp; {@code $dir} is the output directory taken from its -o argument. */
  private void fakeYtDlp(String body) throws Exception {
    Path script = scripts.resolve("yt-dlp");
    Files.writeString(
        script,
        "#!/bin/bash\n"
            + "while [ $# -gt 0 ]; do case \"$1\" in -o) out=\"$2\"; shift;; esac; shift; done\n"
            + "dir=$(dirname \"$out\")\n"
            + body);
    Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rwxr-xr-x"));
    props.setYtDlpPath(script.toString());
  }

  @Test
  @DisplayName("download returns media bytes, filename, title and caption")
  void downloadSuccess() throws Exception {
    fakeYtDlp(
        "printf 'audio' > \"$dir/media.m4a\"\n"
            + "echo '{\"title\":\"Pasta reel\",\"description\":\"1 cup flour\"}'"
            + " > \"$dir/media.info.json\"\n");

    VideoDownloadService.DownloadedMedia media = service.download(URL);

    assertArrayEquals("audio".getBytes(StandardCharsets.UTF_8), media.bytes());
    assertEquals("media.m4a", media.filename());
    assertEquals("Pasta reel", media.title());
    assertEquals("1 cup flour", media.description());
  }

  @Test
  @DisplayName("download ignores partial files and tolerates missing info JSON")
  void downloadWithoutInfoJson() throws Exception {
    fakeYtDlp("printf 'x' > \"$dir/media.webm.part\"\nprintf 'video' > \"$dir/media.mp4\"\n");

    VideoDownloadService.DownloadedMedia media = service.download(URL);

    assertEquals("media.mp4", media.filename());
    assertEquals("", media.title());
    assertEquals("", media.description());
  }

  @Test
  @DisplayName("download with non-zero exit throws with yt-dlp's error output")
  void downloadFailure() throws Exception {
    fakeYtDlp("echo 'ERROR: [facebook] login required'\nexit 1\n");

    Exception e = assertThrows(RuntimeException.class, () -> service.download(URL));
    assertTrue(e.getMessage().contains("exit 1"));
    assertTrue(e.getMessage().contains("login required"));
  }

  @Test
  @DisplayName("download truncates long error output to its tail")
  void downloadFailureLongOutput() throws Exception {
    fakeYtDlp("for i in $(seq 1 200); do echo \"line $i of noise\"; done\necho 'FINAL'\nexit 2\n");

    Exception e = assertThrows(RuntimeException.class, () -> service.download(URL));
    assertTrue(e.getMessage().endsWith("FINAL"));
    assertFalse(e.getMessage().contains("line 1 of noise"));
  }

  @Test
  @DisplayName("download with no media file throws")
  void downloadNoMedia() throws Exception {
    fakeYtDlp("echo 'nothing to do'\n");

    Exception e = assertThrows(RuntimeException.class, () -> service.download(URL));
    assertTrue(e.getMessage().contains("no media file"));
  }

  @Test
  @DisplayName("download reports missing output when the log is gone")
  void downloadNoLog() throws Exception {
    fakeYtDlp("rm -f \"$dir/yt-dlp.log\"\n");

    Exception e = assertThrows(RuntimeException.class, () -> service.download(URL));
    assertTrue(e.getMessage().contains("(no output)"));
  }

  @Test
  @DisplayName("download kills yt-dlp after the timeout")
  void downloadTimeout() throws Exception {
    props.setYtDlpTimeoutSeconds(1);
    fakeYtDlp("exec sleep 30\n");

    Exception e = assertThrows(RuntimeException.class, () -> service.download(URL));
    assertTrue(e.getMessage().contains("timed out"));
  }

  @Test
  @DisplayName("download removes its temp directory afterwards")
  void downloadCleansUp() throws Exception {
    Path record = scripts.resolve("dir.txt");
    fakeYtDlp(
        "printf '%s' \"$dir\" > '"
            + record
            + "'\n"
            + "printf 'video' > \"$dir/media.mp4\"\n"
            + "echo '{}' > \"$dir/media.info.json\"\n");

    service.download(URL);

    Path dir = Path.of(Files.readString(record));
    assertFalse(Files.exists(dir), "temp dir left behind: " + dir);
  }

  @Test
  @DisplayName("download never takes a partial file for the media")
  void downloadOnlyPartialFile() throws Exception {
    fakeYtDlp("printf 'x' > \"$dir/media.mp4.part\"\n");

    Exception e = assertThrows(RuntimeException.class, () -> service.download(URL));
    assertTrue(e.getMessage().contains("no media file"));
  }

  @Test
  @DisplayName("download rejects a non-http link before running yt-dlp")
  void downloadRejectsBadUrl() throws Exception {
    Path ran = scripts.resolve("ran.txt");
    fakeYtDlp("touch '" + ran + "'\n");

    assertThrows(IllegalArgumentException.class, () -> service.download("ftp://example.com/v"));
    assertFalse(Files.exists(ran));
  }

  @Test
  @DisplayName("validateUrl accepts http and https links")
  void validateUrlAccepts() {
    assertDoesNotThrow(() -> VideoDownloadService.validateUrl("http://example.com/v"));
    assertDoesNotThrow(() -> VideoDownloadService.validateUrl("HTTPS://fb.watch/abc"));
  }

  @Test
  @DisplayName("validateUrl rejects non-http, hostless, option-like and malformed input")
  void validateUrlRejects() {
    for (String bad :
        new String[] {"ftp://example.com/v", "https:///path", "--exec rm", "not a url", "x y:z"}) {
      assertThrows(
          IllegalArgumentException.class, () -> VideoDownloadService.validateUrl(bad), bad);
    }
  }
}
