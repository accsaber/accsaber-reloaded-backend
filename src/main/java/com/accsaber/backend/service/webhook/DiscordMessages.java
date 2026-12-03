package com.accsaber.backend.service.webhook;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.accsaber.backend.model.entity.map.Difficulty;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

@Component
class DiscordMessages {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int MAX_TEXT = 2000;
    private static final Set<String> PLAIN = Set.of("ping", "clan.chat.message", "campaign.chat.message",
            "chat.relay.message");

    private final String site;

    DiscordMessages(@Value("${accsaber.domains}") List<String> domains) {
        this.site = "https://" + domains.get(0);
    }

    String body(String eventType, String payload) {
        ObjectNode body = MAPPER.createObjectNode();
        body.putObject("allowed_mentions").putArray("parse");
        try {
            JsonNode d = MAPPER.readTree(payload);
            if (PLAIN.contains(eventType)) {
                body.put("content", cut(plain(eventType, d)));
            } else {
                body.putArray("embeds").add(card(eventType, d));
            }
        } catch (JsonProcessingException | RuntimeException e) {
            body.remove("embeds");
            body.put("content", eventType);
        }
        return body.toString();
    }

    private static String plain(String eventType, JsonNode d) {
        return switch (eventType) {
            case "ping" -> "AccSaber webhook connected.";
            case "chat.relay.message" -> chat(d.path("message"));
            default -> chat(d);
        };
    }

    private ObjectNode card(String eventType, JsonNode d) {
        return switch (eventType) {
            case "score.submitted" -> score(d);
            case "milestone.completed" -> milestones(d);
            case "mission.completed" -> mission(d);
            case "campaign.node.completed" -> campaignNode(d);
            case "campaign.completed" -> campaignCompleted(d);
            case "crate.opened" -> crate(d);
            case "market.listing.bid", "market.listing.sold", "market.listing.extended", "market.listing.closed" ->
                listing(eventType, d);
            case "clan.war.declared", "clan.war.updated", "clan.war.ended" -> war(eventType, d);
            case "clan.war.hit", "clan.war.break" -> hit(eventType, d);
            case "clan.founded" -> image(field(text(clan(d.path(0)) + " was founded"), "Tag", t(d.path(0), "tag")),
                    d.path(0), "iconUrl");
            case "clan.alliance.formed" -> text(pair(d) + " formed an alliance");
            case "clan.alliance.ended" -> text(pair(d) + " ended their alliance");
            case "clan.rival.declared" -> text(clan(d.path(0)) + " declared " + clan(d.path(1)) + " a rival");
            case "clan.season.closed" -> season(d);
            case "clan.mission.completed" -> clanMission(d);
            case "clan.member.joined" -> text(player(d.path("player")) + " joined " + clan(d.path("clan")));
            case "clan.member.left" -> text(player(d.path("player")) + " left " + clan(d.path("clan")));
            case "clan.leveled.up" -> clanLevel(d);
            case "map.status.changed" -> mapStatus(d);
            case "map.comment.created" -> text("**" + esc(sender(d.path("comment"))) + "** commented on "
                    + map(d.path("map")) + "\n" + quote(d.path("comment")));
            case "map.vote.cast" -> mapVote(d);
            case "player.banned" -> text(player(d) + " was banned");
            case "notification.created" -> notification(d);
            case "notification.discord" -> notification(d.path("notification"));
            default -> text(eventType);
        };
    }

    private ObjectNode score(JsonNode d) {
        ObjectNode card = text(player(t(d, "userId"), t(d, "userName")) + " set **" + percent(d.path("accuracy"))
                + "** on " + map(t(d, "mapId"), t(d, "songName")) + difficulty(d));
        field(card, "AP", number(d.path("ap")));
        field(card, "Rank", d.hasNonNull("rank") ? "#" + d.path("rank").asLong() : "");
        field(card, "Misses", String.valueOf(d.path("misses").asLong() + d.path("badCuts").asLong()));
        field(card, "Mapper", esc(t(d, "mapAuthor")));
        return image(card, d, "cdnCoverUrl", "coverUrl");
    }

