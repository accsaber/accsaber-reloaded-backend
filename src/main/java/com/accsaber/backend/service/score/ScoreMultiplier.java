package com.accsaber.backend.service.score;

final class ScoreMultiplier {

    private static final int[] NOTES_TO_DOUBLE = { 2, 4, 8 };

    private int level;
    private int progress;

    int next() {
        if (level < NOTES_TO_DOUBLE.length && ++progress == NOTES_TO_DOUBLE[level]) {
            level++;
            progress = 0;
        }
        return value();
    }

    void drop() {
        level = Math.max(0, level - 1);
        progress = 0;
    }

    int value() {
        return 1 << level;
    }

    float progress() {
        return level == NOTES_TO_DOUBLE.length ? 0 : (float) progress / NOTES_TO_DOUBLE[level];
    }
}
