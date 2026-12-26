package net.trackme.backend.usecases;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.trackme.backend.domain.NTIMarket;
import net.trackme.backend.domain.Stream;
import net.trackme.backend.domain.TrackingStage;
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
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.access.AccessDeniedException;

/**
 * Тесты организационной области в административном API потоков.
 */
class StreamAdminUseCaseOrganizationTest {

  private static final UUID ORGANIZATION_ID = UUID.randomUUID();

  private static final String ORGANIZATION_NAME = "Организация А";

  private static final UUID STREAM_ID = UUID.randomUUID();

  private final StreamMapper streamMapper = mock(StreamMapper.class);

  private final MutableStreamService streamService = mock(MutableStreamService.class);

  private final NtiMarketService ntiMarketService = mock(NtiMarketService.class);

  private final OrganizationContext organizationContext = mock(OrganizationContext.class);

  private final OrganizationDirectory organizationDirectory = mock(OrganizationDirectory.class);

  private final StreamAdminUseCase useCase = new StreamAdminUseCase(
      streamMapper, streamService, ntiMarketService, organizationContext, organizationDirectory);

  @Test
  void createStreamAssignsCurrentOrganization() {
    var dto = createDto();
    var stream = new Stream();
    when(streamMapper.mapFromDto(dto)).thenReturn(stream);
    when(organizationContext.getOrganizationId()).thenReturn(Optional.of(ORGANIZATION_ID));
    when(organizationContext.getOrganizationName()).thenReturn(Optional.of(ORGANIZATION_NAME));
    when(ntiMarketService.getNtiMarkets(anyList())).thenReturn(List.of());
    when(streamService.create(stream)).thenReturn(stream);

    useCase.createStream(dto);

    assertThat(stream.getOrganizationId()).isEqualTo(ORGANIZATION_ID);
    assertThat(stream.getOrganizationName()).isEqualTo(ORGANIZATION_NAME);
    verifyNoInteractions(organizationDirectory);
  }

  @Test
  void createStreamReusesExistingStreamByRequestId() {
    var requestId = UUID.randomUUID();
    var dto = createDto(null, requestId);
    var candidate = new Stream();
    var existing = new Stream();
    existing.setId(STREAM_ID);
    existing.setOrganizationId(ORGANIZATION_ID);
    var resultDto = mock(StreamDto.class);
    when(organizationContext.isOverlord()).thenReturn(false);
    when(organizationContext.getOrganizationId()).thenReturn(Optional.of(ORGANIZATION_ID));
    when(streamMapper.mapFromDto(dto)).thenReturn(candidate);
    when(ntiMarketService.getNtiMarkets(anyList())).thenReturn(List.of());
    when(streamService.findByRequestId(requestId)).thenReturn(Optional.of(existing));
    when(streamMapper.mapToDto(existing)).thenReturn(resultDto);

    var result = useCase.createStream(dto);

    assertThat(result).isSameAs(resultDto);
    verify(organizationContext).checkOrganizationAccess(ORGANIZATION_ID);
    verify(streamService).findByRequestId(requestId);
    verify(streamService, org.mockito.Mockito.never()).create(any());
    verifyNoInteractions(organizationDirectory);
  }

  @Test
  void createStreamRejectsRequestIdFromAnotherOrganization() {
    var requestId = UUID.randomUUID();
    var dto = createDto(ORGANIZATION_ID, requestId);
    var candidate = new Stream();
    var existing = new Stream();
    existing.setId(STREAM_ID);
    existing.setOrganizationId(UUID.randomUUID());
    when(organizationContext.isOverlord()).thenReturn(true);
    when(organizationContext.getBearerToken()).thenReturn(Optional.of("overlord-token"));
    when(organizationDirectory.getOrganization(ORGANIZATION_ID, "overlord-token"))
        .thenReturn(new OrganizationInfo(ORGANIZATION_ID, ORGANIZATION_NAME));
    when(streamMapper.mapFromDto(dto)).thenReturn(candidate);
    when(ntiMarketService.getNtiMarkets(anyList())).thenReturn(List.of());
    when(streamService.findByRequestId(requestId)).thenReturn(Optional.of(existing));

    assertThatThrownBy(() -> useCase.createStream(dto))
        .isInstanceOf(AccessDeniedException.class);
    verify(streamService, org.mockito.Mockito.never()).create(any());
  }

