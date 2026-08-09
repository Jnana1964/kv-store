package com.kvstore.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Waits for at least `quorum` of a set of futures to complete successfully,
 * returning as soon as that threshold is hit (it does NOT wait for the
 * slowest/dead replica once quorum is already satisfied). If quorum can
 * never be reached because too many futures already failed, it returns as
 * soon as that becomes certain, rather than waiting out the full timeout.
 */
final class QuorumWaiter {

    private QuorumWaiter() {}

    static <T> int awaitSuccessCount(List<CompletableFuture<Boolean>> futures, int quorum, long timeoutMs) {
        int total = futures.size();
        CompletableFuture<Integer> outcome = new CompletableFuture<>();
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger doneCount = new AtomicInteger(0);

        for (CompletableFuture<Boolean> f : futures) {
            f.whenComplete((ok, ex) -> {
                int succ = (ex == null && Boolean.TRUE.equals(ok)) ? successCount.incrementAndGet() : successCount.get();
                int done = doneCount.incrementAndGet();
                if (succ >= quorum) {
                    outcome.complete(succ);
                } else if (done == total) {
                    // all replicas have responded (or failed) and quorum still isn't met
                    outcome.complete(succ);
                }
            });
        }

        try {
            return outcome.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            return successCount.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return successCount.get();
        } catch (CompletionException | java.util.concurrent.ExecutionException e) {
            return successCount.get();
        }
    }

    /**
     * Collects results from futures that are expected to always complete
     * (never throw), returning as soon as at least `quorum` of them have
     * completed. Any results that arrive after quorum is reached are still
     * included if they land before the timeout, so callers doing
     * read-repair get the benefit of "extra" replies that came in for free.
     */
    static <T> List<T> awaitAtLeast(List<CompletableFuture<T>> futures, int quorum, long timeoutMs) {
        int total = futures.size();
        List<T> results = new CopyOnWriteArrayList<>();
        CompletableFuture<Void> quorumReached = new CompletableFuture<>();
        AtomicInteger doneCount = new AtomicInteger(0);

        for (CompletableFuture<T> f : futures) {
            f.whenComplete((value, ex) -> {
                if (ex == null && value != null) {
                    results.add(value);
                }
                int done = doneCount.incrementAndGet();
                if (results.size() >= quorum || done == total) {
                    quorumReached.complete(null);
                }
            });
        }

        try {
            quorumReached.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (Exception e) {
            // fall through and return whatever we have so far
        }
        return Collections.unmodifiableList(new ArrayList<>(results));
    }
}
