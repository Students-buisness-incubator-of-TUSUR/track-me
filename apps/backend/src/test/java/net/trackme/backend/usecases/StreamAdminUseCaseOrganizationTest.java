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
import java.util.UUID;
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
    var existing = existingStream(ORGANIZATION_ID, dto);
    var resultDto = mock(StreamDto.class);
    when(organizationContext.isOverlord()).thenReturn(false);
    when(streamService.findByRequestId(requestId)).thenReturn(Optional.of(existing));
    when(streamMapper.mapToDto(existing)).thenReturn(resultDto);

    var result = useCase.createStream(dto);

    assertThat(result).isSameAs(resultDto);
    verify(organizationContext).checkOrganizationAccess(ORGANIZATION_ID);
    verify(streamService).findByRequestId(requestId);
    verify(streamService, org.mockito.Mockito.never()).create(any());
    verifyNoInteractions(organizationDirectory, ntiMarketService);
  }

  @Test
  void overlordReplaySkipsSsoWhenRequestMatches() {
    var requestId = UUID.randomUUID();
    var dto = createDto(ORGANIZATION_ID, requestId);
    var existing = existingStream(ORGANIZATION_ID, dto);
    var resultDto = mock(StreamDto.class);
    when(organizationContext.isOverlord()).thenReturn(true);
    when(streamService.findByRequestId(requestId)).thenReturn(Optional.of(existing));
    when(streamMapper.mapToDto(existing)).thenReturn(resultDto);

    var result = useCase.createStream(dto);

    assertThat(result).isSameAs(resultDto);
    verify(streamService, org.mockito.Mockito.never()).create(any());
    verifyNoInteractions(organizationDirectory, ntiMarketService);
  }

  @Test
  void createStreamRejectsRequestIdFromAnotherOrganization() {
    var requestId = UUID.randomUUID();
    var dto = createDto(ORGANIZATION_ID, requestId);
    var existing = existingStream(UUID.randomUUID(), dto);
    when(organizationContext.isOverlord()).thenReturn(true);
    when(streamService.findByRequestId(requestId)).thenReturn(Optional.of(existing));

    assertThatThrownBy(() -> useCase.createStream(dto))
        .isInstanceOf(AccessDeniedException.class);
    verify(streamService, org.mockito.Mockito.never()).create(any());
    verifyNoInteractions(organizationDirectory, ntiMarketService);
  }

  @Test
  void nonOverlordReplayWithRequestedOrganizationIsRejected() {
    var requestId = UUID.randomUUID();
    var dto = createDto(ORGANIZATION_ID, requestId);
    var existing = existingStream(ORGANIZATION_ID, dto);
    when(organizationContext.isOverlord()).thenReturn(false);
    when(streamService.findByRequestId(requestId)).thenReturn(Optional.of(existing));

    assertThatThrownBy(() -> useCase.createStream(dto))
        .isInstanceOf(AccessDeniedException.class);
    verify(streamService, org.mockito.Mockito.never()).create(any());
    verifyNoInteractions(organizationDirectory, ntiMarketService);
  }

  @Test
  void overlordReplayWithoutSelectedOrganizationIsRejected() {
    var requestId = UUID.randomUUID();
    var dto = createDto(null, requestId);
    var existing = existingStream(ORGANIZATION_ID, dto);
    when(organizationContext.isOverlord()).thenReturn(true);
    when(streamService.findByRequestId(requestId)).thenReturn(Optional.of(existing));

    assertThatThrownBy(() -> useCase.createStream(dto))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("организацию");
    verify(streamService, org.mockito.Mockito.never()).create(any());
    verifyNoInteractions(organizationDirectory, ntiMarketService);
  }

  @Test
  void createStreamRecoversExistingStreamAfterConcurrentInsertRace() {
    var requestId = UUID.randomUUID();
    var dto = createDto(null, requestId);
    var stream = new Stream();
    var existing = existingStream(ORGANIZATION_ID, dto);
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
    var original = createDto("Поток", List.of(), requestId);
    var changed = createDto("Новое имя", List.of(), requestId);
    var existing = existingStream(ORGANIZATION_ID, original);
    when(organizationContext.isOverlord()).thenReturn(false);
    when(streamService.findByRequestId(requestId)).thenReturn(Optional.of(existing));

    assertThatThrownBy(() -> useCase.createStream(changed))
        .isInstanceOf(StreamRequestConflictException.class)
        .hasMessageContaining("уже создан с другими данными");
    verify(streamService, org.mockito.Mockito.never()).create(any());
    verifyNoInteractions(organizationDirectory, ntiMarketService);
  }

  @Test
  void createStreamRejectsChangedPayloadAfterConcurrentInsertRace() {
    var requestId = UUID.randomUUID();
    var original = createDto("Поток", List.of(), requestId);
    var changed = createDto("Новое имя", List.of(), requestId);
    var existing = existingStream(ORGANIZATION_ID, original);
    var candidate = new Stream();
    when(organizationContext.isOverlord()).thenReturn(false);
    when(organizationContext.getOrganizationId()).thenReturn(Optional.of(ORGANIZATION_ID));
    when(streamService.findByRequestId(requestId))
        .thenReturn(Optional.empty(), Optional.of(existing));
    when(streamMapper.mapFromDto(changed)).thenReturn(candidate);
    when(ntiMarketService.getNtiMarkets(anyList())).thenReturn(List.of());
    when(streamService.create(candidate))
        .thenThrow(new DataIntegrityViolationException("duplicate request_id"));

    assertThatThrownBy(() -> useCase.createStream(changed))
        .isInstanceOf(StreamRequestConflictException.class);
    verify(streamService, org.mockito.Mockito.times(2)).findByRequestId(requestId);
  }

  @Test
  void createStreamReusesExistingStreamWithSameStagesAndMarkets() {
    var requestId = UUID.randomUUID();
    var marketId = UUID.randomUUID();
    var stage = new TrackingStage(LocalDate.of(2027, 1, 2), LocalDate.of(2027, 1, 10));
    var dto = new StreamCreateDto("Поток", LocalDate.of(2027, 1, 1), LocalDate.of(2027, 2, 1),
        List.of(marketId), "Описание", LocalDate.of(2027, 1, 2), 7, List.of(stage),
        ORGANIZATION_ID, requestId);
    var existing = existingStream(ORGANIZATION_ID, dto);
    var resultDto = mock(StreamDto.class);
    when(organizationContext.isOverlord()).thenReturn(true);
    when(streamService.findByRequestId(requestId)).thenReturn(Optional.of(existing));
    when(streamMapper.mapToDto(existing)).thenReturn(resultDto);

    var result = useCase.createStream(dto);

    assertThat(result).isSameAs(resultDto);
    verify(streamService, org.mockito.Mockito.never()).create(any());
    verifyNoInteractions(organizationDirectory, ntiMarketService);
  }

  @Test
  void createStreamRejectsRetryWithAddedMarketId() {
    var requestId = UUID.randomUUID();
    var originalMarket = UUID.randomUUID();
    var original = createDto("Поток", List.of(originalMarket), requestId);
    var changed = createDto("Поток", List.of(originalMarket, UUID.randomUUID()), requestId);
    var existing = existingStream(ORGANIZATION_ID, original);
    when(organizationContext.isOverlord()).thenReturn(false);
    when(streamService.findByRequestId(requestId)).thenReturn(Optional.of(existing));

    assertThatThrownBy(() -> useCase.createStream(changed))
        .isInstanceOf(StreamRequestConflictException.class);
    verify(streamService, org.mockito.Mockito.never()).create(any());
    verifyNoInteractions(organizationDirectory, ntiMarketService);
  }

  @Test
  void createStreamStoresRequestHashForIdempotentRequest() {
    var requestId = UUID.randomUUID();
    var dto = createDto(ORGANIZATION_ID, requestId);
    var stream = new Stream();
    when(streamMapper.mapFromDto(dto)).thenReturn(stream);
    when(organizationContext.isOverlord()).thenReturn(true);
    when(organizationContext.getBearerToken()).thenReturn(Optional.of("overlord-token"));
    when(organizationDirectory.getOrganization(ORGANIZATION_ID, "overlord-token"))
        .thenReturn(new OrganizationInfo(ORGANIZATION_ID, ORGANIZATION_NAME));
    when(ntiMarketService.getNtiMarkets(anyList())).thenReturn(List.of());
    when(streamService.create(stream)).thenReturn(stream);

    useCase.createStream(dto);

    assertThat(stream.getRequestId()).isEqualTo(requestId);
    assertThat(stream.getRequestHash()).isEqualTo(StreamAdminUseCase.requestFingerprint(dto));
  }

  @Test
  void requestFingerprintIsIndependentOfMarketAndStageInputOrder() {
    var marketA = UUID.randomUUID();
    var marketB = UUID.randomUUID();
    var stageA = new TrackingStage(LocalDate.of(2027, 1, 2), LocalDate.of(2027, 1, 10));
    var stageB = new TrackingStage(LocalDate.of(2027, 1, 11), LocalDate.of(2027, 1, 20));
    var first = new StreamCreateDto("Поток", LocalDate.of(2027, 1, 1), LocalDate.of(2027, 2, 1),
        List.of(marketA, marketB, marketA), "Описание", LocalDate.of(2027, 1, 2), 7,
        List.of(stageA, stageB), ORGANIZATION_ID, UUID.randomUUID());
    var second = new StreamCreateDto("Поток", LocalDate.of(2027, 1, 1), LocalDate.of(2027, 2, 1),
        List.of(marketB, marketA), "Описание", LocalDate.of(2027, 1, 2), 7,
        List.of(stageB, stageA), ORGANIZATION_ID, UUID.randomUUID());

    assertThat(StreamAdminUseCase.requestFingerprint(first))
        .isEqualTo(StreamAdminUseCase.requestFingerprint(second));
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

  private static Stream existingStream(UUID organizationId, StreamCreateDto dto) {
    var stream = new Stream();
    stream.setId(STREAM_ID);
    stream.setOrganizationId(organizationId);
    stream.setRequestHash(StreamAdminUseCase.requestFingerprint(dto));
    return stream;
  }

  private static StreamCreateDto createDto() {
    return createDto(null);
  }

  private static StreamCreateDto createDto(UUID organizationId) {
    return createDto(organizationId, null);
  }

  private static StreamCreateDto createDto(UUID organizationId, UUID requestId) {
    return new StreamCreateDto("Поток", null, null, List.of(), null,
        LocalDate.of(2027, 1, 1), null, null, organizationId, requestId);
  }

  private static StreamCreateDto createDto(String name, List<UUID> ntiMarketIds, UUID requestId) {
    return new StreamCreateDto(name, null, null, ntiMarketIds, null,
        LocalDate.of(2027, 1, 1), null, null, null, requestId);
  }
}
