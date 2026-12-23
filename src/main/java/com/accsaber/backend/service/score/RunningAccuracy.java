package com.accsaber.backend.service.score;

import java.util.List;

import com.accsaber.backend.util.ChartNote;

record RunningAccuracy(double[] accuracies, int score, int maxCombo, int streak115) {

    static int[] maxScores(int notes) {
        ScoreMultiplier multiplier = new ScoreMultiplier();
        int[] maxScores = new int[notes];
        int score = 0;
        for (int i = 0; i < notes; i++) {
            score += PlayCuts.MAX_POINTS * multiplier.next();
            maxScores[i] = score;
        }
        return maxScores;
    }

    static RunningAccuracy of(List<ChartNote> notes, List<NoteCut> cuts, List<ChartNote> comboBreaks,
            int[] maxScores) {
        ScoreMultiplier multiplier = new ScoreMultiplier();
        double[] accuracies = new double[cuts.size()];
        int score = 0;
        int broken = 0;
        int combo = 0;
        int maxCombo = 0;
        int streak = 0;
        int maxStreak = 0;
        for (int i = 0; i < accuracies.length; i++) {
            while (broken < comboBreaks.size() && comboBreaks.get(broken).beat() <= notes.get(i).beat()) {
                multiplier.drop();
                combo = 0;
                streak = 0;
                broken++;
            }
            NoteCut cut = cuts.get(i);
            if (cut.isHit()) {
                score += cut.points() * multiplier.next();
                combo++;
                streak = cut.points() == PlayCuts.MAX_POINTS ? streak + 1 : 0;
            } else {
                multiplier.drop();
                combo = 0;
                streak = 0;
            }
            maxCombo = Math.max(maxCombo, combo);
            maxStreak = Math.max(maxStreak, streak);
            accuracies[i] = (double) score / maxScores[i];
        }
        return new RunningAccuracy(accuracies, score, maxCombo, maxStreak);
    }
}
