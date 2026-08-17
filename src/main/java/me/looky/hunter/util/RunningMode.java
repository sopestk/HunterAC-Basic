package me.looky.hunter.util;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;

public final class RunningMode {

    private final int capacity;
    private final Deque<Double> window = new ArrayDeque<>();
    private final Map<Long, Integer> counts = new HashMap<>();

    public RunningMode(int capacity) {
        this.capacity = capacity;
    }

    private long key(double value) {
        return Math.round(value * 1e5);
    }

    public void clear() {
        window.clear();
        counts.clear();
    }

    public void add(double value) {
        window.addLast(value);
        counts.merge(key(value), 1, Integer::sum);
        if (window.size() > capacity) {
            double removed = window.pollFirst();
            counts.computeIfPresent(key(removed), (k, c) -> c <= 1 ? null : c - 1);
        }
    }

    public int size() {
        return window.size();
    }

    public double[] getMode() {
        long bestKey = 0;
        int bestCount = 0;
        for (Map.Entry<Long, Integer> e : counts.entrySet()) {
            if (e.getValue() > bestCount) {
                bestCount = e.getValue();
                bestKey = e.getKey();
            }
        }
        if (bestCount == 0) return null;
        return new double[]{bestKey / 1e5, bestCount};
    }
}
