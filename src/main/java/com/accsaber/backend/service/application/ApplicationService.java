package com.accsaber.backend.service.application;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.accsaber.backend.exception.ForbiddenException;
import com.accsaber.backend.exception.ValidationException;
import com.accsaber.backend.model.dto.request.application.ApplicationRequest;
import com.accsaber.backend.model.dto.response.application.ApplicationCredentialsResponse;
import com.accsaber.backend.model.dto.response.application.ApplicationResponse;
import com.accsaber.backend.model.dto.response.application.AuthorizedPlayerResponse;
import com.accsaber.backend.model.entity.application.Application;
import com.accsaber.backend.repository.application.ApplicationGrantRepository;
import com.accsaber.backend.repository.application.ApplicationRepository;
import com.accsaber.backend.repository.user.UserRepository;
import com.accsaber.backend.util.Texts;
import com.accsaber.backend.util.Tokens;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class ApplicationService {

    private static final Set<String> LOOPBACK_HOSTS = Set.of("localhost", "127.0.0.1", "[::1]");

    private final ApplicationRepository applicationRepository;
    private final ApplicationGrantRepository grantRepository;
    private final UserRepository userRepository;
    private final ApplicationRevocations revocations;
    private final ApplicationRules rules;
    private final ApplicationMapper mapper;

    @Transactional(readOnly = true)
    public ApplicationResponse findActive(UUID id) {
        return mapper.toResponse(applicationRepository.requireActive(id));
    }

    @Transactional(readOnly = true)
    public List<ApplicationResponse> findOwned(Long ownerId) {
        return applicationRepository.findByOwner_IdOrderByCreatedAtDesc(ownerId).stream()
                .map(mapper::toResponse)
                .toList();
    }

    @Transactional
    public ApplicationCredentialsResponse create(Long ownerId, ApplicationRequest request) {
        String name = request.name().trim();
        rules.requireRoom(ownerId);
        rules.requireFreeName(name, null);
        String secret = Boolean.TRUE.equals(request.confidential()) ? Tokens.random() : null;
        Application application = applicationRepository.save(Application.builder()
                .owner(userRepository.requireActive(ownerId))
                .name(name)
                .description(Texts.trimToNull(request.description()))
                .secretHash(secret != null ? Tokens.hash(secret) : null)
                .redirectUris(validRedirectUris(request.redirectUris()))
                .build());
        return new ApplicationCredentialsResponse(mapper.toResponse(application), secret);
    }

    @Transactional
    public ApplicationResponse update(Long ownerId, UUID id, ApplicationRequest request) {
        Application application = applicationRepository.requireOwned(id, ownerId);
        String name = Texts.trimToNull(request.name());
        if (name != null) {
            rules.requireFreeName(name, id);
            application.setName(name);
        }
        if (request.description() != null) {
            application.setDescription(Texts.trimToNull(request.description()));
        }
        if (request.redirectUris() != null) {
            application.setRedirectUris(validRedirectUris(request.redirectUris()));
        }
        return mapper.toResponse(application);
    }

    @Transactional
    public ApplicationResponse setIcon(Long ownerId, UUID id, String iconUrl) {
        Application application = applicationRepository.requireOwned(id, ownerId);
        application.setIconUrl(iconUrl);
        return mapper.toResponse(application);
    }

    @Transactional(readOnly = true)
    public Page<AuthorizedPlayerResponse> findPlayers(Long ownerId, UUID id, Pageable pageable) {
        applicationRepository.requireOwned(id, ownerId);
        return grantRepository.findPlayers(id, pageable).map(mapper::toAuthorizedPlayer);
    }

    @Transactional
    public ApplicationCredentialsResponse rotateSecret(Long ownerId, UUID id) {
        Application application = applicationRepository.requireOwned(id, ownerId);
        String secret = Tokens.random();
        application.setSecretHash(Tokens.hash(secret));
        revocations.revokeApplication(id);
        return new ApplicationCredentialsResponse(mapper.toResponse(application), secret);
    }

    @Transactional
    public ApplicationResponse setActive(Long ownerId, UUID id, boolean active) {
        Application application = applicationRepository.requireOwned(id, ownerId);
        if (active && application.getSuspendedAt() != null) {
            throw new ForbiddenException("This application was turned off by AccSaber staff");
        }
        if (active) {
            rules.turnOn(application);
        } else {
            rules.turnOff(application);
        }
        return mapper.toResponse(application);
    }

    private static List<String> validRedirectUris(List<String> uris) {
        if (uris == null) {
            return new ArrayList<>();
        }
        uris.forEach(ApplicationService::requireValidRedirectUri);
        return new ArrayList<>(uris.stream().distinct().toList());
    }

    private static void requireValidRedirectUri(String value) {
        URI uri;
        try {
            uri = new URI(value);
        } catch (URISyntaxException e) {
            throw new ValidationException("redirectUris", "Not a valid URI: " + value);
        }
        boolean https = "https".equals(uri.getScheme());
        boolean loopback = "http".equals(uri.getScheme()) && LOOPBACK_HOSTS.contains(uri.getHost());
        if (uri.getHost() == null || uri.getFragment() != null || !(https || loopback)) {
            throw new ValidationException("redirectUris",
                    "Redirect URIs must be https, or http on localhost, with no fragment: " + value);
        }
    }
}
