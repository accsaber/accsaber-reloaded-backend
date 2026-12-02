package com.accsaber.backend.config;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import com.accsaber.backend.security.BannedUserWriteFilter;
import com.accsaber.backend.security.JwtAuthenticationFilter;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.http.HttpMethod;
import org.springframework.security.access.hierarchicalroles.RoleHierarchy;
import org.springframework.security.access.hierarchicalroles.RoleHierarchyImpl;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.util.matcher.IpAddressMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.filter.CorsFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;

import jakarta.servlet.http.HttpServletRequest;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
public class SecurityConfig {

    public static final String[] ADMIN_PATH_ROLES = { "ADMIN", "RANKING_HEAD", "CAMPAIGN_CURATOR", "CREATIVE" };

    private static final List<IpAddressMatcher> INTERNAL_NETWORKS = List.of(
            new IpAddressMatcher("127.0.0.0/8"),
            new IpAddressMatcher("::1/128"),
            new IpAddressMatcher("10.0.0.0/8"),
            new IpAddressMatcher("172.16.0.0/12"),
            new IpAddressMatcher("192.168.0.0/16"),
            new IpAddressMatcher("fc00::/7"));

    public static final Set<String> OPEN_CORS_PATHS = Set.of(
            "/v1/auth/me",
            "/v1/oauth",
            "/v1/applications",
            "/v1/notifications",
            "/v1/curves",
            "/v1/categories",
            "/v1/modifiers",
            "/v1/users",
            "/v1/maps",
            "/v1/batches",
            "/v1/leaderboards",
            "/v1/statistics",
            "/v1/milestones",
            "/v1/levels",
            "/v1/campaigns",
            "/v1/clans",
            "/v1/events",
            "/v1/missions",
            "/v1/items",
            "/v1/item-types",
            "/v1/item-modifiers",
            "/v1/unusual-effects",
            "/v1/crates",
            "/v1/market",
            "/v1/news",
            "/v1/playlists",
            "/v1/songsuggest",
            "/v1/discord",
            "/v1/og",
            "/v1/cdn",
            "/v1/supporters",
            "/v1/practice-scores",
            "/cdn");

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public RoleHierarchy roleHierarchy() {
        return RoleHierarchyImpl.withDefaultRolePrefix()
                .role("ADMIN").implies("RANKING_HEAD")
                .role("RANKING_HEAD").implies("RANKING")
                .build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource(
            @Value("${accsaber.domains}") List<String> domains) {
        CorsConfiguration firstParty = new CorsConfiguration();
        List<String> patterns = new ArrayList<>();
        for (String domain : domains) {
            patterns.add("https://" + domain);
            patterns.add("https://*." + domain);
        }
        patterns.add("http://localhost:*");
        patterns.add("http://*.localhost:*");
        patterns.add("http://127.0.0.1:*");
        firstParty.setAllowedOriginPatterns(patterns);
        firstParty.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS", "HEAD"));
        firstParty.setAllowedHeaders(List.of("*"));
        firstParty.setExposedHeaders(List.of("X-Correlation-Id", "X-Rate-Limit-Remaining", "Content-Disposition"));
        firstParty.setAllowCredentials(true);
        firstParty.setMaxAge(3600L);

        CorsConfiguration open = new CorsConfiguration();
        open.setAllowedOrigins(List.of("*"));
        open.setAllowedMethods(firstParty.getAllowedMethods());
        open.setAllowedHeaders(List.of("*"));
        open.setExposedHeaders(List.of("X-Correlation-Id", "X-Rate-Limit-Remaining", "WWW-Authenticate"));
        open.setAllowCredentials(false);
        open.setMaxAge(3600L);

        return new PublicApiCorsConfigurationSource(firstParty, open, OPEN_CORS_PATHS);
    }

    @Bean
    public FilterRegistrationBean<CorsFilter> corsFilterRegistration(CorsConfigurationSource corsConfigurationSource) {
        FilterRegistrationBean<CorsFilter> registration = new FilterRegistrationBean<>(
                new CorsFilter(corsConfigurationSource));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        return registration;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
            JwtAuthenticationFilter jwtAuthenticationFilter,
            BannedUserWriteFilter bannedUserWriteFilter,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver exceptionResolver) throws Exception {
        http
            .csrf(csrf -> csrf.disable())
            .sessionManagement(session -> session
                .sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers("/v1/health/**").permitAll()
                .requestMatchers(SecurityConfig::isInternalScrape).permitAll()
                .requestMatchers("/actuator/prometheus", "/actuator/prometheus/**").denyAll()
                .requestMatchers("/actuator/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/robots.txt").permitAll()
                .requestMatchers(HttpMethod.GET, "/").permitAll()
                .requestMatchers("/swagger-ui/**", "/v1/swagger-ui/**", "/v1/docs/**", "/v1/api-docs/**").permitAll()
                .requestMatchers(HttpMethod.POST, "/v1/staff/auth/login", "/v1/staff/auth/refresh").permitAll()
                .requestMatchers(HttpMethod.GET, "/v1/auth/*/start", "/v1/auth/*/callback").permitAll()
                .requestMatchers(HttpMethod.POST, "/v1/auth/refresh", "/v1/auth/logout", "/v1/auth/ingame").permitAll()
                .requestMatchers(HttpMethod.POST, "/v1/oauth/token").permitAll()
                .requestMatchers(HttpMethod.GET, "/v1/applications/*").permitAll()
                .requestMatchers(HttpMethod.GET, "/v1/quest/releases").permitAll()
                .requestMatchers(HttpMethod.GET, "/v1/curves/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/v1/categories/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/v1/modifiers/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/v1/users/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/v1/maps/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/v1/batches/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/v1/leaderboards/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/v1/statistics/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/v1/milestones/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/v1/levels/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/v1/campaigns/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/v1/events/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/v1/missions/community", "/v1/missions/community/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/v1/crates/*/contents", "/v1/crates/*/modifiers", "/v1/crates/*/unusual-effects").permitAll()
                .requestMatchers(HttpMethod.GET, "/v1/item-types", "/v1/item-modifiers", "/v1/unusual-effects", "/v1/unusual-effects/grouped", "/v1/items", "/v1/items/*", "/v1/items/*/holders").permitAll()
                .requestMatchers(HttpMethod.GET, "/v1/market/listings", "/v1/market/listings/*", "/v1/market/listings/*/bids").permitAll()
                .requestMatchers(HttpMethod.GET, "/v1/news/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/v1/clans", "/v1/clans/*", "/v1/clans/*/members", "/v1/clans/*/alliances", "/v1/clans/*/rivals", "/v1/clans/*/missions", "/v1/clans/*/missions/*/contributors", "/v1/clans/*/level", "/v1/clans/*/xp", "/v1/clans/*/items", "/v1/clans/*/standing", "/v1/clans/*/standing/events", "/v1/clans/seasons/**", "/v1/clans/wars/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/v1/playlists/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/v1/songsuggest", "/v1/songsuggest/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/v1/discord/links/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/v1/staff/users-public/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/v1/og/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/cdn/**").permitAll()
                .requestMatchers(HttpMethod.GET, "/v1/cdn/limits").permitAll()
                .requestMatchers("/ws/**").permitAll()
                .requestMatchers(HttpMethod.POST, "/v1/webhooks/kofi").permitAll()
                .requestMatchers(HttpMethod.GET, "/v1/supporters/credits").permitAll()
                .requestMatchers(HttpMethod.GET, "/v1/supporters/tiers").permitAll()
                .requestMatchers(HttpMethod.GET, "/v1/practice-scores").permitAll()
                .requestMatchers(HttpMethod.POST, "/v1/practice-scores").permitAll()
                .requestMatchers("/v1/admin/**").hasAnyRole(ADMIN_PATH_ROLES)
                .requestMatchers("/v1/ranking/**").authenticated()
                .anyRequest().authenticated()
            )
            .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
            .addFilterAfter(bannedUserWriteFilter, JwtAuthenticationFilter.class)
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint((request, response, e) ->
                        exceptionResolver.resolveException(request, response, null, e))
                .accessDeniedHandler((request, response, e) ->
                        exceptionResolver.resolveException(request, response, null, e))
            );

        return http.build();
    }

    static boolean isInternalScrape(HttpServletRequest request) {
        if (!request.getRequestURI().startsWith("/actuator/prometheus")
                || request.getHeader("CF-Connecting-IP") != null) {
            return false;
        }
        return RateLimitFilter.matchesAny(INTERNAL_NETWORKS, request.getRemoteAddr());
    }
}