  @Test
  void createStreamRecoversExistingStreamAfterConcurrentInsertRace() {
    var requestId = UUID.randomUUID();
    var dto = createDto(null, requestId);
    var stream = new Stream();
    var existing = new Stream();
    existing.setId(STREAM_ID);
    existing.setOrganizationId(ORGANIZATION_ID);
    var resultDto = mock(StreamDto.class);
    when(organizationContext.isOverlord()).thenReturn(false);
    when(organizationContext.getOrganizationId()).thenReturn(Optional.of(ORGANIZATION_ID));
    when(streamService.findByRequestId(requestId))
        .thenReturn(Optional.empty(), Optional.of(existing));
    when(streamMapper.mapFromDto(dto)).thenReturn(stream);
    when(ntiMarketService.getNtiMarkets(anyList())).thenReturn(List.of());
    when(streamService.create(stream))
        .thenThrow(new DataIntegrityViolationException("duplicate request_id"));
    when(streamMapper.mapToDto(existing)).thenReturn(resultDto);

    var result = useCase.createStream(dto);

    assertThat(result).isSameAs(resultDto);
    verify(streamService, org.mockito.Mockito.times(2)).findByRequestId(requestId);
    verify(organizationContext).checkOrganizationAccess(ORGANIZATION_ID);
  }

  @Test
  void createStreamRejectsExistingStreamWithDifferentPayload() {
    var requestId = UUID.randomUUID();
    var dto = createDto(null, requestId);
    var candidate = new Stream();
    candidate.setName("Новое имя");
    var existing = new Stream();
    existing.setId(STREAM_ID);
    existing.setOrganizationId(ORGANIZATION_ID);
    existing.setName("Прежнее имя");
    when(organizationContext.isOverlord()).thenReturn(false);
    when(organizationContext.getOrganizationId()).thenReturn(Optional.of(ORGANIZATION_ID));
    when(streamMapper.mapFromDto(dto)).thenReturn(candidate);
    when(ntiMarketService.getNtiMarkets(anyList())).thenReturn(List.of());
    when(streamService.findByRequestId(requestId)).thenReturn(Optional.of(existing));

    assertThatThrownBy(() -> useCase.createStream(dto))
        .isInstanceOf(StreamRequestConflictException.class)
        .hasMessageContaining("уже создан с другими данными");
    verify(streamService, org.mockito.Mockito.never()).create(any());
  }

  @Test
  void createStreamRejectsChangedPayloadAfterConcurrentInsertRace() {
    var requestId = UUID.randomUUID();
    var dto = createDto(ORGANIZATION_ID, requestId);
    var candidate = new Stream();
    candidate.setName("Новое имя");
    var existing = new Stream();
    existing.setId(STREAM_ID);
    existing.setOrganizationId(ORGANIZATION_ID);
    existing.setName("Прежнее имя");
    when(organizationContext.isOverlord()).thenReturn(true);
    when(organizationContext.getBearerToken()).thenReturn(Optional.of("overlord-token"));
    when(organizationDirectory.getOrganization(ORGANIZATION_ID, "overlord-token"))
        .thenReturn(new OrganizationInfo(ORGANIZATION_ID, ORGANIZATION_NAME));
    when(streamService.findByRequestId(requestId))
        .thenReturn(Optional.empty(), Optional.of(existing));
    when(streamMapper.mapFromDto(dto)).thenReturn(candidate);
    when(ntiMarketService.getNtiMarkets(anyList())).thenReturn(List.of());
    when(streamService.create(candidate))
        .thenThrow(new DataIntegrityViolationException("duplicate request_id"));

    assertThatThrownBy(() -> useCase.createStream(dto))
        .isInstanceOf(StreamRequestConflictException.class);
    verify(streamService, org.mockito.Mockito.times(2)).findByRequestId(requestId);
  }

