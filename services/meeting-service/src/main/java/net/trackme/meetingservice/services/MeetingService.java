package net.trackme.meetingservice.services;

import net.trackme.meetingservice.api.dto.MeetingCreateDto;
import net.trackme.meetingservice.api.dto.MeetingDto;
import net.trackme.meetingservice.api.dto.MeetingUpdateDto;
//import net.trackme.meetingservice.api.dto.SuperAdminMeetingUpdateDto; // новый импорт
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

public interface MeetingService {
    Integer MAX_FILE_SIZE = 50 * 1024 * 1024; // 50 MB

    MeetingDto createMeeting(UUID teamCardId, MeetingCreateDto createDto);

    Page<MeetingDto> getMeetings(UUID teamCardId, Pageable pageable);

    MeetingDto updateMeeting(UUID meetingId, UUID teamCardId, MeetingUpdateDto updateDto);

    void deleteMeeting(UUID meetingId);

    /**
     * Закрывает все запланированные встречи команды как несостоявшиеся
     * при её отчислении.
     *
     * @param teamCardId идентификатор карточки команды
     */
    void closeScheduledMeetingsForPassiveTeam(UUID teamCardId);

    /**
     * Удаляет встречи, которые были автоматически закрыты при отчислении команды.
     * Вызывается при восстановлении команды.
     *
     * @param teamCardId идентификатор карточки команды
     */
    void deleteMeetingsClosedForPassiveTeam(UUID teamCardId);

    void addMeetingImage(UUID meetingId, MultipartFile file);

    Resource getMeetingImage(UUID meetingId);

    // НОВЫЙ МЕТОД
    MeetingDto updateBySuperAdmin(UUID meetingId, MeetingUpdateDto updateDto);

    MeetingDto updateByAdmin(UUID meetingId, UUID teamCardId, MeetingUpdateDto updateDto);
}
