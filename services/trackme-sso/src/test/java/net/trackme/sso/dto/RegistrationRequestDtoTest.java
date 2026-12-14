package net.trackme.sso.dto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class RegistrationRequestDtoTest {

  @Test
  void compatibilityConstructorLeavesOrganizationEmpty() {
    var request = new RegistrationRequestDto(
        "user", "Password1!", "+79001234567", "Иван", "user@example.com", "TRACKER");

    assertEquals("user", request.username());
    assertEquals("TRACKER", request.role());
    assertNull(request.organizationId());
  }
}
