package net.trackme.backend.usecases;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.trackme.backend.domain.NTIMarket;
import net.trackme.backend.domain.Stream;
import net.trackme.backend.domain.TrackingStage;
import net.trackme.backend.domain.spec.StreamSpecification;
import net.trackme.backend.mapping.StreamMapper;
import net.trackme.backend.rest.api.stream.StreamCreateDto;
import net.trackme.backend.rest.api.stream.StreamDto;
import net.trackme.backend.rest.api.stream.StreamUpdateDto;
import net.trackme.backend.services.exceptions.StreamRequestConflictException;
import net.trackme.backend.services.nti.NtiMarketService;
import net.trackme.backend.services.organization.OrganizationContext;
import net.trackme.backend.services.organization.OrganizationDirectory;
import net.trackme.backend.services.organization.OrganizationInfo;
import net.trackme.backend.services.stream.MutableStreamService;
import net.trackme.commons.filters.FilterRequest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Slf4j
@Component
@RequiredArgsConstructor
public class StreamAdminUseCase {

    private static final String STREAM_NOT_FOUND_MESSAGE = "Stream not found: ";

    private final StreamMapper streamMapper;
    private final MutableStreamService streamService;
    private final NtiMarketService ntiMarketService;
    private final OrganizationContext organizationContext;
    private final OrganizationDirectory organizationDirectory;

    private static void validateStreamEntityFound(UUID streamId, Stream streamEntity) {
        if (streamEntity == null) {
            String errorMessage = STREAM_NOT_FOUND_MESSAGE + streamId;
            log.warn(errorMessage);
            throw new IllegalArgumentException(errorMessage);
        }
    }

    /**
     * Создать новый поток.
     *
     * <p>Не оборачивается внешней транзакцией: проверка выбранной организации
     * может включать HTTP-вызов SSO, и соединение с БД не должно удерживаться во
     * время этого ожидания. Сохранение потока транзакционно внутри
     * {@link MutableStreamService#create}.</p>
     */
    public StreamDto createStream(StreamCreateDto streamCreateDto) {
        var requestedOrganizationId = streamCreateDto.organizationId();
        var organization = resolveOrganization(requestedOrganizationId);
        var requestId = streamCreateDto.requestId();
        var streamEntity = buildStreamEntity(streamCreateDto, requestedOrganizationId, organization);
        if (requestId != null) {
            var existing = streamService.findByRequestId(requestId);
            if (existing.isPresent()) {
                return existingStreamDto(existing.get(), requestedOrganizationId, streamEntity);
            }
        }

        try {
            var savedStream = streamService.create(streamEntity);
            log.info("Stream created: {}", savedStream.getId());
            return streamMapper.mapToDto(savedStream);
        } catch (DataIntegrityViolationException exception) {
            if (requestId == null) {
                throw exception;
            }
            var existing = streamService.findByRequestId(requestId)
                    .orElseThrow(() -> exception);
            return existingStreamDto(existing, requestedOrganizationId, streamEntity);
        }
    }

    /**
     * Обновить существующий поток.
     */
    @Transactional
    public StreamDto updateStream(UUID streamId, StreamUpdateDto updateDto) {
        var streamEntity = streamService.getById(streamId);
        validateStreamEntityFound(streamId, streamEntity);
        organizationContext.checkOrganizationAccess(streamEntity.getOrganizationId());

        streamMapper.updateFromDto(updateDto, streamEntity);
        if (streamEntity.getTrackingStages() != null) {
            applyTrackingStages(streamEntity, streamEntity.getTrackingStages());
        }

        var ntiMarkets = ntiMarketService.getNtiMarkets(updateDto.ntiMarketIds());
        streamEntity.updateNtiMarkets(ntiMarkets);

        var savedStream = streamService.save(streamEntity);

        log.info("Stream updated: {}", streamId);
        return streamMapper.mapToDto(savedStream);
    }

    /**
     * Удалить поток.
     */
    public void deleteStream(UUID streamId) {
        var streamEntity = streamService.getById(streamId);
        organizationContext.checkOrganizationAccess(streamEntity.getOrganizationId());
        streamService.delete(streamId);
        log.info("Stream deleted: {}", streamId);
    }

    /**
     * Получить потоки по фильтру с пагинацией.
     */
    public Page<StreamDto> findAllStreams(FilterRequest filterRequest, Pageable pageable) {
        var filters = filterRequest.filters();
        var specification = StreamSpecification.withFilters(filters);
        var organizationId = organizationContext.getOrganizationId();
        if (organizationId.isPresent() && !organizationContext.isOverlord()) {
            specification = specification.and(
                StreamSpecification.organizationEquals(organizationId.get()));
        }
        var page = streamService.findAll(specification, pageable);
        return page.map(streamMapper::mapToDto);
    }

    /**
     * Получить поток по идентификатору.
     */
    public StreamDto getById(UUID streamId) {
        var streamEntity = streamService.getById(streamId);
        validateStreamEntityFound(streamId, streamEntity);
        organizationContext.checkOrganizationAccess(streamEntity.getOrganizationId());
        return streamMapper.mapToDto(streamEntity);
    }