    private ObjectNode milestones(JsonNode d) {
        List<JsonNode> done = list(d.path("milestones"));
        Stream<String> lines = Stream.concat(
                done.stream().map(m -> "**" + esc(t(m, "title")) + "**" + after(": ", esc(t(m, "description")))),
                list(d.path("sets")).stream().map(set -> "Set complete: **" + esc(t(set, "title")) + "**"));
        double xp = Stream.concat(done.stream().map(m -> m.path("xp")),
                list(d.path("sets")).stream().map(set -> set.path("bonusXp"))).mapToDouble(JsonNode::asDouble).sum();
        return field(text(player(d.path("player")) + " completed "
                + (done.size() == 1 ? "a milestone" : done.size() + " milestones") + "\n"
                + lines.collect(Collectors.joining("\n"))), "XP", xp > 0 ? number(xp) : "");
    }

    private ObjectNode mission(JsonNode d) {
        ObjectNode card = text(player(t(d, "userId"), t(d, "userName")) + " completed the mission **"
                + esc(t(d, "templateName")) + "**" + after("\n", esc(t(d, "templateDescription"))));
        field(card, "XP", d.hasNonNull("xpAwarded") ? number(d.path("xpAwarded")) : "");
        return field(card, "Category", t(d, "categoryCode"));
    }

    private ObjectNode campaignNode(JsonNode d) {
        JsonNode node = d.path("node");
        ObjectNode card = text(player(d.path("player")) + " cleared " + map(t(node, "mapId"), t(node, "songName"))
                + difficulty(node) + " in " + campaign(d.path("campaign")));
        field(card, "Checkpoint", esc(t(node, "checkpointLabel")));
        return image(card, node, "cdnCoverUrl", "coverUrl");
    }

    private ObjectNode campaignCompleted(JsonNode d) {
        JsonNode campaign = d.path("campaign");
        ObjectNode card = text(player(d.path("player")) + " completed the campaign " + campaign(campaign));
        field(card, "Maps", campaign.path("difficultyCount").asInt() > 0 ? t(campaign, "difficultyCount") : "");
        field(card, "XP", campaign.hasNonNull("completionXp") ? number(campaign.path("completionXp")) : "");
        return image(card, campaign, "iconUrl");
    }

    private ObjectNode crate(JsonNode d) {
        JsonNode reward = d.path("open").path("reward");
        ObjectNode card = text(player(d.path("player")) + " opened **" + esc(t(d, "open.crate.name"))
                + "** and got **" + esc(t(reward, "item.name")) + "**");
        field(card, "Rarity", words(t(reward, "item.rarity")));
        field(card, "Serial", reward.hasNonNull("serialNumber") ? "#" + reward.path("serialNumber").asLong() : "");
        return image(card, reward.path("item"), "iconUrl");
    }

    private ObjectNode listing(String eventType, JsonNode d) {
        String url = site + "/market/" + t(d, "listingId");
        String by = after(" by ", player(d.path("seller")));
        String amount = "**" + number(d.path("amount")) + "**";
        ObjectNode card = text(switch (eventType) {
            case "market.listing.bid" -> player(d.path("actor")) + " bid " + amount + " on [a listing](" + url + ")"
                    + by;
            case "market.listing.sold" -> player(d.path("actor")) + " bought [a listing](" + url + ")" + by + " for "
                    + amount;
            case "market.listing.extended" -> "[A listing](" + url + ")" + by + " was extended";
            default -> "[A listing](" + url + ")" + by + " closed";
        });
        return field(card, "Ends", "market.listing.closed".equals(eventType) ? "" : when(d.path("endsAt")));
    }

    private ObjectNode war(String eventType, JsonNode d) {
        String attack = clan(d.path("attack").path("lead"));
        String defend = clan(d.path("defend").path("lead"));
        String war = "[war](" + site + "/clans/wars/" + t(d, "id") + ")";
        boolean declared = "clan.war.declared".equals(eventType);
        ObjectNode card = text(switch (eventType) {
            case "clan.war.declared" -> attack + " declared " + war + " on " + defend;
            case "clan.war.updated" -> "The " + war + " between " + attack + " and " + defend + " is now **"
                    + words(t(d, "status")) + "**";
            default -> "The " + war + " between " + attack + " and " + defend + " ended: **"
                    + words(t(d, "outcome")) + "**";
        });
        field(card, "Arena", words(t(d, "arena")));
        field(card, "Ruleset", words(t(d, "ruleset")));
        String stake = declared ? "stake" : "stakeRemaining";
        field(card, declared ? "Stake" : "Stake left",
                number(d.path("attack").path(stake)) + " vs " + number(d.path("defend").path(stake)));
        return field(card, "Starts", declared ? when(d.path("startsAt")) : "");
    }