  @Test
  void createStreamReusesExistingStreamWithSameStagesAndMarkets() {
    var requestId = UUID.randomUUID();
    var dto = createDto(ORGANIZATION_ID, requestId);
    var stage = new TrackingStage(LocalDate.of(2027, 1, 2), LocalDate.of(2027, 1, 10));
    var market = NTIMarket.builder().id(UUID.randomUUID()).name("market").build();
    var candidate = new Stream();
    candidate.setName("Поток");
    candidate.setStartDate(LocalDate.of(2027, 1, 1));
    candidate.setEndDate(LocalDate.of(2027, 2, 1));
    candidate.setTrackStartDate(stage.startDate());
    candidate.setTrackingStages(List.of(stage));
    candidate.setMeetingsCount(7);
    var existing = new Stream();
    existing.setId(STREAM_ID);
    existing.setOrganizationId(ORGANIZATION_ID);
    existing.setName(candidate.getName());
    existing.setStartDate(candidate.getStartDate());
    existing.setEndDate(candidate.getEndDate());
    existing.setTrackStartDate(candidate.getTrackStartDate());
    existing.setTrackingStages(List.of(stage));
    existing.setMeetingsCount(candidate.getMeetingsCount());
    existing.setNtiMarkets(Set.of(market));
    var otherMarket = NTIMarket.builder().id(market.getId()).name("market").build();
    var resultDto = mock(StreamDto.class);
    when(organizationContext.isOverlord()).thenReturn(true);
    when(organizationContext.getBearerToken()).thenReturn(Optional.of("overlord-token"));
    when(organizationDirectory.getOrganization(ORGANIZATION_ID, "overlord-token"))
        .thenReturn(new OrganizationInfo(ORGANIZATION_ID, ORGANIZATION_NAME));
    when(streamMapper.mapFromDto(dto)).thenReturn(candidate);
    when(ntiMarketService.getNtiMarkets(anyList())).thenReturn(List.of(otherMarket));
    when(streamService.findByRequestId(requestId)).thenReturn(Optional.of(existing));
    when(streamMapper.mapToDto(existing)).thenReturn(resultDto);

    var result = useCase.createStream(dto);

    assertThat(result).isSameAs(resultDto);
    verify(streamService, org.mockito.Mockito.never()).create(any());
  }

  @Test
  void createStreamRejectsExistingStreamWithDifferentMarkets() {
    var requestId = UUID.randomUUID();
    var dto = createDto(ORGANIZATION_ID, requestId);
    var requestedMarket = NTIMarket.builder().id(UUID.randomUUID()).name("requested").build();
    var storedMarket = NTIMarket.builder().id(UUID.randomUUID()).name("stored").build();
    var candidate = new Stream();
    var existing = new Stream();
    existing.setId(STREAM_ID);
    existing.setOrganizationId(ORGANIZATION_ID);
    existing.setNtiMarkets(Set.of(storedMarket));
    when(organizationContext.isOverlord()).thenReturn(true);
    when(organizationContext.getBearerToken()).thenReturn(Optional.of("overlord-token"));
    when(organizationDirectory.getOrganization(ORGANIZATION_ID, "overlord-token"))
        .thenReturn(new OrganizationInfo(ORGANIZATION_ID, ORGANIZATION_NAME));
    when(streamMapper.mapFromDto(dto)).thenReturn(candidate);
    when(ntiMarketService.getNtiMarkets(anyList())).thenReturn(List.of(requestedMarket));
    when(streamService.findByRequestId(requestId)).thenReturn(Optional.of(existing));

    assertThatThrownBy(() -> useCase.createStream(dto))
        .isInstanceOf(StreamRequestConflictException.class);
    verify(streamService, org.mockito.Mockito.never()).create(any());
  }

  @Test
  void overlordCreatesStreamInSelectedOrganization() {
    var targetOrganization = UUID.randomUUID();
    var targetName = "ТУСУР";
    var dto = createDto(targetOrganization);
    var stream = new Stream();
    when(streamMapper.mapFromDto(dto)).thenReturn(stream);
    when(organizationContext.isOverlord()).thenReturn(true);
    when(organizationContext.getBearerToken()).thenReturn(Optional.of("overlord-token"));
    when(organizationDirectory.getOrganization(targetOrganization, "overlord-token"))
        .thenReturn(new OrganizationInfo(targetOrganization, targetName));
    when(ntiMarketService.getNtiMarkets(anyList())).thenReturn(List.of());
    when(streamService.create(stream)).thenReturn(stream);

    useCase.createStream(dto);

    assertThat(stream.getOrganizationId()).isEqualTo(targetOrganization);
    assertThat(stream.getOrganizationName()).isEqualTo(targetName);
    verify(organizationDirectory).getOrganization(targetOrganization, "overlord-token");
  }

