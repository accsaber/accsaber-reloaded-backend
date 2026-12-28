package com.accsaber.backend.util;

import java.util.Locale;

import com.accsaber.backend.model.dto.MissionNoteTarget;
import com.accsaber.backend.model.entity.map.MapDifficulty;

public final class MissionDescriptionRenderer {

    private MissionDescriptionRenderer() {
    }

    public record Values(
            Integer count,
            Integer rank,
            Integer xp,
            Double acc,
            Double ap,
            Integer score,
            Double thresholdAp,
            Integer streak,
            Integer days,
            String mapName,
            String playerName,
            String categoryName,
            MissionNoteTarget notes) {
    }

    public static String render(String template, Values v) {
        if (template == null || template.isBlank())
            return template;
        String out = template;
        if (out.contains("{count}"))
            out = out.replace("{count}", v.count() != null ? v.count().toString() : "?")
                    .replace("{s}", Integer.valueOf(1).equals(v.count()) ? "" : "s");
        if (out.contains("{rank}"))
            out = out.replace("{rank}", v.rank() != null ? v.rank().toString() : "?");
        if (out.contains("{xp}"))
            out = out.replace("{xp}", v.xp() != null ? v.xp().toString() : "?");
        if (out.contains("{acc}"))
            out = out.replace("{acc}", formatAcc(v.acc()));
        if (out.contains("{ap}"))
            out = out.replace("{ap}", formatAp(v.ap()));
        if (out.contains("{score}"))
            out = out.replace("{score}", v.score() != null ? v.score().toString() : "?");
        if (out.contains("{threshold}"))
            out = out.replace("{threshold}", formatAp(v.thresholdAp()));
        if (out.contains("{streak}"))
            out = out.replace("{streak}", v.streak() != null ? v.streak().toString() : "?");
        if (out.contains("{days}"))
            out = out.replace("{days}", v.days() != null ? v.days().toString() : "?");
        if (out.contains("{map}"))
            out = out.replace("{map}", v.mapName() != null ? v.mapName() : "a ranked map");
        if (out.contains("{player}"))
            out = out.replace("{player}", v.playerName() != null ? v.playerName() : "another player");
        if (out.contains("{category}"))
            out = out.replace("{category}", v.categoryName() != null ? v.categoryName() : "any category");
        return v.notes() == null ? out : renderNotes(out, v.notes());
    }

    private static String renderNotes(String template, MissionNoteTarget notes) {
        return template
                .replace("{notes}", String.valueOf(notes.to() - notes.from()))
                .replace("{half}", notes.from() == 0 ? "first half" : "second half")
                .replace("{cut}", String.valueOf(notes.cut()))
                .replace("{average}", formatCut(notes.average()))
                .replace("{pattern}", notes.pattern() != null ? notes.pattern().getPlural() : "your notes")
                .replace("{from}", formatTime(notes.startsAt()))
                .replace("{to}", formatTime(notes.endsAt()));
    }

    private static String formatCut(Double cut) {
        return cut == null ? "?" : String.format(Locale.ROOT, "%.2f", cut);
    }

    private static String formatTime(Double seconds) {
        return seconds == null ? "?" : Texts.clock(seconds);
    }

    public static String formatMap(MapDifficulty difficulty) {
        if (difficulty == null || difficulty.getMap() == null)
            return null;
        String song = difficulty.getMap().getSongName();
        String diff = difficulty.getDifficulty() != null ? difficulty.getDifficulty().name() : null;
        return diff != null ? song + " (" + diff + ")" : song;
    }

    private static String formatAcc(Double acc) {
        if (acc == null)
            return "?";
        return Rounding.round(acc * 100, 2) + "%";
    }

    private static String formatAp(Double ap) {
        if (ap == null)
            return "?";
        return String.valueOf((long) Rounding.round(ap, 0));
    }
}
