package net.trackme.backend.services.organization;

import java.util.UUID;

/**
 * Подтверждённые данные организации, полученные из SSO.
 *
 * @param id   идентификатор организации
 * @param name название организации
 */
public record OrganizationInfo(UUID id, String name) {
}
