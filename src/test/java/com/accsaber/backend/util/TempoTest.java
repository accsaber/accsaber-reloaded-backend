package com.accsaber.backend.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import com.accsaber.backend.util.Tempo.Change;

class TempoTest {

    @Test
    void secondsFollowEveryBpmChange() {
        Tempo tempo = Tempo.decode(Tempo.of(120, Stream.of(new Change(12, 240), new Change(4, 60))).encode());

        assertThat(tempo.secondsAt(4)).isEqualTo(2);
        assertThat(tempo.secondsAt(12)).isEqualTo(10);
        assertThat(tempo.secondsAt(16)).isEqualTo(11);
    }

    @Test
    void changeOnTheFirstBeatReplacesTheSongBpm() {
        assertThat(Tempo.of(120, Stream.of(new Change(0, 60))).secondsAt(3)).isEqualTo(3);
    }

    @Test
    void bpmThatCannotBePlayedIsIgnored() {
        assertThat(Tempo.of(120, Stream.of(new Change(1, 0), new Change(1, Float.NaN))).secondsAt(4)).isEqualTo(2);
        assertThat(Tempo.of(0, Stream.empty()).isKnown()).isFalse();
    }
}
