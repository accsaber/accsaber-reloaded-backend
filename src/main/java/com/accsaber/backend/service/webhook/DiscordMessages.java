package com.accsaber.backend.service.webhook;

import java.util.Locale;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

final class DiscordMessages {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final int MAX_CONTENT = 2000;

    private DiscordMessages() {
    }

    static String body(String eventType, String payload) {
        String line;
        try {
            line = line(eventType, MAPPER.readTree(payload));
        } catch (JsonProcessingException | RuntimeException e) {
            line = eventType;
        }
        ObjectNode body = MAPPER.createObjectNode();
        body.put("content", line.length() > MAX_CONTENT ? line.substring(0, MAX_CONTENT) : line);
        body.putObject("allowed_mentions").putArray("parse");
        return body.toString();
    }

    private static String line(String eventType, JsonNode d) {
        return switch (eventType) {
            case "ping" -> "AccSaber webhook connected.";
            case "score.submitted" -> bold(t(d, "userName")) + " set " + percent(d.path("accuracy")) + " on "
                    + bold(t(d, "songName")) + " (" + t(d, "difficulty") + ") for " + number(d.path("ap")) + " AP";
            case "milestone.completed" -> bold(t(d, "player.name")) + " completed " + names(d.path("milestones"),
                    "title");
            case "mission.completed" -> bold(t(d, "userName")) + " completed the mission " + t(d, "templateName");
            case "campaign.node.completed" -> bold(t(d, "player.name")) + " cleared " + t(d, "node.songName")
                    + " in " + bold(t(d, "campaign.name"));
            case "campaign.completed" -> bold(t(d, "player.name")) + " completed the campaign "
                    + bold(t(d, "campaign.name"));
            case "crate.opened" -> bold(t(d, "player.name")) + " opened " + t(d, "open.crate.name") + " and got "
                    + bold(t(d, "open.reward.item.name"));
            case "market.listing.bid" -> bold(t(d, "actor.name")) + " bid " + number(d.path("amount"))
                    + " on a listing by " + t(d, "seller.name");
            case "market.listing.sold" -> bold(t(d, "actor.name")) + " bought a listing by " + t(d, "seller.name")
                    + " for " + number(d.path("amount"));
            case "market.listing.extended" -> "A listing by " + t(d, "seller.name") + " was extended";
            case "market.listing.closed" -> "A listing by " + t(d, "seller.name") + " closed";
            case "clan.war.declared" -> bold(t(d, "attack.lead.name")) + " declared war on "
                    + bold(t(d, "defend.lead.name"));
            case "clan.war.updated" -> war(d) + " changed (" + t(d, "status") + ")";
            case "clan.war.ended" -> war(d) + " ended (" + t(d, "outcome") + ")";
            case "clan.war.hit" -> bold(t(d, "attacker.name")) + " hit " + t(d, "victim.name") + " for "
                    + number(d.path("damage")) + " on " + t(d, "map.songName");
            case "clan.war.break" -> bold(t(d, "attacker.name")) + " broke " + bold(t(d, "victim.name"));
            case "clan.founded" -> bold(t(d.path(0), "name")) + " was founded";
            case "clan.alliance.formed" -> pair(d) + " formed an alliance";
            case "clan.alliance.ended" -> pair(d) + " ended their alliance";
            case "clan.rival.declared" -> bold(t(d.path(0), "name")) + " declared " + bold(t(d.path(1), "name"))
                    + " a rival";
            case "clan.season.closed" -> "Clan season " + bold(t(d, "season.name")) + " closed";
            case "map.status.changed" -> bold(t(d, "map.songName")) + " (" + t(d, "map.difficulty") + ") "
                    + (d.path("rejected").asBoolean() ? "was removed from ranking"
                            : "SUGGESTED".equalsIgnoreCase(t(d, "status")) ? "was suggested for ranking"
                                    : "is now " + t(d, "status").toLowerCase(Locale.ROOT));
            case "player.banned" -> bold(t(d, "name")) + " was banned";
            case "notification.created" -> t(d, "title");
            case "notification.discord" -> t(d, "notification.title");
            case "clan.chat.message", "campaign.chat.message" -> chat(d);
            case "chat.relay.message" -> chat(d.path("message"));
            case "map.comment.created" -> chat(d.path("comment")) + " (on " + t(d, "map.songName") + ")";
            default -> eventType;
        };
    }

    private static String chat(JsonNode d) {
        if (d.hasNonNull("event")) {
            return "[" + t(d, "event") + "] " + t(d, "subject.name");
        }
        String sender = d.hasNonNull("senderName") ? t(d, "senderName") : t(d, "author.name");
        return bold(sender) + ": " + Stream.concat(Stream.of(t(d, "content")),
                StreamSupport.stream(d.path("attachments").spliterator(), false).map(file -> t(file, "url")))
                .filter(part -> !part.isEmpty())
                .collect(Collectors.joining("\n"));
    }

    private static String war(JsonNode d) {
        return "The war between " + bold(t(d, "attack.lead.name")) + " and " + bold(t(d, "defend.lead.name"));
    }

    private static String pair(JsonNode d) {
        return bold(t(d.path(0), "name")) + " and " + bold(t(d.path(1), "name"));
    }

    private static String names(JsonNode list, String field) {
        return StreamSupport.stream(list.spliterator(), false)
                .map(node -> node.path(field).asText())
                .collect(Collectors.joining(", "));
    }

    private static String t(JsonNode node, String path) {
        for (String part : path.split("\\.")) {
            node = node.path(part);
        }
        return node.asText("");
    }

    private static String bold(String text) {
        return text.isEmpty() ? text : "**" + text + "**";
    }

    private static String number(JsonNode value) {
        double number = value.asDouble();
        return number == Math.rint(number) ? String.valueOf((long) number) : String.format(Locale.ROOT, "%.2f", number);
    }

    private static String percent(JsonNode value) {
        double accuracy = value.asDouble();
        return String.format(Locale.ROOT, "%.2f%%", accuracy <= 1 ? accuracy * 100 : accuracy);
    }
}
