package net.trackme.backend.services.organization;

import java.util.UUID;

/**
 * Получение данных организации из SSO для операций, которым нужна явно выбранная
 * организация (например, создание потока оверлордом).
 */
public interface OrganizationDirectory {

  /**
   * Проверяет доступ к организации и возвращает её подтверждённые идентификатор и название.
   *
   * @param organizationId идентификатор выбранной организации
   * @param bearerToken    JWT текущего пользователя для вызова SSO API
   * @return подтверждённые данные организации
   */
  OrganizationInfo getOrganization(UUID organizationId, String bearerToken);
}
