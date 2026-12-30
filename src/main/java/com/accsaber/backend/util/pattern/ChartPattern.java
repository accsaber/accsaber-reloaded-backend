package com.accsaber.backend.util.pattern;

import static com.accsaber.backend.util.pattern.ChartSwing.DOWN;
import static com.accsaber.backend.util.pattern.ChartSwing.DOWN_IN;
import static com.accsaber.backend.util.pattern.ChartSwing.DOWN_OUT;
import static com.accsaber.backend.util.pattern.ChartSwing.IN;
import static com.accsaber.backend.util.pattern.ChartSwing.OUT;
import static com.accsaber.backend.util.pattern.ChartSwing.UP;
import static com.accsaber.backend.util.pattern.ChartSwing.UP_IN;
import static com.accsaber.backend.util.pattern.ChartSwing.UP_OUT;

import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Stream;

import lombok.Getter;

public enum ChartPattern {

    OUTER_LANE("outer lane notes", step -> step.swing().isOuterLane() || step.swing().x() == 0),
    OUTER_LANE_UP("outer lane ups", step -> step.swing().isOuterLane() && step.swing().pointsTo(UP)),
    OUTER_LANE_DOWN("outer lane downs", step -> step.swing().isOuterLane() && step.swing().pointsTo(DOWN)),
    CROSSOVER("crossovers", step -> step.swing().isCrossover()),
    INNER_CROSSOVER("inner crossovers", step -> step.swing().x() == 1),
    OUTER_CROSSOVER("outer crossovers", step -> step.swing().x() == 0),
    INNER_LANE_IN("inner lane notes towards your other hand",
            step -> step.swing().isInnerLane() && step.swing().pointsTo(IN, UP_IN, DOWN_IN)),
    INNER_LANE_OUT("inner lane notes away from your other hand",
            step -> step.swing().isInnerLane() && step.swing().pointsTo(OUT, UP_OUT, DOWN_OUT)),
    FACE_NOTE("face notes", step -> (step.swing().x() == 1 || step.swing().isInnerLane()) && step.swing().y() == 1),
    ROW_CHANGE("row changes", SwingStep::changesRow),
    PALM_UP("palm ups", true, step -> step.swing().isPalmUp()),
    PALM_DOWN("palm downs", true, step -> !step.swing().dot() && step.swing().roll() <= -90),
    WRISTROLL("wristrolls", true, SwingStep::isWristroll),
    ROLL_90("90º rolls", true, step -> step.isRoll() && step.turn() == 90 && !step.isWristroll()),
    ROLL_135("135º rolls", true, step -> step.isRoll() && step.turn() > 90),
    DIAGONAL("diagonals", step -> step.swing().isDiagonal()),
    SIDEWAYS("sideways notes", step -> step.swing().isSideways()),
    BOTTOM_ROW_UPCUT("bottom row upcuts", step -> step.swing().y() == 0 && step.swing().pointsTo(UP, UP_IN, UP_OUT)),
    TOP_ROW_DOWNCUT("top row downcuts",
            step -> step.swing().y() == 2 && step.swing().pointsTo(DOWN, DOWN_IN, DOWN_OUT)),
    OUTER_LANE_INVERT("outer lane inverts",
            step -> step.swing().isOuterLane() && step.swing().pointsTo(IN)),
    STACK("stacks", step -> step.swing().isStack()),
    TOWER("towers", step -> step.swing().notes().size() > 2 && step.swing().isStack()),
    WINDOW("windows", step -> step.swing().isWindow()),
    SLIDER("sliders", step -> step.swing().isSlider()),
    DOUBLE("doubles", SwingStep::isDouble),
    HANDCLAP("handclaps", SwingStep::isHandclap),
    CROSSED_HANDS("crossed hands", SwingStep::crossesHands),
    STREAM("streams", SwingStep::stream),
    RESET("resets", SwingStep::isReset),
    ODD_RHYTHM("odd rhythms", SwingStep::oddRhythm),
    BIG_TRAVEL("notes that are far apart", SwingStep::travelsFar),
    FLICK("flicks", SwingStep::isFlick),
    BURST("bursts", SwingStep::isBurst),
    SHRADO("shrados", SwingStep::isShrado);

    private static final String TRUE_ACC = "true_acc";

    @Getter
    private final String plural;
    private final boolean turnsTheWrist;
    private final Predicate<SwingStep> found;

    ChartPattern(String plural, Predicate<SwingStep> found) {
        this(plural, false, found);
    }

    ChartPattern(String plural, boolean turnsTheWrist, Predicate<SwingStep> found) {
        this.plural = plural;
        this.turnsTheWrist = turnsTheWrist;
        this.found = found;
    }

    public boolean canBeOn(String categoryCode) {
        return !turnsTheWrist || !TRUE_ACC.equals(categoryCode);
    }

    public Stream<SwingStep> stepsIn(List<SwingStep> steps) {
        return steps.stream().filter(found);
    }

    public int[] notesIn(List<SwingStep> steps) {
        return stepsIn(steps)
                .flatMapToInt(step -> step.swing().notes().stream().mapToInt(ChartSwing.Note::index))
                .sorted()
                .toArray();
    }
}
