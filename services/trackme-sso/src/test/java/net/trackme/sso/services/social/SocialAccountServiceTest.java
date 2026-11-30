package net.trackme.sso.services.social;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import java.time.Instant;
import java.util.Optional;
import net.trackme.sso.dao.entity.OrganizationEntity;
import net.trackme.sso.dao.entity.RoleEntity;
import net.trackme.sso.dao.entity.UserEntity;
import net.trackme.sso.dao.repository.OrganizationRepository;
import net.trackme.sso.dao.repository.RoleRepository;
import net.trackme.sso.dao.repository.UserRepository;
import net.trackme.sso.type.OrganizationStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;

class SocialAccountServiceTest {
    private final UserRepository users = mock(UserRepository.class);
    private final RoleRepository roles = mock(RoleRepository.class);
    private final PasswordEncoder passwords = mock(PasswordEncoder.class);
    private final OrganizationRepository organizations = mock(OrganizationRepository.class);
    private final net.trackme.sso.services.OrganizationAccessNotifier accessNotifier =
            mock(net.trackme.sso.services.OrganizationAccessNotifier.class);
    private final SocialAccountService service = new SocialAccountService(
            users, roles, passwords, organizations, accessNotifier,
            mock(ApplicationEventPublisher.class));
    private final OrganizationEntity organization = organization();
    private SocialProfile profile;

    @BeforeEach
    void setUp() {
        profile = new SocialProfile("12345", "person@yandex.ru", "Имя", Instant.now().plusSeconds(600));
        when(organizations.findById(any())).thenReturn(Optional.of(organization));
    }

