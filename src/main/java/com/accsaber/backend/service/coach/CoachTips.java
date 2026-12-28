package com.accsaber.backend.service.coach;

import com.accsaber.backend.util.pattern.ChartPattern;

final class CoachTips {

    private CoachTips() {
    }

    static String of(ChartPattern pattern) {
        return switch (pattern) {
            case OUTER_LANE ->
                "Attempt a bigger figure 8, and get your body closer to the outer lane while you're at it.";
            case OUTER_LANE_UP ->
                "Cheese the angle here! Cut them diagonally outward in one direct swing so you don't have to circle.";
            case OUTER_LANE_DOWN -> "You can cheese the angle here too, one direct swing tilted a bit outward.";
            case CROSSOVER ->
                "Go for a direct hit with as little circling as you can, and move your body with the note. Hilting "
                        + "these is extremely hard if you don't.";
            case INNER_LANE_IN, INNER_LANE_OUT ->
                "Reset your swing to the center of your body, then swing up or down and cheese the angle if you have "
                        + "the time.";
            case FACE_NOTE -> "Reset your swing to the center of your body, then cut them straight.";
            case LANE_CHANGE ->
                "You have time on most of these. Reset to the center of your body and go for a shorter, more precise "
                        + "swing.";
            case ROW_CHANGE ->
                "Hilting is your biggest friend here. Reset to the center and swing to the next note calmly, they're "
                        + "easier than they look.";
            case PALM_UP ->
                "Rotate your wrist more and bring your arm towards the opposite side of your face. If you prefer "
                        + "hitting them sideways, angle cheese them instead.";
            case PALM_DOWN -> "Hit them sideways. If the note before was a palm up, you can go straight out of it.";
            case WRISTROLL, ROLL_90 ->
                "Rotate your wrist more, or cheese the angle a bit better if you prefer hitting them sideways.";
            case ROLL_135 -> "You get plenty of time to reposition here. Reset to the center, then hit the next note.";
            case DIAGONAL -> "Hit them as straight from the center as possible.";
            case SIDEWAYS -> "Angle cheese them! Go straight from the center of your body to the note.";
            case BOTTOM_ROW_UPCUT ->
                "Lower your body a bit, it helps you pick up more swing before the note. The more centered your "
                        + "swings, the better.";
            case TOP_ROW_DOWNCUT -> "Let them come a bit closer and hit them with the hilt of your saber.";
            case OUTER_LANE_INVERT ->
                "These are extremely hard. Reposition your body to the outer lane and try to cheese the angle.";
            case STACK ->
                "Treat the stack as one swing on the furthest note. If it's on the outer lane, move your body "
                        + "towards it.";
            case TOWER -> "Treat the whole tower as one swing on the furthest note, and keep it straight.";
            case WINDOW -> "One swing on the furthest note, straight, like if the window was a single note.";
            case SLIDER ->
                "Same as stacks, one swing on the furthest note, but relax the swing even more and go slower.";
            case DOUBLE ->
                "If they're mirrored, do the same motion with both hands. If they're not, focus on the hand that has "
                        + "it harder.";
            case HANDCLAP, CROSSED_HANDS ->
                "Swing one hand before the other, even if it costs you timing. Newer maps don't have these, so "
                        + "they're not a priority to practice.";
            case STREAM ->
                "Streams are just the same angles from the slower sections. Focus on the motion you use there and do "
                        + "the same here.";
            case RESET -> "Reset a bit earlier, in a central position that's comfortable for you.";
            case ODD_RHYTHM -> "Raise the volume of the music! Almost all maps here follow it closely.";
            case BIG_TRAVEL -> "Relax your swings a bit more on these.";
            case FLICK, BURST ->
                "You have a lot more time to hit these than you think. Don't panic, that's what makes the movement "
                        + "erratic.";
            case SHRADO -> "Reset your saber to its original position first, it helps a lot with these.";
        };
    }
}
