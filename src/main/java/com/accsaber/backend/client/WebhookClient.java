package com.accsaber.backend.client;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;

import com.accsaber.backend.util.PublicAddresses;

import io.netty.channel.ChannelOption;
import io.netty.resolver.AddressResolver;
import io.netty.resolver.AddressResolverGroup;
import io.netty.resolver.InetNameResolver;
import io.netty.util.concurrent.EventExecutor;
import io.netty.util.concurrent.Promise;
import reactor.core.publisher.Mono;
import reactor.netty.http.client.HttpClient;

@Component
public class WebhookClient {

    private static final Duration TIMEOUT = Duration.ofSeconds(5);
    private static final Duration MAX_RETRY_AFTER = Duration.ofHours(1);

    private final WebClient webClient;
    private final boolean allowPrivateTargets;

    public record Result(Integer status, Duration retryAfter) {

        public boolean delivered() {
            return status != null && status >= 200 && status < 300;
        }

        public boolean gone() {
            return status != null && (status == 404 || status == 410);
        }
    }

    public WebhookClient(@Value("${accsaber.webhooks.allow-private-targets:false}") boolean allowPrivateTargets) {
        this.allowPrivateTargets = allowPrivateTargets;
        HttpClient http = HttpClient.create()
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, (int) TIMEOUT.toMillis())
                .responseTimeout(TIMEOUT)
                .followRedirect(false);
        if (!allowPrivateTargets) {
            http = http.resolver(new PublicAddressResolverGroup());
        }
        this.webClient = WebClient.builder().clientConnector(new ReactorClientHttpConnector(http)).build();
    }

    public String rejection(String url) {
        URI uri;
        try {
            uri = new URI(url);
        } catch (URISyntaxException e) {
            return "Not a valid URL";
        }
        if (uri.getHost() == null || uri.getUserInfo() != null || uri.getFragment() != null) {
            return "The URL needs a host and no credentials or fragment";
        }
        if (allowPrivateTargets) {
            return "https".equals(uri.getScheme()) || "http".equals(uri.getScheme()) ? null : "The URL must be http or https";
        }
        if (!"https".equals(uri.getScheme())) {
            return "The URL must be https";
        }
        return PublicAddresses.isLiteral(uri.getHost()) ? "The URL must use a domain name, not an IP address" : null;
    }

    public Mono<Result> post(String url, Map<String, String> headers, String body) {
        return webClient.post()
                .uri(URI.create(url))
                .contentType(MediaType.APPLICATION_JSON)
                .headers(http -> headers.forEach(http::set))
                .bodyValue(body)
                .exchangeToMono(response -> response.releaseBody().thenReturn(resultOf(response)))
                .onErrorReturn(new Result(null, null));
    }

    private static Result resultOf(ClientResponse response) {
        return new Result(response.statusCode().value(), retryAfter(response));
    }

    private static Duration retryAfter(ClientResponse response) {
        String header = response.headers().asHttpHeaders().getFirst(HttpHeaders.RETRY_AFTER);
        if (header == null) {
            return null;
        }
        try {
            Duration asked = Duration.ofSeconds(Long.parseLong(header.trim()));
            return asked.isNegative() ? null : asked.compareTo(MAX_RETRY_AFTER) > 0 ? MAX_RETRY_AFTER : asked;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static final class PublicAddressResolverGroup extends AddressResolverGroup<InetSocketAddress> {

        @Override
        protected AddressResolver<InetSocketAddress> newResolver(EventExecutor executor) {
            return new InetNameResolver(executor) {

                @Override
                protected void doResolve(String host, Promise<InetAddress> promise) {
                    try {
                        promise.setSuccess(publicAddresses(host).getFirst());
                    } catch (UnknownHostException e) {
                        promise.setFailure(e);
                    }
                }

                @Override
                protected void doResolveAll(String host, Promise<List<InetAddress>> promise) {
                    try {
                        promise.setSuccess(publicAddresses(host));
                    } catch (UnknownHostException e) {
                        promise.setFailure(e);
                    }
                }
            }.asAddressResolver();
        }

        private static List<InetAddress> publicAddresses(String host) throws UnknownHostException {
            List<InetAddress> addresses = Arrays.asList(InetAddress.getAllByName(host));
            if (!addresses.stream().allMatch(PublicAddresses::isPublic)) {
                throw new UnknownHostException(host + " does not resolve to a public address");
            }
            return addresses;
        }
    }
}
