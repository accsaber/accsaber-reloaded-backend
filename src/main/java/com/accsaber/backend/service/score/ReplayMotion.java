package com.accsaber.backend.service.score;

import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;

record ReplayMotion(boolean leftHanded, float[][] colors, boolean boostColors, float[][] channels, HsvConfig hsv) {

    static final int POSE_VALUES = 21;
    private static final int HEAD = 15;
    private static final int HEAD_VALUES = 7;
    private static final int LEFT_HAND = 1;
    private static final int LEFT_ROTATION = 4;
    private static final int RIGHT_ROTATION = 11;
    private static final int JUMP_DISTANCE = 22;
    private static final int PLAYER_HEIGHT = 23;

    record HsvConfig(boolean quest, String json) {
    }

    record Height(float height, float time) {
    }

    float[] times() {
        return channels[0];
    }

    int fps(int frame) {
        return frame == 0 ? 0 : Math.round(1 / (times()[frame] - times()[frame - 1]));
    }

    float[] poses(int frame) {
        float[] poses = new float[POSE_VALUES];
        for (int i = 0; i < POSE_VALUES; i++) {
            poses[i] = channels[i < HEAD_VALUES ? HEAD + i : LEFT_HAND + i - HEAD_VALUES][frame];
        }
        return poses;
    }

    float playerHeight(int frame) {
        return channels[PLAYER_HEIGHT][frame];
    }

    List<Height> heights() {
        return IntStream.range(0, times().length)
                .filter(frame -> frame == 0 || playerHeight(frame) != playerHeight(frame - 1))
                .mapToObj(frame -> new Height(playerHeight(frame), times()[frame]))
                .toList();
    }

    float jumpDistance() {
        return channels[JUMP_DISTANCE][0];
    }

    int frameAt(double time) {
        int found = Arrays.binarySearch(times(), (float) time);
        return found >= 0 ? found : Math.max(0, -found - 2);
    }

    float[] blade(int hand, int frame) {
        int rotation = hand == 0 ? LEFT_ROTATION : RIGHT_ROTATION;
        float x = channels[rotation][frame];
        float y = channels[rotation + 1][frame];
        float z = channels[rotation + 2][frame];
        float w = channels[rotation + 3][frame];
        return new float[] { 2 * (x * z + w * y), 2 * (y * z - w * x), 1 - 2 * (x * x + y * y) };
    }
}
