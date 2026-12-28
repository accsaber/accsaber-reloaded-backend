package com.accsaber.backend.service.score;

import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;

record ReplayMotion(boolean leftHanded, float[][] colors, boolean boostColors, float[][] channels, HsvConfig hsv) {

    static final int POSE_VALUES = 21;
    private static final int HEAD = 15;
    private static final int HEAD_VALUES = 7;
    private static final int LEFT_HAND = 1;
    private static final int RIGHT_HAND = 8;
    private static final int LEFT_ROTATION = 4;
    private static final int RIGHT_ROTATION = 11;
    private static final int JUMP_DISTANCE = 22;
    private static final int PLAYER_HEIGHT = 23;

    record HsvConfig(boolean quest, String json) {
    }

    record Height(float height, float time) {
    }

    private record Rotation(float x, float y, float z, float w) {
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

    float[] head(int frame) {
        return position(HEAD, frame);
    }

    float[] hand(int hand, int frame) {
        return position(hand == 0 ? LEFT_HAND : RIGHT_HAND, frame);
    }

    private float[] position(int channel, int frame) {
        return new float[] { channels[channel][frame], channels[channel + 1][frame], channels[channel + 2][frame] };
    }

    double roll(int hand, int frame) {
        Rotation turned = rotation(hand, frame);
        return Math.toDegrees(Math.atan2(2 * (turned.x * turned.y + turned.w * turned.z),
                1 - 2 * (turned.x * turned.x + turned.z * turned.z)));
    }

    float[] blade(int hand, int frame) {
        Rotation turned = rotation(hand, frame);
        return new float[] { 2 * (turned.x * turned.z + turned.w * turned.y),
                2 * (turned.y * turned.z - turned.w * turned.x),
                1 - 2 * (turned.x * turned.x + turned.y * turned.y) };
    }

    private Rotation rotation(int hand, int frame) {
        int channel = hand == 0 ? LEFT_ROTATION : RIGHT_ROTATION;
        return new Rotation(channels[channel][frame], channels[channel + 1][frame], channels[channel + 2][frame],
                channels[channel + 3][frame]);
    }
}
