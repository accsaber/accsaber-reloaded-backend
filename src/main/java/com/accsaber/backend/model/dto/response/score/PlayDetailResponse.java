package com.accsaber.backend.model.dto.response.score;

import java.util.List;

public record PlayDetailResponse(PlayResponse play, List<Cell> cells, List<CutCount> cuts, Timeline timeline) {

    public record Cell(int hand, int x, int y, int direction, int hits, int misses, int badCuts, int pre, int center,
            int post, Swing swing) {
    }

    public record CutCount(int points, int left, int right, Integer streak) {
    }

    public record Swing(double offset, Double angle, double preSwingAngle, double postSwingAngle, int timing,
            int speed) {
    }

    public record Timeline(List<Point> points, List<Double> misses, List<Double> badCuts, List<Double> bombHits,
            List<Double> wallHits, List<Pause> pauses) {
    }

    public record Pause(double time, double duration) {
    }

    public record Point(int second, Double accuracy, Double left, Double right) {
    }
}
