package com.accsaber.backend.service.score;

import com.accsaber.backend.util.ChartNote;

record SaberCut(float[] direction, float[] point, float[] normal) {

    private static final int[] ARROW_DEGREES = { 180, 0, -90, 90, -135, 135, -45, 45, 0 };
    private static final double[] ROW_HEIGHTS = { 0.85, 1.4, 1.9 };
    private static final double COLUMN_WIDTH = 0.6;
    private static final double MIDDLE_COLUMN = 1.5;
    private static final double DEFAULT_PLAYER_HEIGHT = 1.8;
    private static final double CUT_DEPTH = 1;

    static SaberCut of(ChartNote note, double offset, double angle, float[] blade, double playerHeight) {
        double radians = Math.toRadians(ARROW_DEGREES[Math.clamp(note.direction(), 0, 8)] + angle);
        double x = Math.sin(radians);
        double y = -Math.cos(radians);
        double[] normal = { y * blade[2], -x * blade[2], x * blade[1] - y * blade[0] };
        double length = Math.sqrt(normal[0] * normal[0] + normal[1] * normal[1] + normal[2] * normal[2]);
        double[] center = { across(note.x()), height(note.y(), playerHeight), CUT_DEPTH };
        float[] point = new float[3];
        float[] unitNormal = new float[3];
        for (int i = 0; i < 3; i++) {
            unitNormal[i] = length == 0 ? 0 : (float) (normal[i] / length);
            point[i] = (float) (center[i] + unitNormal[i] * offset);
        }
        return new SaberCut(new float[] { (float) x, (float) y, 0 }, point, unitNormal);
    }

    static double across(int column) {
        return (column - MIDDLE_COLUMN) * COLUMN_WIDTH;
    }

    static double height(int row, double playerHeight) {
        return ROW_HEIGHTS[Math.clamp(row, 0, 2)] + Math.clamp((playerHeight - DEFAULT_PLAYER_HEIGHT) / 2, -0.2, 0.6);
    }
}
