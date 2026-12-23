package com.accsaber.backend.service.score;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;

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
    void hsvConfigThatDoesNotFitIsLeftOut() {
        assertThat(ScoreSaberHsv.pack(new HsvConfig(false, "not json"))).isEmpty();
        assertThat(ScoreSaberHsv.pack(new HsvConfig(false, "{\"judgments\":[" + "{},".repeat(33) + "]}"))).isEmpty();
        assertThat(ScoreSaberHsv.pack(new HsvConfig(false,
                "{\"judgments\":[{\"text\":\"" + "a".repeat(513) + "\"}]}"))).isEmpty();
    }
}