    private ObjectNode hit(String eventType, JsonNode d) {
        String victim = player(d.path("victim"));
        String on = after(" on ", map(d.path("map")));
        if ("clan.war.break".equals(eventType)) {
            return image(text(player(d.path("attacker")) + " broke " + victim + on), d.path("map"), "cdnCoverUrl",
                    "coverUrl");
        }
        ObjectNode card = text(player(d.path("attacker")) + (d.path("chip").asBoolean() ? " chipped " : " hit ")
                + victim + " for **" + number(d.path("damage")) + "**" + on);
        field(card, "Guard left", number(d.path("guardAfter")));
        field(card, "Standing moved", number(d.path("standingMoved")));
        return image(card, d.path("map"), "cdnCoverUrl", "coverUrl");
    }

    private ObjectNode clanLevel(JsonNode d) {
        JsonNode unlocks = d.path("unlocks");
        Stream<String> capacities = unlocks.path("capacities").properties().stream()
                .map(entry -> "+" + entry.getValue().asLong() + " " + entry.getKey().replace('_', ' '));
        Stream<String> named = Stream.of(list(unlocks.path("arenas")), list(unlocks.path("rulesets")))
                .flatMap(List::stream).map(mode -> mode.asText().replace('_', ' '));
        Stream<String> cosmetics = list(unlocks.path("cosmetics")).stream().map(item -> esc(t(item, "name")));
        ObjectNode card = text(clan(d.path("clan")) + " reached level **" + d.path("level").asLong() + "**");
        return field(card, "Unlocked", Stream.of(capacities, named, cosmetics).flatMap(s -> s)
                .collect(Collectors.joining(", ")));
    }

    private ObjectNode clanMission(JsonNode d) {
        JsonNode mission = d.path("mission");
        ObjectNode card = text(clan(d.path("clan")) + " completed the clan mission **" + esc(t(mission, "name"))
                + "**" + after("\n", esc(t(mission, "description"))));
        field(card, "Top contributors", list(d.path("contributors")).stream().limit(3)
                .map(row -> player(row.path("player"))).collect(Collectors.joining(", ")));
        field(card, "Clan XP", mission.hasNonNull("clanXpReward") ? number(mission.path("clanXpReward")) : "");
        return field(card, "Standing",
                mission.hasNonNull("standingReward") ? number(mission.path("standingReward")) : "");
    }

    private ObjectNode season(JsonNode d) {
        String top = list(d.path("top")).stream().limit(3)
                .map(row -> row.path("rank").asLong() + ". " + clan(row.path("clan")) + " with "
                        + number(row.path("standing")) + " Standing")
                .collect(Collectors.joining("\n"));
        return text("Clan season [**" + esc(t(d, "season.name")) + "**](" + site + "/clans/seasons/"
                + first(d.path("season"), "slug", "id") + ") closed" + after("\n", top));
    }

    private ObjectNode mapStatus(JsonNode d) {
        JsonNode map = d.path("map");
        String status = t(d, "status").toLowerCase(Locale.ROOT);
        boolean pending = "suggested".equals(status) || "queue".equals(status);
        ObjectNode card = text(map(map) + difficulty(map) + " " + (d.path("rejected").asBoolean()
                ? pending ? "was rejected" : "was removed from ranking"
                : "suggested".equals(status) ? "was suggested for ranking" : "is now **" + status + "**"));
        field(card, "Category", t(map, "categoryName"));
        field(card, "Mapper", esc(t(map, "mapAuthor")));
        field(card, "Reason", esc(t(d, "reason")));
        return image(card, map, "cdnCoverUrl", "coverUrl");
    }

    private ObjectNode mapVote(JsonNode d) {
        JsonNode map = d.path("map");
        String vote = "**" + t(d, "vote").toLowerCase(Locale.ROOT) + "**";
        ObjectNode card = text((d.path("updated").asBoolean() ? "A vote changed to " + vote : "A new " + vote
                + " vote") + " on " + map(map) + difficulty(map));
        field(card, "Reason", esc(t(d, "reason")));
        field(card, "Current rating", String.format(Locale.ROOT, "%+d", d.path("rating").asLong()));
        return image(card, map, "cdnCoverUrl", "coverUrl");
    }

