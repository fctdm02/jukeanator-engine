package com.djt.jukeanator_engine.ui.components;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicLong;
import com.djt.jukeanator_engine.domain.songlibrary.dto.AlbumDto;

/**
 * Warms the shared {@link ImageLoader} cache with album cover art on a single, app-wide
 * background thread, so an {@link AlbumGridPanel} flipping to a page it hasn't visited yet still
 * finds its art already decoded and scaled instead of stalling the EDT on disk I/O and image
 * scaling.
 *
 * <p>
 * A single-thread {@link ExecutorService} shared by every {@link AlbumGridPanel} instance
 * guarantees at most one preload pass is ever decoding images at a time, no matter how many times
 * the grid is rebuilt (sort toggle, Legacy toggle, rescan, etc.). Each call to {@link #submit}
 * bumps a generation counter; a previously queued/running pass notices it has been superseded and
 * bails out instead of continuing to grind through images nobody needs anymore, so rebuilds never
 * stack concurrent full-library decode passes on top of each other.
 */
final class AlbumArtPreloader {

  private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(r -> {
    Thread t = new Thread(r, "album-art-preloader");
    t.setDaemon(true);
    t.setPriority(Thread.MIN_PRIORITY);
    return t;
  });

  private static final AtomicLong GENERATION = new AtomicLong(0);

  // Small per-image delay so this stays a genuinely low-impact background warm-up even on a
  // very large or network-mounted library, instead of racing to decode everything as fast as
  // possible and competing with the EDT for disk I/O/CPU.
  private static final long THROTTLE_MILLIS = 15;

  private AlbumArtPreloader() {}

  /**
   * Queues a preload pass over every album in {@code albums}, visiting {@code startIndex} first
   * and spiraling outward (so the images nearest to what the user is actually paging through are
   * warmed before the rest of the library) rather than starting at index 0. Any still-running or
   * still-queued pass from an earlier call is superseded and stops at its next loop iteration.
   */
  static void submit(List<AlbumDto> albums, int startIndex, int artW, int artH,
      ImageLoader imageLoader) {

    if (albums == null || albums.isEmpty()) {
      return;
    }

    long myGeneration = GENERATION.incrementAndGet();
    int[] visitOrder = buildVisitOrder(startIndex, albums.size());

    EXECUTOR.submit(() -> {
      for (int idx : visitOrder) {
        if (GENERATION.get() != myGeneration) {
          return; // superseded by a newer grid construction
        }

        AlbumDto album = albums.get(idx);
        if (album.coverArtPath() != null) {
          try {
            imageLoader.loadFilesystemImage(album.coverArtPath(), artW, artH);
          } catch (Exception ignored) {
          }
        }

        try {
          Thread.sleep(THROTTLE_MILLIS);
        } catch (InterruptedException e) {
          Thread.currentThread().interrupt();
          return;
        }
      }
    });
  }

  /**
   * Builds the full visit order over {@code [0, size)} starting at {@code startIndex} and
   * alternating outward ({@code startIndex, +1, -1, +2, -2, ...}) so the images nearest to what
   * the user is actually paging through are warmed first. Once a direction runs off an edge it is
   * simply skipped — every index still ends up visited exactly once.
   */
  private static int[] buildVisitOrder(int startIndex, int size) {
    int[] order = new int[size];
    int start = Math.max(0, Math.min(startIndex, size - 1));
    int count = 0;
    int up = start;
    int down = start - 1;
    while (count < size) {
      if (up < size) {
        order[count++] = up++;
      }
      if (count < size && down >= 0) {
        order[count++] = down--;
      }
    }
    return order;
  }
}
