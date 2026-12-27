package com.accsaber.backend.service.score;

import java.util.Arrays;
import java.util.List;

import com.accsaber.backend.model.entity.score.Play;
import com.accsaber.backend.util.Chart;
import com.accsaber.backend.util.NoteLayouts;

public record PlayNotes(Chart chart, int[] points, double[] accuracies, int fullMultiplierFrom) {

    public static PlayNotes of(Play play, Chart chart, Integer mapMaxScore) {
        List<NoteCut> cuts = PlayCuts.unpack(play.getCuts(), null);
        RunningAccuracy running = PlayMapper.running(chart, cuts,
                PlayMapper.comboBreaks(NoteLayouts.decode(play.getBombHits()),
                        play.getWallHits() == null ? null : NoteLayouts.decode(play.getWallHits())),
                mapMaxScore);
        return new PlayNotes(chart, points(cuts), running == null ? new double[0] : running.accuracies(),
                running == null ? 0 : running.fullMultiplierFrom());
    }

    public static int[] points(byte[] cuts) {
        return points(PlayCuts.unpack(cuts, null));
    }

    public static int count115(byte[] cuts) {
        return (int) Arrays.stream(points(cuts)).filter(points -> points == PlayCuts.MAX_POINTS).count();
    }

    public boolean reachedTheEnd() {
        return points.length == chart.notes().size();
    }

    public boolean hasAccuracy() {
        return accuracies.length > 0;
    }

    public double accuracy() {
        return accuracies[accuracies.length - 1];
    }

    public double halftimeAccuracy() {
        return accuracies[(chart.notes().size() - 1) / 2];
    }

    public double lowestAccuracyAtFullMultiplier() {
        return Arrays.stream(accuracies).skip(fullMultiplierFrom).min().orElse(0);
    }

    private static int[] points(List<NoteCut> cuts) {
        return cuts.stream().mapToInt(NoteCut::points).toArray();
    }
}