    private ObjectNode notification(JsonNode d) {
        String link = t(d, "linkTo");
        String title = esc(t(d, "title"));
        return text(link.startsWith("/") ? "[" + title + "](" + site + link + ")" : title);
    }

    private static String chat(JsonNode d) {
        if (d.hasNonNull("event")) {
            return "**" + esc(t(d, "subject.name")) + "** " + words(t(d, "event"));
        }
        return "**" + esc(sender(d)) + "**: " + Stream.concat(Stream.of(t(d, "content")),
                list(d.path("attachments")).stream().map(file -> t(file, "url")))
                .filter(part -> !part.isEmpty())
                .collect(Collectors.joining("\n"));
    }

    private static String sender(JsonNode message) {
        return message.hasNonNull("senderName") ? t(message, "senderName") : t(message, "author.name");
    }

    private static String quote(JsonNode message) {
        return t(message, "content").lines().map(line -> "> " + line).collect(Collectors.joining("\n"));
    }

    private String player(JsonNode ref) {
        return player(t(ref, "id"), t(ref, "name"));
    }

    private String player(String id, String name) {
        return link(name, "/players/" + id);
    }

    private String clan(JsonNode ref) {
        return link(t(ref, "name"), "/clans/" + first(ref, "slug", "id"));
    }

    private String campaign(JsonNode ref) {
        return link(t(ref, "name"), "/campaigns/" + t(ref, "id"));
    }

    private String map(JsonNode ref) {
        return map(t(ref, "mapId"), t(ref, "songName"));
    }

    private String map(String mapId, String songName) {
        return link(songName, "/maps/" + mapId);
    }

    private String pair(JsonNode d) {
        return clan(d.path(0)) + " and " + clan(d.path(1));
    }

    private String link(String label, String path) {
        return label.isEmpty() ? "" : "[**" + esc(label) + "**](" + site + path + ")";
    }

    private static ObjectNode text(String description) {
        return MAPPER.createObjectNode().put("description", cut(description));
    }

    private static ObjectNode field(ObjectNode card, String name, String value) {
        if (!value.isEmpty()) {
            card.withArray("fields").addObject().put("name", name).put("value", value).put("inline", true);
        }
        return card;
    }

    private static ObjectNode image(ObjectNode card, JsonNode source, String... fields) {
        String url = first(source, fields);
        if (url.startsWith("http")) {
            card.putObject("thumbnail").put("url", url);
        }
        return card;
    }

    private static String first(JsonNode node, String... fields) {
        return Stream.of(fields).map(field -> t(node, field)).filter(value -> !value.isEmpty()).findFirst()
                .orElse("");
    }

    private static List<JsonNode> list(JsonNode array) {
        return StreamSupport.stream(array.spliterator(), false).toList();
    }

    private static String difficulty(JsonNode d) {
        String name = t(d, "difficulty");
        return Stream.of(Difficulty.values()).filter(difficulty -> difficulty.name().equals(name))
                .map(difficulty -> " (" + difficulty.getLabel() + ")").findFirst().orElse("");
    }

    private static String when(JsonNode instant) {
        if (instant.isMissingNode() || instant.isNull()) {
            return "";
        }
        long seconds = instant.isNumber() ? instant.asLong() : Instant.parse(instant.asText()).getEpochSecond();
        return "<t:" + seconds + ":R>";
    }

    private static String after(String prefix, String value) {
        return value.isEmpty() ? "" : prefix + value;
    }

    private static String words(String name) {
        return name.toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    private static String esc(String text) {
        return text.replaceAll("([\\\\*_~`|\\[\\]])", "\\\\$1");
    }

    private static String cut(String text) {
        return text.length() > MAX_TEXT ? text.substring(0, MAX_TEXT) : text;
    }

    private static String t(JsonNode node, String path) {
        for (String part : path.split("\\.")) {
            node = node.path(part);
        }
        return node.asText("");
    }

    private static String number(JsonNode value) {
        return number(value.asDouble());
    }

    private static String number(double number) {
        return number == Math.rint(number) ? String.valueOf((long) number) : String.format(Locale.ROOT, "%.2f", number);
    }

    private static String percent(JsonNode value) {
        double accuracy = value.asDouble();
        return String.format(Locale.ROOT, "%.2f%%", accuracy <= 1 ? accuracy * 100 : accuracy);
    }
}
