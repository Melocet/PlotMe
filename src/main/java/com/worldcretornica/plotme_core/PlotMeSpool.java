package com.worldcretornica.plotme_core;

import com.worldcretornica.plotme_core.api.IPlotMe_GeneratorManager;
import com.worldcretornica.plotme_core.utils.ChunkEntry;
import com.worldcretornica.plotme_core.utils.ClearEntry;


/**
 * Drives plot clears in small, bounded slices each tick so a big plot
 * doesn't freeze the main thread. The work is chunk-by-chunk:
 * {@link com.worldcretornica.plotme_core.api.IPlotMe_GeneratorManager#clear}
 * populates {@link ClearEntry#chunkqueue} once with one {@link ChunkEntry}
 * per chunk overlapping the plot; this runnable then drains that queue.
 *
 * Tick budget: each run spends at most ~{@link #MAX_NANOS_PER_TICK}. A chunk is cleared in
 * resumable 16-high sections ({@link ChunkEntry#step}), so even a fully built 50x50 plot never
 * stalls a tick; the chunk stays at the head of the queue until it is finished. At least one
 * section runs per call so the clear always makes progress. Chunks load asynchronously; while
 * the head chunk is still loading the run simply ends and tries again next time.
 */
public class PlotMeSpool implements Runnable {

    /** Plots waiting to be cleared. Read off the main thread too (the /plotme auto search). */
    public static final java.util.concurrent.ConcurrentLinkedDeque<ClearEntry> clearList = new java.util.concurrent.ConcurrentLinkedDeque<>();

    /** Time per run; chunks are cleared in resumable 16-high slices, so this is a real cap. */
    private static final long MAX_NANOS_PER_TICK = 10_000_000L; // 10 ms

    private final PlotMe_Core plugin;

    public PlotMeSpool(PlotMe_Core plotMe_core) {
        this.plugin = plotMe_core;
    }

    @Override
    public void run() {
        if (clearList.isEmpty()) {
            return;
        }

        final long deadline = System.nanoTime() + MAX_NANOS_PER_TICK;
        boolean ranAtLeastOne = false;

        while (!clearList.isEmpty()) {
            ClearEntry first = clearList.getFirst();

            // Populate the chunk queue on the first tick we see this
            // entry. Doing this every tick (as the old code did) would
            // re-enqueue every chunk forever, so the queue grew faster
            // than it drained.
            if (!first.populated) {
                IPlotMe_GeneratorManager genmanager =
                        PlotMeCoreManager.getInstance().getGenManager(first.getPlot().getWorld());
                genmanager.clear(
                        first.getPlot().getPlotBottomLoc(),
                        first.getPlot().getPlotTopLoc(),
                        first.getPlot().getId(),
                        first);
                first.populated = true;
            }

            if (first.chunkqueue.isEmpty()) {
                // This plot is done: finalize it and move on.
                IPlotMe_GeneratorManager genmanager =
                        PlotMeCoreManager.getInstance().getGenManager(first.getPlot().getWorld());
                // Entities whose chunks only loaded during the clear (and anything that wandered in).
                genmanager.clearEntities(first.getPlot().getPlotBottomLoc(), first.getPlot().getPlotTopLoc());
                if (first.getReason().equals(ClearReason.Clear)) {
                    genmanager.adjustPlotFor(first.getPlot(), true, first.getPlot().isProtected(), first.getPlot().isForSale());
                } else {
                    genmanager.adjustPlotFor(first.getPlot(), false, false, false);
                }
                clearList.removeFirst();
                if (first.getAfterClear() != null) {
                    try {
                        first.getAfterClear().run();
                    } catch (RuntimeException e) {
                        plugin.getLogger().log(java.util.logging.Level.WARNING, "Error after clearing plot " + first.getPlot().getId(), e);
                    }
                }
                if (first.getSender() != null) {
                    first.getSender().sendMessage(
                            plugin.C("WordPlot") + " "
                            + first.getPlot().getId().getID() + " "
                            + plugin.C("WordCleared"));
                }
                // Continue the loop, there may be another queued plot
                // and we may still have budget left.
                continue;
            }

            // Work on the current chunk slice by slice until the time is up; it stays at
            // the head of the queue until it is finished. At least one slice per run.
            if (ranAtLeastOne && System.nanoTime() >= deadline) {
                return;
            }
            ChunkEntry next = first.chunkqueue.peek();
            if (!next.ready()) {
                return; // still loading off the main thread; try again next run
            }
            if (next.step(deadline)) {
                first.chunkqueue.poll();
            }
            ranAtLeastOne = true;
            if (System.nanoTime() >= deadline) {
                return;
            }
        }
    }
}
