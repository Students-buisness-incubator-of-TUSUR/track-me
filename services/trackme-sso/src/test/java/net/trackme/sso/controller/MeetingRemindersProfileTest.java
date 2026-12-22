package net.trackme.sso.controller;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import net.trackme.sso.controller.impl.DefaultAccountController;
import net.trackme.sso.dao.entity.UserEntity;
import net.trackme.sso.mapper.UserMapper;
import net.trackme.sso.services.DefaultAccountService;
import net.trackme.sso.services.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class MeetingRemindersProfileTest {
  private final UserMapper mapper = Mappers.getMapper(UserMapper.class);
  private final UserEntity user = new UserEntity();
  private final UserService users = mock(UserService.class);
  private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
  private final TestingAuthenticationToken auth = new TestingAuthenticationToken("anna", null, "TRACKER");
  private MockMvc mvc;

  @BeforeEach
  void setUp() {
    user.setUsername("anna");
    user.setEmail("anna@example.com");
    when(users.findByUsername("anna")).thenReturn(user);
    var service = new DefaultAccountService(events, users, mapper);
    mvc = MockMvcBuilders.standaloneSetup(new DefaultAccountController(service)).build();
  }

  @Test
  void remindersDefaultToOnAndCanBeChangedWithoutCompletingTheProfile() throws Exception {
    checkPreference(true);
    mvc.perform(post("/api/v1/account/update").principal(auth).contentType(MediaType.APPLICATION_JSON)
        .content("{\"meetingRemindersEnabled\":false}")).andExpect(status().isOk());
    verify(users).save(user);
    verifyNoInteractions(events);
    assertEquals("anna@example.com", user.getEmail());
    assertNull(mapper.userEntityToUserDto(user).meetingRemindersEnabled());
    checkPreference(false);
  }

  @Test
  void profileUpdatePreservesOptOutUnlessExplicitlyChanged() throws Exception {
    user.setMeetingRemindersEnabled(false);
    String fields = """
        "fullName":"Anna","email":"anna@example.com","phoneNumber":"+79990000000","avatarUrl":"/avatar"
        """;
    mvc.perform(post("/api/v1/account/update").principal(auth).contentType(MediaType.APPLICATION_JSON)
        .content("{" + fields + "}")).andExpect(status().isOk());
    assertFalse(user.isMeetingRemindersEnabled());
    mvc.perform(post("/api/v1/account/update").principal(auth).contentType(MediaType.APPLICATION_JSON)
        .content("{" + fields + ",\"meetingRemindersEnabled\":true}")).andExpect(status().isOk());
    checkPreference(true);
  }

  @Test
  void changingRemindersDoesNotBypassProfileValidation() throws Exception {
    mvc.perform(post("/api/v1/account/update").principal(auth).contentType(MediaType.APPLICATION_JSON)
        .content("{\"meetingRemindersEnabled\":false,\"email\":\"anna@example.com\"}"))
        .andExpect(status().isBadRequest());
    verifyNoInteractions(users, events);
  }

  private void checkPreference(boolean enabled) throws Exception {
    mvc.perform(get("/api/v1/account/info").principal(auth)).andExpect(status().isOk())
        .andExpect(jsonPath("$.meetingRemindersEnabled").value(enabled));
  }
}
