package net.trackme.backend.rest;

import static org.assertj.core.api.Assertions.assertThat;

import net.trackme.backend.services.exceptions.StreamRequestConflictException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class DefaultExceptionHandlerTest {

  private final DefaultExceptionHandler handler = new DefaultExceptionHandler();

  @Test
  void returnsConflictForStreamRequestConflict() {
    var response = handler.handleStreamRequestConflictException(
        new StreamRequestConflictException("Поток уже создан с другими данными."));

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(response.getBody()).isNotNull();
    assertThat(response.getBody().code()).isEqualTo("409 CONFLICT");
    assertThat(response.getBody().message()).isEqualTo("Поток уже создан с другими данными.");
  }
}
