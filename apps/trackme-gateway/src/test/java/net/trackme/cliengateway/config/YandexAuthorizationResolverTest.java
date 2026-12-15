package net.trackme.cliengateway.config;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.InMemoryReactiveClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;

class YandexAuthorizationResolverTest {
    @Test
    void yandexButtonStartsTrackmeOidcWithProviderHint() {
        var client = ClientRegistration.withRegistrationId("track-me-client")
                .clientId("track-me-client").clientSecret("test")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                .authorizationUri("https://sso.example.org/oauth2/authorize")
                .tokenUri("https://sso.example.org/oauth2/token").scope("openid", "profile").build();
        var resolver = new CustomAuthorizationRequestResolver(new InMemoryReactiveClientRegistrationRepository(client), true);
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get(
                "https://api.example.org/oauth2/authorization/yandex?redirect_uri=https://web.example.org/after-login"));
        var request = resolver.resolve(exchange).block();
        assertNotNull(request);
        assertEquals("https://sso.example.org/oauth2/authorize", request.getAuthorizationUri());
        assertEquals("yandex", request.getAdditionalParameters().get("login_hint"));
        assertEquals("track-me-client", request.getAttribute("registration_id"));
        assertTrue(request.getRedirectUri().endsWith("/login/oauth2/code/track-me-client"));
        assertNotNull(request.getState());
        assertEquals("https://web.example.org/after-login", exchange.getSession().block().getAttribute(CustomAuthorizationRequestResolver.SESSION_KEY));
    }
    @Test
    void usesConfiguredPublicOriginForProxiedLogin() {
        var client = ClientRegistration.withRegistrationId("track-me-client")
                .clientId("track-me-client").clientSecret("test")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                .authorizationUri("https://sso.example.org/oauth2/authorize")
                .tokenUri("https://sso.example.org/oauth2/token").scope("openid", "profile").build();
        var resolver = new CustomAuthorizationRequestResolver(
                new InMemoryReactiveClientRegistrationRepository(client), true, false,
                "https://trackme.example");
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get(
                "https://api.example.org/oauth2/authorization/yandex"));
        var request = resolver.resolve(exchange).block();
        assertNotNull(request);
        assertEquals("https://trackme.example/login/oauth2/code/track-me-client",
                request.getRedirectUri());
    }

    @Test
    void keepsRequestOriginForDirectProviderLogin() {
        var trackMe = ClientRegistration.withRegistrationId("track-me-client")
                .clientId("track-me-client").clientSecret("test")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                .authorizationUri("https://sso.example.org/oauth2/authorize")
                .tokenUri("https://sso.example.org/oauth2/token").scope("openid", "profile").build();
        var google = ClientRegistration.withRegistrationId("google")
                .clientId("google-client").clientSecret("test")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                .authorizationUri("https://accounts.google.com/o/oauth2/v2/auth")
                .tokenUri("https://oauth2.googleapis.com/token").scope("email", "profile").build();
        var yandex = ClientRegistration.withRegistrationId("yandex")
                .clientId("yandex-client").clientSecret("test")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                .authorizationUri("https://oauth.yandex.ru/authorize")
                .tokenUri("https://oauth.yandex.ru/token").scope("login:email").build();
        var resolver = new CustomAuthorizationRequestResolver(
                new InMemoryReactiveClientRegistrationRepository(trackMe, google, yandex),
                false, false, "https://trackme.example");

        var googleExchange = MockServerWebExchange.from(MockServerHttpRequest.get(
                "https://api.example.org/oauth2/authorization/google"));
        var googleRequest = resolver.resolve(googleExchange).block();
        assertNotNull(googleRequest);
        assertEquals("https://api.example.org/login/oauth2/code/google",
                googleRequest.getRedirectUri());

        var yandexExchange = MockServerWebExchange.from(MockServerHttpRequest.get(
                "https://api.example.org/oauth2/authorization/yandex"));
        var yandexRequest = resolver.resolve(yandexExchange).block();
        assertNotNull(yandexRequest);
        assertEquals("https://api.example.org/login/oauth2/code/yandex",
                yandexRequest.getRedirectUri());

        var ssoExchange = MockServerWebExchange.from(MockServerHttpRequest.get(
                "https://api.example.org/oauth2/authorization/track-me-client"));
        var ssoRequest = resolver.resolve(ssoExchange).block();
        assertNotNull(ssoRequest);
        assertEquals("https://trackme.example/login/oauth2/code/track-me-client",
                ssoRequest.getRedirectUri());
    }

    @Test
    void preservesDirectLocalLoopbackOriginForSessionCookie() {
        var client = ClientRegistration.withRegistrationId("track-me-client")
                .clientId("track-me-client").clientSecret("test")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                .authorizationUri("https://sso.example.org/oauth2/authorize")
                .tokenUri("https://sso.example.org/oauth2/token").scope("openid", "profile").build();
        var resolver = new CustomAuthorizationRequestResolver(
                new InMemoryReactiveClientRegistrationRepository(client), false, false,
                "http://localhost");
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get(
                "http://127.0.0.1:8081/oauth2/authorization/track-me-client"));
        var request = resolver.resolve(exchange).block();
        assertNotNull(request);
        assertEquals("http://127.0.0.1:8081/login/oauth2/code/track-me-client",
                request.getRedirectUri());
    }

    @Test
    void supportsLegacyConstructorsAndExplicitRegistrationResolution() {
        var client = ClientRegistration.withRegistrationId("track-me-client")
                .clientId("track-me-client").clientSecret("test")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                .authorizationUri("https://sso.example.org/oauth2/authorize")
                .tokenUri("https://sso.example.org/oauth2/token").scope("openid", "profile").build();
        var repository = new InMemoryReactiveClientRegistrationRepository(client);
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get(
                "https://trackme.example/oauth2/authorization/track-me-client"));

        var defaultResolver = new CustomAuthorizationRequestResolver(repository);
        var defaultRequest = defaultResolver.resolve(exchange).block();
        assertNotNull(defaultRequest);
        assertEquals("https://trackme.example/login/oauth2/code/track-me-client",
                defaultRequest.getRedirectUri());

        var ssoResolver = new CustomAuthorizationRequestResolver(repository, true);
        var explicitRequest = ssoResolver.resolve(exchange, "track-me-client").block();
        assertNotNull(explicitRequest);
        assertEquals("https://trackme.example/login/oauth2/code/track-me-client",
                explicitRequest.getRedirectUri());
    }

    @Test
    void fallsBackToRegistrationPathAndIgnoresRelativeBackendUri() {
        var client = ClientRegistration.withRegistrationId("track-me-client")
                .clientId("track-me-client").clientSecret("test")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("https://callback.example")
                .authorizationUri("https://sso.example.org/oauth2/authorize")
                .tokenUri("https://sso.example.org/oauth2/token").scope("openid", "profile").build();
        var repository = new InMemoryReactiveClientRegistrationRepository(client);
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get(
                "https://api.example.org/oauth2/authorization/track-me-client"));

        var publicResolver = new CustomAuthorizationRequestResolver(
                repository, false, false, "https://trackme.example");
        var publicRequest = publicResolver.resolve(exchange).block();
        assertNotNull(publicRequest);
        assertEquals("https://trackme.example/login/oauth2/code/track-me-client",
                publicRequest.getRedirectUri());

        var relativeResolver = new CustomAuthorizationRequestResolver(
                repository, false, false, "relative-origin");
        var relativeRequest = relativeResolver.resolve(exchange).block();
        assertNotNull(relativeRequest);
        assertEquals("https://callback.example", relativeRequest.getRedirectUri());
    }

    @Test
    void googleButtonStartsSharedSsoWithProviderHint() {
        var client = ClientRegistration.withRegistrationId("track-me-client")
                .clientId("track-me-client").clientSecret("test")
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
                .authorizationUri("https://sso.example.org/oauth2/authorize")
                .tokenUri("https://sso.example.org/oauth2/token").scope("openid", "profile").build();
        var resolver = new CustomAuthorizationRequestResolver(new InMemoryReactiveClientRegistrationRepository(client), true, true);
        var exchange = MockServerWebExchange.from(MockServerHttpRequest.get(
                "https://api.example.org/oauth2/authorization/google?redirect_uri=https://web.example.org/after-login"));
        var request = resolver.resolve(exchange).block();
        assertNotNull(request);
        assertEquals("https://sso.example.org/oauth2/authorize", request.getAuthorizationUri());
        assertEquals("google", request.getAdditionalParameters().get("login_hint"));
        assertEquals("track-me-client", request.getAttribute("registration_id"));
        assertTrue(request.getRedirectUri().endsWith("/login/oauth2/code/track-me-client"));
        assertNotNull(request.getState());
        assertEquals("https://web.example.org/after-login", exchange.getSession().block().getAttribute(CustomAuthorizationRequestResolver.SESSION_KEY));
    }
}