  @Test
  void overlordWithoutSelectedOrganizationIsRejected() {
    var dto = createDto(null);
    var stream = new Stream();
    when(streamMapper.mapFromDto(dto)).thenReturn(stream);
    when(organizationContext.isOverlord()).thenReturn(true);

    assertThatThrownBy(() -> useCase.createStream(dto))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("организацию");
    verifyNoInteractions(organizationDirectory);
    verify(streamService, org.mockito.Mockito.never()).create(any());
  }

  @Test
  void nonOverlordCannotChooseOrganizationOnCreate() {
    var dto = createDto(ORGANIZATION_ID);
    var stream = new Stream();
    when(streamMapper.mapFromDto(dto)).thenReturn(stream);
    when(organizationContext.isOverlord()).thenReturn(false);

    assertThatThrownBy(() -> useCase.createStream(dto))
        .isInstanceOf(AccessDeniedException.class);
    verifyNoInteractions(organizationDirectory);
    verify(streamService, org.mockito.Mockito.never()).create(any());
  }

  @Test
  void overlordRequiresJwtTokenToResolveOrganization() {
    var dto = createDto(ORGANIZATION_ID);
    var stream = new Stream();
    when(streamMapper.mapFromDto(dto)).thenReturn(stream);
    when(organizationContext.isOverlord()).thenReturn(true);
    when(organizationContext.getBearerToken()).thenReturn(Optional.empty());

    assertThatThrownBy(() -> useCase.createStream(dto))
        .isInstanceOf(AccessDeniedException.class);
    verifyNoInteractions(organizationDirectory);
  }

  @Test
  void updateStreamChecksOrganizationAccess() {
    var stream = new Stream();
    stream.setOrganizationId(ORGANIZATION_ID);
    var updateDto = mock(StreamUpdateDto.class);
    when(updateDto.ntiMarketIds()).thenReturn(List.of());
    when(streamService.getById(STREAM_ID)).thenReturn(stream);
    when(ntiMarketService.getNtiMarkets(anyList())).thenReturn(List.of());
    when(streamService.save(stream)).thenReturn(stream);

    useCase.updateStream(STREAM_ID, updateDto);

    verify(organizationContext).checkOrganizationAccess(ORGANIZATION_ID);
  }

  @Test
  void deleteStreamChecksOrganizationAccess() {
    var stream = new Stream();
    stream.setOrganizationId(ORGANIZATION_ID);
    when(streamService.getById(STREAM_ID)).thenReturn(stream);

    useCase.deleteStream(STREAM_ID);

    verify(organizationContext).checkOrganizationAccess(ORGANIZATION_ID);
    verify(streamService).delete(STREAM_ID);
  }

  @Test
  void findAllStreamsFiltersByOrganizationForRegularUser() {
    var pageable = PageRequest.of(0, 10);
    var filterRequest = mock(FilterRequest.class);
    when(filterRequest.filters()).thenReturn(List.of());
    when(organizationContext.getOrganizationId()).thenReturn(Optional.of(ORGANIZATION_ID));
    when(organizationContext.isOverlord()).thenReturn(false);
    when(streamService.findAll(any(Specification.class), eq(pageable)))
        .thenReturn(new PageImpl<>(List.of()));

    var result = useCase.findAllStreams(filterRequest, pageable);

    assertThat(result).isEmpty();
    verify(streamService).findAll(any(Specification.class), eq(pageable));
  }

  @Test
  void getByIdChecksOrganizationAccess() {
    var stream = new Stream();
    stream.setOrganizationId(ORGANIZATION_ID);
    when(streamService.getById(STREAM_ID)).thenReturn(stream);

    useCase.getById(STREAM_ID);

    verify(organizationContext).checkOrganizationAccess(ORGANIZATION_ID);
  }

  private static StreamCreateDto createDto() {
    return createDto(null);
  }

  private static StreamCreateDto createDto(UUID organizationId) {
    return createDto(organizationId, null);
  }

  private static StreamCreateDto createDto(UUID organizationId, UUID requestId) {
    return new StreamCreateDto("Поток", null, null, List.of(), null,
        java.time.LocalDate.of(2027, 1, 1), null, null, organizationId, requestId);
  }
}
