package com.example.solace_temp.data;

/** Incorporates one entrant's change into an existing campsite aggregate. */
final class RatingTotals {
    final double average;
    final long count;

    RatingTotals(double currentAverage, long currentCount, Long previous, int score) {
        if (score < 1 || score > 5) {
            throw new IllegalArgumentException("Choose a score from 1 to 5.");
        }
        if (currentCount < 0 || (previous != null && currentCount == 0)) {
            throw new IllegalStateException("Invalid campsite rating count.");
        }
        count = previous == null ? currentCount + 1 : currentCount;
        double sum = currentAverage * currentCount - (previous == null ? 0 : previous);
        average = (sum + score) / count;
    }
}
