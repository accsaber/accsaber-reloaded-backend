package com.accsaber.backend.util;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class NoteLayoutsTest {

    @Test
    void storedLayoutReadsBackTheSame() {
        List<ChartNote> notes = List.of(new ChartNote(1.5f, 1, 0, 0, 1), new ChartNote(4, 3, 2, 1, 8));

        assertThat(NoteLayouts.decode(NoteLayouts.encode(notes))).isEqualTo(notes);
    }
}