    @Test
    void firstLoginDoesNotTrustMatchingEmail() {
        assertTrue(service.login(profile).isEmpty());
        verify(users).findByYandexId("12345");
        verify(users, never()).findByEmail(any());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"TRACKER", "ADMIN"})
    void newUserRequiresActivationAndGetsNoKnownPassword(String roleCode) {
        var role = new RoleEntity();
        role.setCode(roleCode);
        when(roles.findByCode(roleCode)).thenReturn(Optional.of(role));
        when(passwords.encode(any())).thenReturn("random-password-hash");
        service.register(profile, "newuser", roleCode);
        var saved = ArgumentCaptor.forClass(UserEntity.class);
        verify(users).saveAndFlush(saved.capture());
        assertFalse(saved.getValue().getActive());
        assertEquals("12345", saved.getValue().getYandexId());
        assertEquals("random-password-hash", saved.getValue().getPasswordHash());
        assertEquals(1, saved.getValue().getRoles().size());
    }

    @Test
    void normalizesTelegramUsername() {
        assertEquals("newuser", SocialAccountService.normalizeUsername(" @newuser "));
        assertEquals("newuser", SocialAccountService.normalizeUsername("newuser"));
        assertEquals("", SocialAccountService.normalizeUsername(null));
    }

    @Test
    void cannotSelectSuperAdminOrUseExpiredProfile() {
        assertThrows(IllegalArgumentException.class, () -> service.register(profile, "newuser", "SUPER_ADMIN"));
        var expired = new SocialProfile("12345", "person@yandex.ru", "Name", Instant.EPOCH);
        assertThrows(IllegalArgumentException.class, () -> service.login(expired));
        verify(users, never()).saveAndFlush(any());
    }

    @Test
    void existingEmailRequiresExplicitLinking() {
        when(users.existsByEmailIgnoreCase(profile.email())).thenReturn(true);
        assertThrows(IllegalArgumentException.class, () -> service.register(profile, "newuser", "TRACKER"));
        verify(users, never()).saveAndFlush(any());
    }

    @Test
    void repeatLoginUsesLocalUsernameAndChecksAccountState() {
        var user = user();
        when(users.findByYandexId(profile.id())).thenReturn(Optional.of(user));
        assertEquals("existing-user", service.login(profile).orElseThrow().getUsername());
        user.setActive(false);
        assertThrows(IllegalArgumentException.class, () -> service.login(profile));
        user.setActive(true);
        user.setAccountNonLocked(false);
        assertThrows(IllegalArgumentException.class, () -> service.login(profile));
    }

    @Test
    void linkingRequiresPasswordAndPreservesRoleAndEmail() {
        var user = user();
        when(users.findByUsername(user.getUsername())).thenReturn(Optional.of(user));
        String username = user.getUsername();
        assertThrows(IllegalArgumentException.class, () -> service.link(profile, username, "wrong"));
        assertNull(user.getYandexId());
        when(passwords.matches("correct", "hash")).thenReturn(true);
        assertEquals(user.getUsername(), service.link(profile, user.getUsername(), "correct").getUsername());
        assertEquals("12345", user.getYandexId());
        assertEquals("old@example.org", user.getEmail());
        assertTrue(user.getRoles().isEmpty());
    }

    @Test
    void rejectsExistingProviderIdentityAndUsername() {
        when(users.findByYandexId(profile.id())).thenReturn(Optional.of(user()));
        assertThrows(IllegalArgumentException.class, () -> service.register(profile, "newuser", "TRACKER"));
        when(users.findByYandexId(profile.id())).thenReturn(Optional.empty());
        when(users.existsByUsername("newuser")).thenReturn(true);
        assertThrows(IllegalArgumentException.class, () -> service.register(profile, "newuser", "TRACKER"));
        verify(users, never()).saveAndFlush(any());
    }

    @Test
    void rejectsInvalidRegistrationFieldsAndMissingRole() {
        assertThrows(IllegalArgumentException.class, () -> service.register(profile, "bad", "TRACKER"));
        assertThrows(IllegalArgumentException.class, () -> service.register(profile, null, "TRACKER"));
        assertThrows(IllegalArgumentException.class, () -> service.register(profile, "newuser", ""));
        verify(users, never()).saveAndFlush(any());
    }

    @Test
    void linkingRejectsUnknownOrAlreadyLinkedAccount() {
        assertThrows(IllegalArgumentException.class, () -> service.link(profile, "missing", "password"));
        var user = user();
        when(users.findByUsername("existing-user")).thenReturn(Optional.of(user));
        user.setPasswordHash(null);
        assertThrows(IllegalArgumentException.class, () -> service.link(profile, "existing-user", "password"));
        user.setPasswordHash("hash");
        when(passwords.matches("password", "hash")).thenReturn(true);
        user.setYandexId("other");
        assertThrows(IllegalArgumentException.class, () -> service.link(profile, "existing-user", "password"));
        user.setYandexId(null);
        when(users.findByYandexId(profile.id())).thenReturn(Optional.of(user()));
        assertThrows(IllegalArgumentException.class, () -> service.link(profile, "existing-user", "password"));
        verify(users, never()).saveAndFlush(any());
    }

    private UserEntity user() {
        var user = new UserEntity();
        user.setUsername("existing-user");
        user.setEmail("old@example.org");
        user.setPasswordHash("hash");
        user.setActive(true);
        user.setAccountNonLocked(true);
        user.setOrganization(organization);
        return user;
    }

    private static OrganizationEntity organization() {
        var organization = new OrganizationEntity();
        organization.setId(java.util.UUID.randomUUID());
        organization.setName("Тестовая организация");
        organization.setStatus(OrganizationStatus.ACTIVE);
        return organization;
    }
    @Test
    void googleRegistrationStoresGoogleIdentityAndPhoneWithoutLinkingYandex() {
        var google = SocialProfile.google(java.util.Map.of("sub", "12345", "email", "person@gmail.com", "email_verified", true), "+79001234567");
        var role = new RoleEntity(); role.setCode("TRACKER");
        when(roles.findByCode("TRACKER")).thenReturn(Optional.of(role));
        when(passwords.encode(any())).thenReturn("random-hash");
        service.register(google, "newuser", "TRACKER");
        var saved = ArgumentCaptor.forClass(UserEntity.class);
        verify(users).saveAndFlush(saved.capture());
        assertEquals("12345", saved.getValue().getGoogleId());
        assertNull(saved.getValue().getYandexId());
        assertEquals("+79001234567", saved.getValue().getPhoneNumber());
        assertFalse(saved.getValue().getActive());
    }

    @Test
    void googleIdCannotAuthenticateThroughYandexIdentity() {
        var google = SocialProfile.google(java.util.Map.of("sub", "12345", "email", "person@gmail.com", "email_verified", true), "");
        assertTrue(service.login(google).isEmpty());
        verify(users).findByGoogleId("12345");
        verify(users, never()).findByYandexId(any());
    }

    @Test
    void registrationAssignsSelectedOrganization() {
        var role = new RoleEntity();
        role.setCode("TRACKER");
        when(roles.findByCode("TRACKER")).thenReturn(Optional.of(role));
        when(passwords.encode(any())).thenReturn("hash");

        service.register(profile, "newuser", "TRACKER", "",
                organization.getId().toString());

        var saved = ArgumentCaptor.forClass(UserEntity.class);
        verify(users).saveAndFlush(saved.capture());
        assertEquals(organization, saved.getValue().getOrganization());
    }

    @Test
    void registrationRejectsMalformedOrganizationId() {
        assertThrows(IllegalArgumentException.class,
                () -> service.register(profile, "newuser", "TRACKER", "", "bad-id"));
        verify(users, never()).saveAndFlush(any());
    }

    @Test
    void registrationRejectsUnavailableOrganization() {
        var blocked = organization();
        blocked.setStatus(OrganizationStatus.BLOCKED);
        when(organizations.findById(any())).thenReturn(Optional.of(blocked));
        var organizationId = blocked.getId().toString();

        assertThrows(IllegalArgumentException.class,
                () -> service.register(profile, "newuser", "TRACKER", "",
                        organizationId));
        verify(users, never()).saveAndFlush(any());
    }

    @Test
    void overlordCanLogInWithoutOrganization() {
        var role = new RoleEntity();
        role.setCode("OVERLORD");
        role.setActive(true);
        var overlord = new UserEntity();
        overlord.setUsername("overlord");
        overlord.setEmail("overlord@trackme.local");
        overlord.setPasswordHash("hash");
        overlord.setActive(true);
        overlord.setAccountNonLocked(true);
        overlord.setRoles(java.util.Set.of(role));
        when(users.findByYandexId(profile.id())).thenReturn(Optional.of(overlord));

        var loggedIn = service.login(profile).orElseThrow();

        assertEquals("overlord", loggedIn.getUsername());
    }
}
