package net.trackme.backend.rest.api.admin;

import com.fasterxml.jackson.databind.ObjectMapper;
import net.trackme.backend.BaseApplicationTest;
import net.trackme.backend.domain.NTIMarket;
import net.trackme.backend.domain.Stream;
import net.trackme.backend.domain.TrackingStage;
import net.trackme.backend.repos.NtiMarketRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WithMockUser(value = BaseApplicationTest.USER, roles = "ADMIN")
class StreamAdminRestControllerImplTest extends BaseApplicationTest {

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private NtiMarketRepository ntiMarketRepository;

    @Test
    void createStream_success() throws Exception {
        var trackStartDate = LocalDate.now().plusDays(1);
        var startDate = LocalDate.now();
        var endDate = startDate.plusYears(1);

        var ntiMarkets = ntiMarketRepository.findAll().stream()
                .map(NTIMarket::getId)
                .map(UUID::toString)
                .toList();

        mockMvc.perform(post("/api/v1/admin/stream")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Test name",
                                  "startDate": "%s",
                                  "endDate": "%s",
                                  "ntiMarketIds": ["%s"],
                                  "description": "Test description",
                                  "trackStartDate": "%s"
                                }
                                """.formatted(startDate,
                                endDate,
                                String.join("\", \"", ntiMarkets),
                                trackStartDate)))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").exists())
                .andExpect(jsonPath("$.name", is("Test name")))
                .andExpect(jsonPath("$.startDate", is(startDate.toString())))
                .andExpect(jsonPath("$.endDate", is(endDate.toString())))
                .andExpect(jsonPath("$.description", is("Test description")))
                .andExpect(jsonPath("$.trackStartDate", is(trackStartDate.toString())));
    }

    @Test
    void createStreamRetryWithSameRequestIdIsIdempotentAndChangedPayloadConflicts() throws Exception {
        var start = LocalDate.now(ZoneId.systemDefault()).plusMonths(1);
        var requestId = UUID.randomUUID();
        var body = new HashMap<String, Object>(Map.of(
                "name", "Idempotent stream",
                "startDate", start,
                "endDate", start.plusMonths(2),
                "meetingsCount", 5,
                "ntiMarketIds", List.of(ntiMarketRepository.findAll().getFirst().getId()),
                "requestId", requestId
        ));
        var firstResponse = mockMvc.perform(post("/api/v1/admin/stream")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name", is("Idempotent stream")))
                .andReturn().getResponse();
        var streamId = objectMapper.readTree(firstResponse.getContentAsString()).get("id").asText();
        var countAfterCreate = streamRepository.count();

        mockMvc.perform(post("/api/v1/admin/stream")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is(streamId)))
                .andExpect(jsonPath("$.name", is("Idempotent stream")));
        assertThat(streamRepository.count()).isEqualTo(countAfterCreate);

        var changedBody = new HashMap<>(body);
        changedBody.put("name", "Changed name");
        mockMvc.perform(post("/api/v1/admin/stream")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(changedBody)))
                .andExpect(status().isConflict());
        assertThat(streamRepository.count()).isEqualTo(countAfterCreate);
    }

    @Test
    void createsStreamWithStagesAndReadsThemBackInDateOrder() throws Exception {
        var start = LocalDate.now(ZoneId.systemDefault()).plusMonths(1);
        var first = new TrackingStage(start, start.plusWeeks(4).minusDays(1));
        var second = new TrackingStage(start.plusMonths(2), start.plusMonths(3));
        var body = Map.of(
                "name", "Stream with stages",
                "startDate", start,
                "endDate", second.endDate(),
                "meetingsCount", 8,
                "ntiMarketIds", List.of(ntiMarketRepository.findAll().getFirst().getId()),
                "trackingStages", List.of(second, first)
        );

        var response = mockMvc.perform(post("/api/v1/admin/stream")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isOk())
                .andReturn().getResponse();
        var streamId = objectMapper.readTree(response.getContentAsString()).get("id").asText();

        mockMvc.perform(get("/api/v1/admin/stream/{id}", streamId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trackingStages[0].startDate").value(first.startDate().toString()))
                .andExpect(jsonPath("$.trackingStages[1].endDate").value(second.endDate().toString()));

        var withoutStages = new HashMap<>(body);
        withoutStages.put("trackingStages", List.of());
        mockMvc.perform(patch("/api/v1/admin/stream/{id}", streamId)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(withoutStages)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.trackingStages").isEmpty());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void rejectsOverlappingStagesOrStagesOutsideTheStreamPeriod(boolean overlapping) throws Exception {
        var start = LocalDate.now(ZoneId.systemDefault()).plusMonths(1);
        var end = start.plusWeeks(8);
        var first = new TrackingStage(start, start.plusWeeks(4));
        var second = overlapping
                ? new TrackingStage(first.endDate(), end)
                : new TrackingStage(first.endDate().plusDays(1), end.plusDays(1));
        var body = Map.of(
                "name", "Invalid tracking schedule",
                "startDate", start,
                "endDate", end,
                "ntiMarketIds", List.of(ntiMarketRepository.findAll().getFirst().getId()),
                "trackingStages", List.of(first, second)
        );

        mockMvc.perform(post("/api/v1/admin/stream")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void createStream_validationError() throws Exception {
        mockMvc.perform(post("/api/v1/admin/stream")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andDo(print())
                .andExpect(status().isBadRequest());
    }

    @Test
    void updateStream_success() throws Exception {
        var stream = streamRepository.findAll().getFirst();
        var trackStartDate = LocalDate.now().plusDays(1);
        var startDate = LocalDate.now();

        var startDateToUpdate = startDate.plusYears(1);
        var endDateToUpdate = startDateToUpdate.plusDays(60);

        var ntiMarkets = ntiMarketRepository.findAll().stream()
                .map(NTIMarket::getId)
                .map(UUID::toString)
                .toList();

        var body = Map.of(
                "name", "Test name",
                "startDate", startDateToUpdate,
                "endDate", endDateToUpdate,
                "trackStartDate", trackStartDate,
                "ntiMarketIds", ntiMarkets
        );

        var request = patch("/api/v1/admin/stream/{id}", stream.getId())
            .with(csrf())
            .param("streamId", stream.getId().toString())
            .contentType(MediaType.APPLICATION_JSON)
            .content(objectMapper.writeValueAsString(body));

        mockMvc.perform(request)
            .andDo(print())
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.name", is("Test name")))
            .andExpect(jsonPath("$.startDate", is(startDateToUpdate.toString())))
            .andExpect(jsonPath("$.endDate", is(endDateToUpdate.toString())))
            .andExpect(jsonPath("$.trackStartDate", is(trackStartDate.toString())));
    }

    @Test
    @WithMockUser(value = BaseApplicationTest.USER, roles = "SUPER_ADMIN")
    void deleteStream_success() throws Exception {
        var stream = streamRepository.findAll().getFirst();

        mockMvc.perform(delete("/api/v1/admin/stream/%s".formatted(stream.getId().toString()))
                        .with(csrf())
                        .param("streamId", stream.getId().toString()))
                .andDo(print())
                .andExpect(status().isNoContent());
    }

    @Test
    void findAllStreams_success() throws Exception {
        streamRepository.save(Stream.builder()
                .name("stream 2")
                .startDate(LocalDate.now())
                .endDate(LocalDate.now().plusDays(1))
                .build());
        streamRepository.save(Stream.builder()
                .name("stream 3")
                .startDate(LocalDate.now())
                .endDate(LocalDate.now().plusDays(1))
                .build());

        mockMvc.perform(post("/api/v1/admin/streams")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "filters": []
                                }
                                """))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].name").value("stream 1"))
                .andExpect(jsonPath("$.content[1].name").value("stream 2"))
                .andExpect(jsonPath("$.content[2].name").value("stream 3"))
                .andExpect(jsonPath("$.page.totalElements").value(3));
    }

    @Test
    void getByIdStream_success() throws Exception {
        var ntiMarket = ntiMarketRepository.findAll().getFirst();
        var startDate = LocalDate.now();
        var endDate = startDate.plusYears(1);

        var stream = Stream.builder()
                .name("Test name")
                .startDate(startDate)
                .endDate(endDate)
                .ntiMarkets(Set.of(ntiMarket))
                .build();
        streamRepository.save(stream);

        mockMvc.perform(get("/api/v1/admin/stream/%s".formatted(stream.getId().toString()))
                        .with(csrf())
                        .param("streamId", stream.getId().toString()))
                .andDo(print())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id", is(stream.getId().toString())))
                .andExpect(jsonPath("$.name", is(stream.getName())))
                .andExpect(jsonPath("$.startDate", is(stream.getStartDate().toString())))
                .andExpect(jsonPath("$.endDate", is(stream.getEndDate().toString())));
    }

    @Test
    void getByIdStream_notFound() throws Exception {
        mockMvc.perform(get("/api/v1/admin/stream/%s".formatted("00000000-0000-0000-0000-000000000000"))
                        .with(csrf())
                        .param("streamId", "00000000-0000-0000-0000-000000000000"))
                .andDo(print())
                .andExpect(status().isNotFound());
    }
}