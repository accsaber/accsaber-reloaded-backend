package com.accsaber.backend.model.entity.application;

import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum ApplicationScope {
    IDENTIFY("identify"),
    PROFILE_WRITE("profile.write"),
    SETTINGS_READ("settings.read"),
    MISSIONS_READ("missions.read"),
    NOTIFICATIONS_READ("notifications.read"),
    NOTIFICATIONS_WRITE("notifications.write"),
    RELATIONS_WRITE("relations.write"),
    MAPS_COMMENT("maps.comment"),
    CLANS_CHAT_READ("clans.chat.read"),
    CLANS_CHAT_WRITE("clans.chat.write"),
    CAMPAIGNS_CHAT_READ("campaigns.chat.read"),
    CAMPAIGNS_CHAT_WRITE("campaigns.chat.write"),
    SUPPORTERS_MANAGE("supporters.manage", true),
    MAPS_COMMENTS_BRIDGE("maps.comments.bridge", true),
    NOTIFICATIONS_RELAY("notifications.relay", true),
    CHATS_RELAY("chats.relay", true),
    WEBHOOKS_MANAGE("webhooks.manage", true);

    private static final Map<String, ApplicationScope> BY_WIRE = Arrays.stream(values())
            .collect(Collectors.toUnmodifiableMap(ApplicationScope::wire, Function.identity()));

    private final String wire;
    private final boolean applicationOnly;

    ApplicationScope(String wire) {
        this(wire, false);
    }

    ApplicationScope(String wire, boolean applicationOnly) {
        this.wire = wire;
        this.applicationOnly = applicationOnly;
    }

    public boolean applicationOnly() {
        return applicationOnly;
    }

    @JsonValue
    public String wire() {
        return wire;
    }

    @JsonCreator
    public static ApplicationScope fromWire(String value) {
        ApplicationScope scope = BY_WIRE.get(value);
        if (scope == null) {
            throw new IllegalArgumentException("Unknown scope: " + value);
        }
        return scope;
    }

    public static Set<ApplicationScope> parse(String spaceDelimited) {
        Set<ApplicationScope> scopes = EnumSet.noneOf(ApplicationScope.class);
        if (spaceDelimited == null || spaceDelimited.isBlank()) {
            return scopes;
        }
        for (String value : spaceDelimited.trim().split(" +")) {
            scopes.add(fromWire(value));
        }
        return scopes;
    }

    public static String join(Collection<ApplicationScope> scopes) {
        return scopes.stream().sorted().map(ApplicationScope::wire).collect(Collectors.joining(" "));
    }
}
