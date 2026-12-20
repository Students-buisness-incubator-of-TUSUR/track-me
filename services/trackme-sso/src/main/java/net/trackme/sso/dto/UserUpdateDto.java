package net.trackme.sso.dto;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;
import lombok.Builder;
import org.springframework.util.StringUtils;

@Builder
@Schema(name = "DTO для обновления информации о пользователе")
public record UserUpdateDto(
    String fullName,
    @Email
    String email,
    @Pattern(regexp = "^\\+?\\d{10,15}$")
    String phoneNumber,
    String avatarUrl,
    @Schema(description = "Получать напоминания о запланированных встречах на email")
    Boolean meetingRemindersEnabled
) {
  public boolean remindersOnly() {
    return meetingRemindersEnabled != null && fullName == null && email == null
        && phoneNumber == null && avatarUrl == null;
  }

  @JsonIgnore
  @AssertTrue(message = "Заполните все обязательные поля профиля")
  public boolean isCompleteUpdate() {
    return remindersOnly() || (StringUtils.hasText(fullName) && StringUtils.hasText(email)
        && StringUtils.hasText(phoneNumber) && StringUtils.hasText(avatarUrl));
  }
}