    private static void applyTrackingStages(Stream stream, List<TrackingStage> stages) {
        var start = stream.getStartDate();
        var end = stream.getEndDate();
        if (start == null || end == null || start.isAfter(end)) {
            throw new IllegalArgumentException("Укажите корректный период потока.");
        }
        var sorted = new ArrayList<>(stages);
        for (var stage : sorted) {
            if (stage == null || stage.startDate() == null || stage.endDate() == null
                    || stage.startDate().isBefore(start) || stage.endDate().isAfter(end)
                    || stage.startDate().isAfter(stage.endDate())) {
                throw new IllegalArgumentException("Даты этапа трекинга должны быть в пределах периода потока.");
            }
        }
        sorted.sort(Comparator.comparing(TrackingStage::startDate));
        LocalDate previousEnd = null;
        for (var stage : sorted) {
            if (previousEnd != null && !stage.startDate().isAfter(previousEnd)) {
                throw new IllegalArgumentException("Этапы трекинга не должны пересекаться.");
            }
            previousEnd = stage.endDate();
        }
        stream.setTrackingStages(sorted);
        stream.setTrackStartDate(sorted.isEmpty() ? start : sorted.getFirst().startDate());
    }

    private OrganizationInfo resolveOrganization(UUID requestedOrganizationId) {
        if (requestedOrganizationId == null) {
            if (organizationContext.isOverlord()) {
                throw new IllegalArgumentException(
                        "Для OVERLORD укажите организацию создаваемого потока.");
            }
            return null;
        }
        if (!organizationContext.isOverlord()) {
            throw new AccessDeniedException(
                    "Только OVERLORD может создать поток в выбранной организации.");
        }
        var bearerToken = organizationContext.getBearerToken()
                .orElseThrow(() -> new AccessDeniedException(
                        "Не удалось подтвердить полномочия OVERLORD."));
        return organizationDirectory.getOrganization(requestedOrganizationId, bearerToken);
    }

    private void applyOrganization(Stream stream, UUID requestedOrganizationId,
                                   OrganizationInfo organization) {
        if (requestedOrganizationId != null) {
            stream.setOrganizationId(organization.id());
            stream.setOrganizationName(organization.name());
            return;
        }
        organizationContext.getOrganizationId().ifPresent(stream::setOrganizationId);
        organizationContext.getOrganizationName().ifPresent(stream::setOrganizationName);
    }

    private Stream buildStreamEntity(StreamCreateDto dto, UUID requestedOrganizationId,
                                     OrganizationInfo organization) {
        var streamEntity = streamMapper.mapFromDto(dto);
        streamEntity.setRequestId(dto.requestId());
        if (dto.trackingStages() != null || dto.trackStartDate() == null) {
            var stages = dto.trackingStages();
            applyTrackingStages(streamEntity, stages == null ? List.of() : stages);
        }
        applyOrganization(streamEntity, requestedOrganizationId, organization);
        var ntiMarkets = ntiMarketService.getNtiMarkets(dto.ntiMarketIds());
        streamEntity.addNtiMarkets(ntiMarkets);
        return streamEntity;
    }

    private StreamDto existingStreamDto(Stream existing, UUID requestedOrganizationId,
                                        Stream candidate) {
        if (requestedOrganizationId != null) {
            if (!requestedOrganizationId.equals(existing.getOrganizationId())) {
                throw new AccessDeniedException(
                        "Идентификатор запроса уже использован для другой организации.");
            }
        } else {
            organizationContext.checkOrganizationAccess(existing.getOrganizationId());
        }
        if (!hasSameCreationPayload(existing, candidate)) {
            throw new StreamRequestConflictException(
                    "Поток с этим идентификатором запроса уже создан с другими данными.");
        }
        return streamMapper.mapToDto(existing);
    }

    private static boolean hasSameCreationPayload(Stream existing, Stream candidate) {
        return Objects.equals(existing.getName(), candidate.getName())
                && Objects.equals(existing.getStartDate(), candidate.getStartDate())
                && Objects.equals(existing.getEndDate(), candidate.getEndDate())
                && Objects.equals(existing.getTrackStartDate(), candidate.getTrackStartDate())
                && Objects.equals(existing.getDescription(), candidate.getDescription())
                && Objects.equals(existing.getMeetingsCount(), candidate.getMeetingsCount())
                && normalizedTrackingStages(existing.getTrackingStages())
                        .equals(normalizedTrackingStages(candidate.getTrackingStages()))
                && ntiMarketIds(existing.getNtiMarkets())
                        .equals(ntiMarketIds(candidate.getNtiMarkets()));
    }

    private static List<TrackingStage> normalizedTrackingStages(List<TrackingStage> stages) {
        if (stages == null) {
            return List.of();
        }
        return stages.stream()
                .sorted(Comparator.comparing(TrackingStage::startDate)
                        .thenComparing(TrackingStage::endDate))
                .toList();
    }

    private static Set<UUID> ntiMarketIds(Set<NTIMarket> markets) {
        if (markets == null) {
            return Set.of();
        }
        return markets.stream()
                .map(NTIMarket::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
    }
}