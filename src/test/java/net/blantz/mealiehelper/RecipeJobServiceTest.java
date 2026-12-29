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

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("RecipeJobService")
class RecipeJobServiceTest {

  private static final Instant T0 = Instant.parse("2026-10-25T12:00:00Z");

  /** Clock whose time the test can move forward. */
  private static final class MutableClock extends Clock {
    private Instant now = T0;

    @Override
    public ZoneOffset getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(java.time.ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return now;
    }
  }

  @Test
  @DisplayName("successful job reports DONE with its result")
  void jobDone() {
    RecipeJobService service = new RecipeJobService(new DirectExecutorService(), Clock.systemUTC());
    String id = service.submit(() -> Map.of("name", "Bread"));

    RecipeJobService.Job job = service.get(id).orElseThrow();
    assertEquals(RecipeJobService.Status.DONE, job.status());
    assertEquals(Map.of("name", "Bread"), job.recipe());
    assertNotNull(job.finishedAt());
  }

  @Test
  @DisplayName("failing job reports ERROR with a plain message and the technical detail")
  void jobError() {
    RecipeJobService service = new RecipeJobService(new DirectExecutorService(), Clock.systemUTC());
    String id =
        service.submit(
            () -> {
              throw new IllegalStateException("Whisper down");
            });

    RecipeJobService.Job job = service.get(id).orElseThrow();
    assertEquals(RecipeJobService.Status.ERROR, job.status());
    assertEquals(RecipeJobService.FALLBACK_ERROR, job.error());
    assertEquals("Whisper down", job.detail());
  }

  @Test
  @DisplayName("a job submitted with its own fallback message reports that one")
  void jobErrorOwnFallback() {
    RecipeJobService service = new RecipeJobService(new DirectExecutorService(), Clock.systemUTC());
    String id =
        service.submit(
            () -> {
              throw new IllegalStateException("odd");
            },
            "Page failed");

    assertEquals("Page failed", service.get(id).orElseThrow().error());
  }

  @Test
  @DisplayName("exception without a message falls back to its toString")
  void jobErrorNoMessage() {
    RecipeJobService service = new RecipeJobService(new DirectExecutorService(), Clock.systemUTC());
    String id =
        service.submit(
            () -> {
              throw new IllegalStateException();
            });

    assertEquals("java.lang.IllegalStateException", service.get(id).orElseThrow().detail());
  }

  @Test
  @DisplayName("job reports RUNNING until its work finishes")
  void jobRunning() throws Exception {
    RecipeJobService service = new RecipeJobService();
    CountDownLatch release = new CountDownLatch(1);
    String id =
        service.submit(
            () -> {
              release.await();
              return "ok";
            });

    assertEquals(RecipeJobService.Status.RUNNING, service.get(id).orElseThrow().status());
    release.countDown();
    for (int i = 0;
        i < 200 && service.get(id).orElseThrow().status() != RecipeJobService.Status.DONE;
        i++) {
      Thread.sleep(10);
    }
    assertEquals(RecipeJobService.Status.DONE, service.get(id).orElseThrow().status());
    service.shutdown();
  }

  @Test
  @DisplayName("unknown id is empty")
  void unknownJob() {
    assertTrue(new RecipeJobService().get("nope").isEmpty());
  }

  @Test
  @DisplayName("finished jobs are evicted after the retention period, running jobs are kept")
  void eviction() {
    MutableClock clock = new MutableClock();
    boolean[] hold = {false};
    RecipeJobService service =
        new RecipeJobService(
            new DirectExecutorService() {
              @Override
              public void execute(Runnable command) {
                if (!hold[0]) {
                  command.run(); // held-back jobs never run, so they stay RUNNING
                }
              }
            },
            clock);
    String finished = service.submit(() -> "old");
    hold[0] = true;
    String running = service.submit(() -> "never runs");

    clock.now = T0.plus(RecipeJobService.RETENTION).plus(Duration.ofSeconds(1));
    service.submit(() -> "new");

    assertTrue(service.get(finished).isEmpty());
    assertTrue(service.get(running).isPresent());
  }

  @Test
  @DisplayName("finished jobs within the retention period are kept")
  void recentJobsKept() {
    MutableClock clock = new MutableClock();
    RecipeJobService service = new RecipeJobService(new DirectExecutorService(), clock);
    String first = service.submit(() -> "first");

    clock.now = T0.plus(RecipeJobService.RETENTION).minus(Duration.ofSeconds(1));
    service.submit(() -> "second");

    assertTrue(service.get(first).isPresent());
  }
}
