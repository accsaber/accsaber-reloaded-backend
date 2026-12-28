package com.accsaber.backend.service.score;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.function.IntPredicate;
import java.util.stream.IntStream;

public interface NoteLosses {

    int MAX_PRE = PlayCuts.MAX_PRE;
    int MAX_CENTER = PlayCuts.MAX_ACC;
    int MAX_POST = PlayCuts.MAX_POST;
    int MAX_POINTS = PlayCuts.MAX_POINTS;
    double POINTS_PER_PERCENT = MAX_POINTS / 100.0;

    record Sample(int count, double mean, double variance) {
    }

    record Gap(int count, double percent, double certainty) {
    }

    int size();

    int points(int note);

    byte[] difficulties();

    default boolean isHit(int note) {
        return points(note) > 0;
    }

    default double lost(int note) {
        return (MAX_POINTS - points(note)) / POINTS_PER_PERCENT;
    }

    default int[] hits(IntPredicate wanted) {
        return IntStream.range(0, size()).filter(this::isHit).filter(wanted).toArray();
    }

    default Sample sample(int[] hits) {
        return sampleOf(IntStream.of(hits).mapToDouble(this::lost).toArray());
    }

    default double expectedGap(int[] some, int[] rest) {
        return difficulties() == null ? 0
                : sample(hits(note -> true)).mean() * (difficulty(some) - difficulty(rest));
    }

    default double difficulty(int[] some) {
        double average = IntStream.range(0, difficulties().length).map(this::difficultyOf).average().orElse(0);
        return average == 0 ? 1 : IntStream.of(some).map(this::difficultyOf).average().orElse(average) / average;
    }

    private int difficultyOf(int note) {
        return Byte.toUnsignedInt(difficulties()[note]);
    }

    static Sample sampleOf(double[] values) {
        double mean = Arrays.stream(values).average().orElse(0);
        double squares = Arrays.stream(values).map(value -> (value - mean) * (value - mean)).sum();
        return new Sample(values.length, mean, squares / Math.max(1, values.length - 1));
    }

    static Gap gap(Sample part, Sample rest) {
        double error = Math.sqrt(part.variance() / part.count() + rest.variance() / rest.count());
        double percent = part.mean() - rest.mean();
        return new Gap(part.count(), percent, error == 0 ? 0 : percent / error);
    }

    static int[] without(int[] notes, int[] some) {
        Set<Integer> left = new HashSet<>(IntStream.of(some).boxed().toList());
        return IntStream.of(notes).filter(note -> !left.contains(note)).toArray();
    }
}
