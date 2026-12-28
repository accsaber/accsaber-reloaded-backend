package com.accsaber.backend.service.coach;

import java.util.Locale;

final class CoachTexts {

    private static final String[] HANDS = { "left", "right" };

    private CoachTexts() {
    }

    static String hand(int hand) {
        return HANDS[hand];
    }

    static String id(String tip, Integer hand) {
        String name = tip.toLowerCase(Locale.ROOT).replace('_', '-');
        return hand == null ? name : name + "-" + hand(hand);
    }

    static String percent(double value) {
        return String.format(Locale.ROOT, "%.1f%%", value);
    }
}
