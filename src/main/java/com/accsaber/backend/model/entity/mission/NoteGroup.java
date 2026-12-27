package com.accsaber.backend.model.entity.mission;

import java.util.function.Predicate;

import com.accsaber.backend.util.ChartNote;

public enum NoteGroup {
    left_hand("left hand", note -> note.hand() == 0),
    right_hand("right hand", note -> note.hand() == 1),
    top_row("top row", note -> note.y() == 2),
    middle_row("middle row", note -> note.y() == 1),
    bottom_row("bottom row", note -> note.y() == 0),
    outer_lanes("outer lane", note -> note.x() == 0 || note.x() == 3),
    inner_lanes("inner lane", note -> note.x() == 1 || note.x() == 2),
    upcuts("upcut", NoteGroup::isUpcut),
    downcuts("downcut", NoteGroup::isDowncut),
    sideways("sideways", note -> note.direction() == 2 || note.direction() == 3),
    dots("dot", note -> note.direction() == 8),
    inverts("inverted", note -> note.y() == 0 && isUpcut(note) || note.y() == 2 && isDowncut(note));

    private final String label;
    private final Predicate<ChartNote> covers;

    NoteGroup(String label, Predicate<ChartNote> covers) {
        this.label = label;
        this.covers = covers;
    }

    public String getLabel() {
        return label;
    }

    public boolean covers(ChartNote note) {
        return covers.test(note);
    }

    private static boolean isUpcut(ChartNote note) {
        return note.direction() == 0 || note.direction() == 4 || note.direction() == 5;
    }

    private static boolean isDowncut(ChartNote note) {
        return note.direction() == 1 || note.direction() == 6 || note.direction() == 7;
    }
}
