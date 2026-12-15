package net.trackme.cliengateway.config;

import java.net.URI;
import java.util.Locale;
import java.util.Set;
import org.springframework.security.oauth2.client.registration.ReactiveClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.server.DefaultServerOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.server.ServerOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

public class CustomAuthorizationRequestResolver implements ServerOAuth2AuthorizationRequestResolver {

    private static final String YANDEX = "yandex";
    private static final String TRACK_ME_CLIENT = "track-me-client";
    static final String SESSION_KEY = "post_login_redirect_uri";
    private static final Set<String> LOOPBACK_HOSTS = Set.of("localhost", "127.0.0.1", "::1", "[::1]");

    private final DefaultServerOAuth2AuthorizationRequestResolver delegate;
    private final boolean yandexSsoEnabled;
    private final boolean googleSsoEnabled;
    private final String backendOrigin;

    public CustomAuthorizationRequestResolver(ReactiveClientRegistrationRepository repository) {
        this(repository, false);
    }

    public CustomAuthorizationRequestResolver(ReactiveClientRegistrationRepository repository, boolean enabled) {
        this(repository, enabled, false);
    }

    public CustomAuthorizationRequestResolver(
            ReactiveClientRegistrationRepository repository, boolean enabled, boolean googleEnabled) {
        this(repository, enabled, googleEnabled, null);
    }

    public CustomAuthorizationRequestResolver(
            ReactiveClientRegistrationRepository repository,
            boolean enabled,
            boolean googleEnabled,
            String backendUri) {
        this.googleSsoEnabled = googleEnabled;
        this.delegate = new DefaultServerOAuth2AuthorizationRequestResolver(repository);
        this.yandexSsoEnabled = enabled;
        this.backendOrigin = originOf(backendUri);
    }

    @Override
    public Mono<OAuth2AuthorizationRequest> resolve(ServerWebExchange exchange) {
        if (googleSsoEnabled && "/oauth2/authorization/google".equals(exchange.getRequest().getPath().value())) {
            return resolve(exchange, "google");
        }
        if (yandexSsoEnabled && "/oauth2/authorization/yandex".equals(exchange.getRequest().getPath().value())) {
            return resolve(exchange, YANDEX);
        }
        return delegate.resolve(exchange)
                .map(request -> adjustRedirectUri(exchange, request))
                .flatMap(request -> saveRedirectUri(exchange, request));
    }

    @Override
    public Mono<OAuth2AuthorizationRequest> resolve(ServerWebExchange exchange, String clientRegistrationId) {
        if ((yandexSsoEnabled && YANDEX.equals(clientRegistrationId))
                || (googleSsoEnabled && "google".equals(clientRegistrationId))) {
            return delegate.resolve(exchange, TRACK_ME_CLIENT)
                    .map(request -> OAuth2AuthorizationRequest.from(request)
                            .additionalParameters(parameters -> parameters.put("login_hint", clientRegistrationId))
                            .build())
                    .map(request -> adjustRedirectUri(exchange, request))
                    .flatMap(request -> saveRedirectUri(exchange, request));
        }
        return delegate.resolve(exchange, clientRegistrationId)
                .map(request -> adjustRedirectUri(exchange, request))
                .flatMap(request -> saveRedirectUri(exchange, request));
    }

    private OAuth2AuthorizationRequest adjustRedirectUri(
            ServerWebExchange exchange, OAuth2AuthorizationRequest request) {
        // Only the SSO client callback must match BACKEND_URI (the redirect URI registered in SSO).
        // Direct Google/Yandex registrations must stay on the origin that owns the login session cookie.
        if (backendOrigin == null
                || isLoopbackHost(exchange.getRequest().getURI().getHost())
                || !TRACK_ME_CLIENT.equals(request.getAttribute(OAuth2ParameterNames.REGISTRATION_ID))) {
            return request;
        }
        String path = URI.create(request.getRedirectUri()).getRawPath();
        if (path == null || path.isBlank()) {
            Object registrationId = request.getAttribute(OAuth2ParameterNames.REGISTRATION_ID);
            if (registrationId == null) {
                return request;
            }
            path = "/login/oauth2/code/" + registrationId;
        }
        String redirectUri = backendOrigin + path;
        if (redirectUri.equals(request.getRedirectUri())) {
            return request;
        }
        return OAuth2AuthorizationRequest.from(request).redirectUri(redirectUri).build();
    }

    private static boolean isLoopbackHost(String host) {
        return host != null && LOOPBACK_HOSTS.contains(host.toLowerCase(Locale.ROOT));
    }

    private static String originOf(String uriValue) {
        if (uriValue == null || uriValue.isBlank()) {
            return null;
        }
        URI uri = URI.create(uriValue.trim());
        if (uri.getScheme() == null || uri.getRawAuthority() == null) {
            return null;
        }
        return uri.getScheme() + "://" + uri.getRawAuthority();
    }

    private Mono<OAuth2AuthorizationRequest> saveRedirectUri(ServerWebExchange exchange,
                                                              OAuth2AuthorizationRequest request) {
        String redirectUri = exchange.getRequest().getQueryParams().getFirst("redirect_uri");
        if (redirectUri == null) {
            return Mono.just(request);
        }
        return exchange.getSession()
                .doOnNext(session -> session.getAttributes().put(SESSION_KEY, redirectUri))
                .thenReturn(request);
    }
}
