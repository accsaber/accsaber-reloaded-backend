package com.accsaber.backend.websocket.server;

import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.util.MultiValueMap;
import org.springframework.web.socket.WebSocketHandler;

import com.accsaber.backend.model.entity.application.ApplicationScope;
import com.accsaber.backend.repository.clan.ClanMemberRepository;
import com.accsaber.backend.security.PlayerTokenResolver;
import com.accsaber.backend.service.clan.ClanPermission;
import com.accsaber.backend.util.Slugs;

@Component
public class ClanChatHandshakeInterceptor extends PlayerHandshakeInterceptor {

    static final String ATTR_CLAN_ID = "clanId";

    private final ClanMemberRepository memberRepository;

    public ClanChatHandshakeInterceptor(PlayerTokenResolver playerTokenResolver,
            ClanMemberRepository memberRepository) {
        super(playerTokenResolver);
        this.memberRepository = memberRepository;
    }

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
            WebSocketHandler wsHandler, Map<String, Object> attributes) {
        MultiValueMap<String, String> params = queryParams(request.getURI());
        UUID clanId = Slugs.uuidOrNull(params.getFirst("clanId"));
        if (clanId == null) {
            response.setStatusCode(HttpStatus.BAD_REQUEST);
            return false;
        }
        PlayerTokenResolver.Resolution resolution = authenticate(params, response, attributes,
                ApplicationScope.CLANS_CHAT_READ);
        if (!resolution.accepted()) {
            return false;
        }
        Long userId = resolution.user().getId();
        boolean application = resolution.live() != null;
        if (memberRepository.findOpenByClanIdAndUserId(clanId, userId)
                .filter(member -> !application || member.getRole().isAtLeast(ClanPermission.RELAY_CHAT.getMinimum()))
                .isEmpty()) {
            response.setStatusCode(HttpStatus.FORBIDDEN);
            return false;
        }
        attributes.put(ATTR_CLAN_ID, clanId);
        attributes.put(ATTR_USER_ID, userId);
        return true;
    }
}
