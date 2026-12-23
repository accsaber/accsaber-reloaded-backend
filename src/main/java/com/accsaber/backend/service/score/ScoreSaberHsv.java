package com.accsaber.backend.service.score;

import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Stream;

import com.accsaber.backend.service.score.ReplayMotion.HsvConfig;
import com.accsaber.backend.util.LittleEndianWriter;

import tools.jackson.core.JacksonException;
import tools.jackson.core.json.JsonReadFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

final class ScoreSaberHsv {

    private static final JsonMapper MAPPER = JsonMapper.builder()
            .enable(JsonReadFeature.ALLOW_JAVA_COMMENTS, JsonReadFeature.ALLOW_TRAILING_COMMA)
            .build();
    private static final List<String> DISPLAY_MODES = List.of("none", "format", "textonly", "numeric", "scoreontop",
            "directions");
    private static final List<String> BAD_CUT_TYPES = List.of("all", "wrongdirection", "wrongcolor", "bomb");
    private static final int MAX_ENTRIES = 32;
    private static final int MAX_TEXT_BYTES = 512;
    private static final int FIXED_POSITION = 1;
    private static final int TARGET_OFFSET = 2;
    private static final int CHAIN_LINK = 16;

    private ScoreSaberHsv() {
    }

    static Optional<byte[]> pack(HsvConfig config) {
        try {
            JsonNode profile = MAPPER.readTree(config.json());
            return fits(profile) ? Optional.of(pack(profile, config.quest())) : Optional.empty();
        } catch (JacksonException e) {
            return Optional.empty();
        }
    }

    private static boolean fits(JsonNode profile) {
        return !profile.path("judgments").isEmpty()
                && profile.findValues("text").stream().allMatch(text -> bytesOf(text).length <= MAX_TEXT_BYTES);
    }

    private static byte[] bytesOf(JsonNode text) {
        return text.asString("").getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] pack(JsonNode profile, boolean quest) {
        boolean legacy = !profile.hasNonNull("majorVersion");
        JsonNode position = profile.path("fixedPosition");
        JsonNode offset = profile.path("targetPositionOffset");
        JsonNode chainLink = profile.path("chainLinkDisplay");
        LittleEndianWriter packed = new LittleEndianWriter().putByte(3).putByte(0).putByte(0)
                .putByte(indexIn(DISPLAY_MODES, profile.path("displayMode"), legacy ? 4 : 0, 1))
                .putByte((position.isContainer() ? FIXED_POSITION : 0) | (offset.isContainer() ? TARGET_OFFSET : 0)
                        | (chainLink.isObject() ? CHAIN_LINK : 0));
        Stream.of(position, offset).filter(JsonNode::isContainer)
                .forEach(vector -> packed.putFloats(axis(vector, 0, "x", 0), axis(vector, 1, "y", 0),
                        axis(vector, 2, "z", 0)));
        packed.putByte(Math.clamp(timeSetting(profile, "DecimalPrecision", quest).asInt(legacy ? 0 : 1), 0, 99))
                .putByte(Math.clamp(timeSetting(profile, "DecimalOffset", quest).asInt(legacy ? 0 : 2), 0, 38));
        putJudgments(packed, profile.path("judgments"));
        JsonNode chainHeads = profile.path("chainHeadJudgments");
        putJudgments(packed, chainHeads.isEmpty() ? MAPPER.readTree("[{\"text\":\"%s\"}]") : chainHeads);
        if (chainLink.isObject()) {
            putColoredText(packed, chainLink);
        }
        putSegments(packed, profile.path("beforeCutAngleJudgments"));
        putSegments(packed, profile.path("accuracyJudgments"));
        putSegments(packed, profile.path("afterCutAngleJudgments"));
        putList(packed, sorted(timeSetting(profile, "Judgments", quest)), segment -> {
            packed.putFloats((float) segment.path("threshold").asDouble(0));
            putText(packed, segment);
        });
        putList(packed, profile.path("badCutDisplays").valueStream(), display -> {
            putColoredText(packed, display);
            packed.putByte(indexIn(BAD_CUT_TYPES, display.path("type"), 0, 0));
        });
        putList(packed, profile.path("missDisplays").valueStream(), miss -> putColoredText(packed, miss));
        return packed.toByteArray();
    }

    private static JsonNode timeSetting(JsonNode profile, String name, boolean quest) {
        String questName = "timeDependency" + name;
        String pcName = "timeDependence" + name;
        String first = quest ? questName : pcName;
        return profile.path(profile.hasNonNull(first) ? first : quest ? pcName : questName);
    }

    private static int indexIn(List<String> names, JsonNode value, int missing, int unknown) {
        if (value.isMissingNode() || value.isNull()) {
            return missing;
        }
        int index = value.isNumber() ? value.asInt(unknown)
                : names.indexOf(value.asString("").replace("_", "").toLowerCase(Locale.ROOT));
        return index >= 0 && index < names.size() ? index : unknown;
    }

    private static void putJudgments(LittleEndianWriter packed, JsonNode judgments) {
        List<JsonNode> sorted = sorted(judgments).toList();
        Stream<JsonNode> highest = sorted.stream().limit(MAX_ENTRIES - 1);
        Stream<JsonNode> lowest = sorted.stream().skip(Math.max(MAX_ENTRIES, sorted.size()) - 1);
        putList(packed, Stream.concat(highest, lowest), judgment -> {
            putThreshold(packed, judgment);
            putColoredText(packed, judgment);
            packed.putFlag(judgment.path("fade").asBoolean(false));
        });
    }

    private static void putSegments(LittleEndianWriter packed, JsonNode segments) {
        putList(packed, sorted(segments), segment -> {
            putThreshold(packed, segment);
            putText(packed, segment);
        });
    }

    private static Stream<JsonNode> sorted(JsonNode entries) {
        return entries.valueStream()
                .sorted(Comparator.comparingDouble((JsonNode entry) -> entry.path("threshold").asDouble(0)).reversed());
    }

    private static void putList(LittleEndianWriter packed, Stream<JsonNode> entries, Consumer<JsonNode> put) {
        List<JsonNode> list = entries.limit(MAX_ENTRIES).toList();
        packed.putByte(list.size());
        list.forEach(put);
    }

    private static void putThreshold(LittleEndianWriter packed, JsonNode entry) {
        packed.putShort(Math.clamp(entry.path("threshold").asInt(0), 0, 0xffff));
    }

    private static void putText(LittleEndianWriter packed, JsonNode entry) {
        byte[] text = bytesOf(entry.path("text"));
        packed.putShort(text.length).putBytes(text);
    }

    private static void putColoredText(LittleEndianWriter packed, JsonNode entry) {
        JsonNode color = entry.path("color");
        putText(packed, entry);
        packed.putByte(channel(color, 0, "r")).putByte(channel(color, 1, "g")).putByte(channel(color, 2, "b"))
                .putByte(255);
    }

    private static int channel(JsonNode color, int index, String name) {
        return Math.round(Math.clamp(axis(color, index, name, 1), 0f, 1f) * 255);
    }

    private static float axis(JsonNode vector, int index, String name, float missing) {
        JsonNode value = vector.isArray() ? vector.path(index)
                : vector.path(vector.has(name) ? name : name.toUpperCase(Locale.ROOT));
        return (float) value.asDouble(missing);
    }
}
