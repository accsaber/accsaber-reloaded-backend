package com.accsaber.backend.service.score;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import com.accsaber.backend.service.score.ReplayMotion.HsvConfig;

class ScoreSaberHsvTest {

    @Test
    void hsvJudgmentsArePackedFromTheHighestDown() {
        ByteBuffer hsv = ByteBuffer.wrap(ScoreSaberHsv.pack(new HsvConfig(true, PlayRecordings.HSV_CONFIG)).orElseThrow())
                .order(ByteOrder.LITTLE_ENDIAN);

        byte[] start = new byte[7];
        hsv.get(start);
        assertThat(start).containsExactly(3, 0, 0, 4, 0, 0, 0);
        assertThat(hsv.get()).isEqualTo((byte) 2);
        assertThat(List.of(hsv.getShort(), hsv.getShort())).containsExactly((short) 115, (short) 2);
        byte[] textAndColor = new byte[7];
        hsv.get(textAndColor);
        assertThat(textAndColor).containsExactly('%', 's', 255, 0, 51, 255, 0);
        assertThat(hsv.getShort()).isZero();
    }

    @Test
    void longHsvListsAreShortened() {
        String thresholds = IntStream.rangeClosed(1, 40).mapToObj(threshold -> "{\"threshold\":" + threshold + "}")
                .collect(Collectors.joining(",", "[", "]"));
        String misses = IntStream.rangeClosed(1, 40).mapToObj(miss -> "{\"text\":\"" + miss + "\"}")
                .collect(Collectors.joining(",", "[", "]"));
        byte[] packed = ScoreSaberHsv.pack(new HsvConfig(false, "{\"judgments\":" + thresholds
                + ",\"beforeCutAngleJudgments\":" + thresholds + ",\"missDisplays\":" + misses + "}")).orElseThrow();
        ByteBuffer hsv = ByteBuffer.wrap(packed).order(ByteOrder.LITTLE_ENDIAN);
        int judgments = 7;
        int beforeCut = judgments + 1 + 32 * 9 + 12;

        assertThat(hsv.get(judgments)).isEqualTo((byte) 32);
        assertThat(IntStream.range(0, 32).map(i -> hsv.getShort(judgments + 1 + i * 9)))
                .containsExactlyElementsOf(IntStream.range(0, 32).mapToObj(i -> i == 31 ? 1 : 40 - i).toList());
        assertThat(hsv.get(beforeCut)).isEqualTo((byte) 32);
        assertThat(IntStream.range(0, 32).map(i -> hsv.getShort(beforeCut + 1 + i * 4)))
                .containsExactlyElementsOf(IntStream.range(0, 32).mapToObj(i -> 40 - i).toList());
        assertThat(packed).endsWith('3', '2', 255, 255, 255, 255);
    }

    @Test
    void hsvConfigThatDoesNotFitIsLeftOut() {
        assertThat(ScoreSaberHsv.pack(new HsvConfig(false, "not json"))).isEmpty();
        assertThat(ScoreSaberHsv.pack(new HsvConfig(false,
                "{\"judgments\":[{\"text\":\"" + "a".repeat(513) + "\"}]}"))).isEmpty();
    }
}
