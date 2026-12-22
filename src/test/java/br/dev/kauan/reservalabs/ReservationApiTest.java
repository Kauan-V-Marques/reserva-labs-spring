package br.dev.kauan.reservalabs;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import br.dev.kauan.reservalabs.demo.SampleDataLoader;
import br.dev.kauan.reservalabs.lab.LaboratoryRepository;
import br.dev.kauan.reservalabs.reservation.BookingMetrics;
import br.dev.kauan.reservalabs.reservation.ReservationRepository;
import br.dev.kauan.reservalabs.reservation.ReservationService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

/**
 * Testes de ponta a ponta da API (HTTP -> serviço -> JPA -> banco).
 * Localmente usam H2; no CI rodam contra um PostgreSQL real.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
@Import(ReservationApiTest.FixedClock.class)
class ReservationApiTest {

    /** "Agora" fixo: segunda-feira, 16/11/2026, 08:00. */
    @TestConfiguration
    static class FixedClock {
        @Bean
        @Primary
        Clock fixedClock() {
            ZoneId zone = ZoneId.of("America/Sao_Paulo");
            return Clock.fixed(LocalDateTime.of(2026, 11, 16, 8, 0).atZone(zone).toInstant(), zone);
        }
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    BookingMetrics metrics;

    @Autowired
    ReservationService service;

    @Autowired
    ReservationRepository reservationRepository;

    @Autowired
    LaboratoryRepository laboratoryRepository;

    @Autowired
    Clock clock;

    long labId;

    @BeforeEach
    void createLab() throws Exception {
        String body = mvc.perform(post("/api/labs").contentType(MediaType.APPLICATION_JSON).content("""
                        {"code": "tst-01", "name": "Lab de Testes", "building": "Bloco T",
                         "capacity": 20, "opensAt": "08:00", "closesAt": "18:00"}
                        """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("TST-01"))
                .andReturn().getResponse().getContentAsString();
        labId = ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    private ResultActions reserve(String start, String end, int attendees, String email) throws Exception {
        return mvc.perform(post("/api/reservations").contentType(MediaType.APPLICATION_JSON).content("""
                {"laboratoryId": %d, "requesterName": "Kauan", "requesterEmail": "%s",
                 "purpose": "Aula pratica", "attendees": %d,
                 "startsAt": "%s", "endsAt": "%s"}
                """.formatted(labId, email, attendees, start, end)));
    }

    private ResultActions reserve(String start, String end) throws Exception {
        return reserve(start, end, 10, "aluno@facens.br");
    }

    @Test
    void createsReservation() throws Exception {
        reserve("2026-11-17T14:00", "2026-11-17T16:00")
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", org.hamcrest.Matchers.startsWith("/api/reservations/")))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.laboratory.code").value("TST-01"))
                .andExpect(jsonPath("$.createdAt").value("2026-11-16T08:00:00"))
                .andExpect(jsonPath("$.updatedAt").value("2026-11-16T08:00:00"))
                .andExpect(jsonPath("$.version").value(0));
    }

    @Test
    void overlappingReservationIsAConflictButBackToBackIsFine() throws Exception {
        reserve("2026-11-17T14:00", "2026-11-17T16:00").andExpect(status().isCreated());

        reserve("2026-11-17T15:00", "2026-11-17T17:00").andExpect(status().isConflict());
        reserve("2026-11-17T13:00", "2026-11-17T14:15").andExpect(status().isConflict());
        reserve("2026-11-17T16:00", "2026-11-17T17:00").andExpect(status().isCreated());
        reserve("2026-11-17T12:00", "2026-11-17T14:00").andExpect(status().isCreated());
    }

    @Test
    void businessRulesReturn422() throws Exception {
        reserve("2026-11-17T17:00", "2026-11-17T19:00")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Laboratory TST-01 is open from 08:00 to 18:00."));
        reserve("2026-11-17T10:00", "2026-11-17T11:00", 21, "aluno@facens.br")
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void invalidFieldsReturn400WithDetails() throws Exception {
        reserve("2026-11-17T10:00", "2026-11-17T11:00", 5, "nao-e-email")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.requesterEmail").exists());
    }

    @Test
    void onlyTheRequesterCanCancelAndCancellingFreesTheSlot() throws Exception {
        String body = reserve("2026-11-18T09:00", "2026-11-18T11:00", 8, "Dono@Facens.br")
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long id = ((Number) JsonPath.read(body, "$.id")).longValue();

        mvc.perform(post("/api/reservations/{id}/cancel", id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requesterEmail\": \"outro@facens.br\"}"))
                .andExpect(status().isForbidden());

        mvc.perform(post("/api/reservations/{id}/cancel", id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requesterEmail\": \"dono@facens.br\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        reserve("2026-11-18T09:00", "2026-11-18T11:00").andExpect(status().isCreated());
    }

    @Test
    void availabilityListsReservedAndFreeSlots() throws Exception {
        reserve("2026-11-19T10:00", "2026-11-19T12:00").andExpect(status().isCreated());
        reserve("2026-11-19T12:00", "2026-11-19T13:00").andExpect(status().isCreated());
        reserve("2026-11-19T17:45", "2026-11-19T18:00").andExpect(status().isUnprocessableContent());

        mvc.perform(get("/api/labs/{id}/availability", labId).param("date", "2026-11-19"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reserved", hasSize(2)))
                .andExpect(jsonPath("$.free", hasSize(2)))
                .andExpect(jsonPath("$.free[0].start").value("08:00:00"))
                .andExpect(jsonPath("$.free[0].end").value("10:00:00"))
                .andExpect(jsonPath("$.free[1].start").value("13:00:00"))
                .andExpect(jsonPath("$.free[1].minutes").value(300))
                .andExpect(jsonPath("$.acceptingReservations").value(true));
    }

    @Test
    void availabilityForTodayOnlyOffersSlotsThatHaveNotStarted() throws Exception {
        // "Agora" é 16/11/2026 08:00: o primeiro início aceito é 08:15
        mvc.perform(get("/api/labs/{id}/availability", labId).param("date", "2026-11-16"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.free", hasSize(1)))
                .andExpect(jsonPath("$.free[0].start").value("08:15:00"))
                .andExpect(jsonPath("$.free[0].end").value("18:00:00"));

        reserve("2026-11-16T08:00", "2026-11-16T09:00").andExpect(status().isUnprocessableContent());
        reserve("2026-11-16T08:15", "2026-11-16T09:00").andExpect(status().isCreated());
    }

    @Test
    void pastDaysAndDaysBeyondTheBookingWindowHaveNoFreeSlots() throws Exception {
        mvc.perform(get("/api/labs/{id}/availability", labId).param("date", "2026-11-13"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.free", hasSize(0)));

        mvc.perform(get("/api/labs/{id}/availability", labId).param("date", "2027-01-16"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.free", hasSize(0)));
    }

    @Test
    void inactiveLaboratoryShowsNoFreeSlots() throws Exception {
        mvc.perform(put("/api/labs/{id}", labId).contentType(MediaType.APPLICATION_JSON).content("""
                        {"code": "TST-01", "name": "Lab de Testes", "building": "Bloco T",
                         "capacity": 20, "opensAt": "08:00", "closesAt": "18:00", "active": false}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(false));

        mvc.perform(get("/api/labs/{id}/availability", labId).param("date", "2026-11-19"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.acceptingReservations").value(false))
                .andExpect(jsonPath("$.free", hasSize(0)));

        reserve("2026-11-19T10:00", "2026-11-19T11:00").andExpect(status().isUnprocessableContent());
    }

    @Test
    void searchFiltersByEmailAndDate() throws Exception {
        reserve("2026-11-20T08:00", "2026-11-20T09:00", 5, "ana@facens.br").andExpect(status().isCreated());
        reserve("2026-11-20T09:00", "2026-11-20T10:00", 5, "bruno@facens.br").andExpect(status().isCreated());
        reserve("2026-11-23T09:00", "2026-11-23T10:00", 5, "ana@facens.br").andExpect(status().isCreated());

        mvc.perform(get("/api/reservations").param("email", "ANA@facens.br").param("date", "2026-11-20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].requesterEmail").value("ana@facens.br"));

        mvc.perform(get("/api/reservations").param("laboratoryId", String.valueOf(labId)))
                .andExpect(jsonPath("$.content", hasSize(3)))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.content[0].startsAt").value("2026-11-20T08:00:00"));

        mvc.perform(get("/api/reservations").param("email", "ana@facens.br")
                        .param("from", "2026-11-21").param("to", "2026-11-30"))
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].startsAt").value("2026-11-23T09:00:00"));
    }

    @Test
    void searchIsPaginatedAndSortable() throws Exception {
        reserve("2026-11-20T08:00", "2026-11-20T09:00").andExpect(status().isCreated());
        reserve("2026-11-21T08:00", "2026-11-21T09:00").andExpect(status().isCreated());
        reserve("2026-11-22T08:00", "2026-11-22T09:00").andExpect(status().isCreated());

        mvc.perform(get("/api/reservations").param("laboratoryId", String.valueOf(labId))
                        .param("size", "2").param("sort", "startsAt,desc"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.content[0].startsAt").value("2026-11-22T08:00:00"))
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2))
                .andExpect(jsonPath("$.totalElements").value(3))
                .andExpect(jsonPath("$.totalPages").value(2));

        mvc.perform(get("/api/reservations").param("laboratoryId", String.valueOf(labId))
                        .param("size", "2").param("page", "1").param("sort", "startsAt,desc"))
                .andExpect(jsonPath("$.content", hasSize(1)))
                .andExpect(jsonPath("$.content[0].startsAt").value("2026-11-20T08:00:00"));
    }

    @Test
    void invalidSearchParametersReturn400() throws Exception {
        mvc.perform(get("/api/reservations").param("sort", "password"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.startsWith("Unsupported sort 'password'")));
        mvc.perform(get("/api/reservations").param("size", "500")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/reservations").param("sort", "startsAt,sideways")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/reservations").param("from", "2026-11-30").param("to", "2026-11-01"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void requesterCanRescheduleAndTheOldSlotBecomesFree() throws Exception {
        long id = idOf(reserve("2026-11-18T09:00", "2026-11-18T11:00", 8, "dono@facens.br"));

        mvc.perform(put("/api/reservations/{id}/period", id).contentType(MediaType.APPLICATION_JSON).content("""
                        {"requesterEmail": "Dono@Facens.br", "startsAt": "2026-11-18T14:00",
                         "endsAt": "2026-11-18T15:30", "attendees": 12}
                        """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.startsAt").value("2026-11-18T14:00:00"))
                .andExpect(jsonPath("$.endsAt").value("2026-11-18T15:30:00"))
                .andExpect(jsonPath("$.attendees").value(12));

        reserve("2026-11-18T09:00", "2026-11-18T11:00").andExpect(status().isCreated());

        // mudar só alguns minutos dentro do próprio horário não conflita consigo mesma
        reschedule(id, "dono@facens.br", "2026-11-18T14:00", "2026-11-18T16:00").andExpect(status().isOk());
    }

    @Test
    void reschedulingFollowsPermissionsRulesAndConflicts() throws Exception {
        long id = idOf(reserve("2026-11-18T09:00", "2026-11-18T10:00", 8, "dono@facens.br"));
        reserve("2026-11-18T13:00", "2026-11-18T15:00").andExpect(status().isCreated());

        reschedule(id, "outro@facens.br", "2026-11-18T11:00", "2026-11-18T12:00").andExpect(status().isForbidden());
        reschedule(id, "dono@facens.br", "2026-11-18T14:00", "2026-11-18T15:00").andExpect(status().isConflict());
        reschedule(id, "dono@facens.br", "2026-11-18T17:00", "2026-11-18T19:00")
                .andExpect(status().isUnprocessableContent());

        mvc.perform(post("/api/reservations/{id}/cancel", id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requesterEmail\": \"dono@facens.br\"}"))
                .andExpect(status().isOk());
        reschedule(id, "dono@facens.br", "2026-11-18T11:00", "2026-11-18T12:00")
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.detail").value("Cancelled reservations cannot be rescheduled."));
    }

    @Test
    void weeklySeriesCreatesEveryOccurrenceAndCanBeCancelledTogether() throws Exception {
        String body = series("2026-11-17T14:00", "2026-11-17T16:00", 3)
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", org.hamcrest.Matchers.startsWith("/api/reservations/series/")))
                .andExpect(jsonPath("$.occurrences").value(3))
                .andExpect(jsonPath("$.reservations[2].startsAt").value("2026-12-01T14:00:00"))
                .andReturn().getResponse().getContentAsString();
        String seriesId = JsonPath.read(body, "$.seriesId");

        mvc.perform(get("/api/reservations/{id}", ((Number) JsonPath.read(body, "$.reservations[1].id")).longValue()))
                .andExpect(jsonPath("$.seriesId").value(seriesId));
        reserve("2026-11-24T15:00", "2026-11-24T16:00").andExpect(status().isConflict());

        mvc.perform(post("/api/reservations/series/{id}/cancel", seriesId).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requesterEmail\": \"outro@facens.br\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/reservations/series/{id}/cancel", seriesId).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requesterEmail\": \"professor@facens.br\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reservations[*].status",
                        org.hamcrest.Matchers.everyItem(org.hamcrest.Matchers.is("CANCELLED"))));

        reserve("2026-11-24T15:00", "2026-11-24T16:00").andExpect(status().isCreated());
        mvc.perform(get("/api/reservations/series/{id}", java.util.UUID.randomUUID())).andExpect(status().isNotFound());
    }

    @Test
    void weeklySeriesIsAllOrNothing() throws Exception {
        reserve("2026-11-24T15:00", "2026-11-24T16:00").andExpect(status().isCreated());

        series("2026-11-17T14:00", "2026-11-17T16:00", 3)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.conflictingDates", hasSize(1)))
                .andExpect(jsonPath("$.conflictingDates[0]").value("2026-11-24"));

        // 05/01 e 12/01 cabem na janela de 60 dias, 19/01 não
        series("2027-01-05T10:00", "2027-01-05T11:00", 3)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.occurrences['2027-01-19']").value(org.hamcrest.Matchers.containsString("60 days")));

        series("2026-11-17T10:00", "2026-11-17T11:00", 20).andExpect(status().isBadRequest());

        mvc.perform(get("/api/reservations").param("laboratoryId", String.valueOf(labId)))
                .andExpect(jsonPath("$.totalElements").value(1));
    }

    @Test
    void availableLaboratoriesFitTheGroupAndAreFreeInThePeriod() throws Exception {
        reserve("2026-11-17T14:00", "2026-11-17T16:00").andExpect(status().isCreated());

        // TST-01 (20 lugares) está ocupado; ROB-01 e MEC-01 são pequenos demais; FIS-01 fecha às 18:00
        mvc.perform(get("/api/labs/available").param("startsAt", "2026-11-17T14:00")
                        .param("endsAt", "2026-11-17T16:00").param("attendees", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].code").value(org.hamcrest.Matchers.contains("ELE-01", "FIS-01", "INF-01")));

        mvc.perform(get("/api/labs/available").param("startsAt", "2026-11-17T17:00")
                        .param("endsAt", "2026-11-17T19:00").param("attendees", "20"))
                .andExpect(jsonPath("$[*].code").value(org.hamcrest.Matchers.contains("ELE-01", "INF-01")));

        mvc.perform(get("/api/labs/available").param("startsAt", "2026-11-17T16:00")
                        .param("endsAt", "2026-11-17T17:00").param("attendees", "20"))
                .andExpect(jsonPath("$[0].code").value("TST-01"));

        mvc.perform(get("/api/labs/available").param("startsAt", "2026-11-15T10:00")
                        .param("endsAt", "2026-11-15T11:00"))
                .andExpect(status().isUnprocessableContent());
    }

    @Test
    void labsCanBeFilteredByBuildingCapacityAndStatus() throws Exception {
        mvc.perform(get("/api/labs").param("building", "bloco a"))
                .andExpect(jsonPath("$[*].code").value(org.hamcrest.Matchers.contains("ELE-01", "ROB-01")));
        mvc.perform(get("/api/labs").param("minCapacity", "30"))
                .andExpect(jsonPath("$[*].code").value(org.hamcrest.Matchers.contains("FIS-01", "INF-01")));

        mvc.perform(put("/api/labs/{id}", labId).contentType(MediaType.APPLICATION_JSON).content("""
                        {"code": "TST-01", "name": "Lab de Testes", "building": "Bloco T",
                         "capacity": 20, "opensAt": "08:00", "closesAt": "18:00", "active": false}
                        """))
                .andExpect(status().isOk());
        mvc.perform(get("/api/labs")).andExpect(jsonPath("$", hasSize(5)));
        mvc.perform(get("/api/labs").param("includeInactive", "true")).andExpect(jsonPath("$", hasSize(6)));
    }

    @Test
    void occupancyReportSummarizesBookedTimePerLabHourAndWeekday() throws Exception {
        reserve("2026-11-17T10:00", "2026-11-17T12:00", 10, "ana@facens.br").andExpect(status().isCreated());
        reserve("2026-11-17T14:30", "2026-11-17T15:30", 6, "bruno@facens.br").andExpect(status().isCreated());
        long cancelled = idOf(reserve("2026-11-17T16:00", "2026-11-17T17:00", 4, "carla@facens.br"));
        mvc.perform(post("/api/reservations/{id}/cancel", cancelled).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requesterEmail\": \"carla@facens.br\"}"))
                .andExpect(status().isOk());

        mvc.perform(get("/api/reports/occupancy").param("from", "2026-11-17").param("to", "2026-11-17")
                        .param("laboratoryId", String.valueOf(labId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.days").value(1))
                .andExpect(jsonPath("$.laboratories", hasSize(1)))
                .andExpect(jsonPath("$.laboratories[0].openMinutes").value(600))
                .andExpect(jsonPath("$.laboratories[0].bookedMinutes").value(180))
                .andExpect(jsonPath("$.laboratories[0].occupancyPercent").value(30.0))
                .andExpect(jsonPath("$.laboratories[0].confirmedReservations").value(2))
                .andExpect(jsonPath("$.laboratories[0].cancelledReservations").value(1))
                .andExpect(jsonPath("$.laboratories[0].cancellationRatePercent").value(33.33))
                .andExpect(jsonPath("$.laboratories[0].averageAttendees").value(8.0))
                .andExpect(jsonPath("$.byHour[*].hour").value(org.hamcrest.Matchers.contains(10, 11, 14, 15)))
                .andExpect(jsonPath("$.byHour[2].bookedMinutes").value(30))
                .andExpect(jsonPath("$.byWeekday[0].dayOfWeek").value("TUESDAY"))
                .andExpect(jsonPath("$.byWeekday[0].bookedMinutes").value(180));

        mvc.perform(get("/api/reports/occupancy").param("from", "2026-11-16").param("to", "2026-11-22"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.laboratories", hasSize(6)))
                .andExpect(jsonPath("$.bookedMinutes").value(180));
    }

    @Test
    void occupancyReportValidatesThePeriod() throws Exception {
        mvc.perform(get("/api/reports/occupancy").param("from", "2026-11-30").param("to", "2026-11-01"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/reports/occupancy").param("from", "2026-01-01").param("to", "2026-12-31"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/reports/occupancy").param("from", "2026-11-01"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void labUpdatesUseEtagsForOptimisticConcurrency() throws Exception {
        String etag = mvc.perform(get("/api/labs/{id}", labId))
                .andExpect(status().isOk())
                .andExpect(header().string("ETag", "\"0\""))
                .andExpect(jsonPath("$.createdAt").value("2026-11-16T08:00:00"))
                .andReturn().getResponse().getHeader("ETag");

        updateLab(etag, 25).andExpect(status().isOk())
                .andExpect(header().string("ETag", "\"1\""))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.capacity").value(25));

        // outra pessoa ainda com a versão 0: não sobrescreve a alteração anterior
        updateLab(etag, 30).andExpect(status().isPreconditionFailed())
                .andExpect(jsonPath("$.currentVersion").value(1));
        updateLab("\"abc\"", 30).andExpect(status().isBadRequest());

        mvc.perform(get("/api/labs/{id}", labId).header("If-None-Match", "\"1\""))
                .andExpect(status().isNotModified());
        mvc.perform(get("/api/labs/{id}", labId))
                .andExpect(jsonPath("$.capacity").value(25));
    }

    @Test
    void cancellingBumpsTheReservationVersion() throws Exception {
        long id = idOf(reserve("2026-11-18T09:00", "2026-11-18T10:00", 8, "dono@facens.br"));

        mvc.perform(post("/api/reservations/{id}/cancel", id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requesterEmail\": \"dono@facens.br\"}"))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.updatedAt").value("2026-11-16T08:00:00"));
    }

    @Test
    void correlationIdIsEchoedAndAddedToProblemDetails() throws Exception {
        mvc.perform(get("/api/reservations/999999").header("X-Correlation-Id", "order-sync-42"))
                .andExpect(status().isNotFound())
                .andExpect(header().string("X-Correlation-Id", "order-sync-42"))
                .andExpect(jsonPath("$.correlationId").value("order-sync-42"))
                .andExpect(jsonPath("$.timestamp").exists());

        // erros tratados pela classe base (JSON malformado) também levam o correlation id
        mvc.perform(post("/api/reservations").header("X-Correlation-Id", "bad-json-1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"laboratoryId\": "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.correlationId").value("bad-json-1"));

        mvc.perform(get("/api/labs").header("X-Correlation-Id", "bad id with spaces"))
                .andExpect(header().string("X-Correlation-Id",
                        org.hamcrest.Matchers.matchesPattern("[0-9a-f-]{36}")));
    }

    @Test
    void bookingMetricsCountCreationsConflictsAndCancellations() throws Exception {
        double created = counter("reservations.created", "kind", "single");
        double conflicts = counter("reservations.conflicts", "operation", "create");
        double cancelled = counter("reservations.cancelled", null, null);

        long id = idOf(reserve("2026-11-19T09:00", "2026-11-19T10:00", 5, "ana@facens.br"));
        reserve("2026-11-19T09:30", "2026-11-19T10:30").andExpect(status().isConflict());
        mvc.perform(post("/api/reservations/{id}/cancel", id).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"requesterEmail\": \"ana@facens.br\"}"))
                .andExpect(status().isOk());

        org.assertj.core.api.Assertions.assertThat(counter("reservations.created", "kind", "single")).isEqualTo(created + 1);
        org.assertj.core.api.Assertions.assertThat(counter("reservations.conflicts", "operation", "create")).isEqualTo(conflicts + 1);
        org.assertj.core.api.Assertions.assertThat(counter("reservations.cancelled", null, null)).isEqualTo(cancelled + 1);
    }

    @Test
    void actuatorAndOpenApiDescribeTheService() throws Exception {
        mvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components.db.status").value("UP"));
        // Health check do Render (render.yaml): só diz se a aplicação subiu, sem consultar o banco
        mvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
        mvc.perform(get("/actuator/info"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.bookingRules.slotMinutes").value(15))
                .andExpect(jsonPath("$.bookingRules.maxDaysAhead").value(60))
                .andExpect(jsonPath("$.app.name").value("Lab Booking API"));
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("Lab Booking API"))
                .andExpect(jsonPath("$.paths['/api/reservations/series'].post").exists())
                .andExpect(jsonPath("$.paths['/api/reports/occupancy'].get").exists());
    }

    @Test
    void sampleDataLoaderFillsThisWeekAndNextThroughTheRules() throws Exception {
        SampleDataLoader loader = new SampleDataLoader(service, reservationRepository, laboratoryRepository, clock);

        // Segunda 08:00: a aula de informática das 08:00 de hoje já não pode ser criada; o resto das duas semanas sim
        org.assertj.core.api.Assertions.assertThat(loader.load()).isEqualTo(27);
        org.assertj.core.api.Assertions.assertThat(loader.load()).isZero();

        mvc.perform(get("/api/reservations").param("email", "robotics.team@example.com"))
                .andExpect(jsonPath("$.totalElements").value(10))
                .andExpect(jsonPath("$.content[0].startsAt").value("2026-11-16T14:00:00"));
        mvc.perform(get("/api/reservations").param("email", "ana.souza@example.com"))
                .andExpect(jsonPath("$.totalElements").value(6))
                .andExpect(jsonPath("$.content[0].seriesId").exists());
        mvc.perform(get("/api/reservations").param("status", "CANCELLED"))
                .andExpect(jsonPath("$.totalElements").value(2));
    }

    private ResultActions updateLab(String ifMatch, int capacity) throws Exception {
        return mvc.perform(put("/api/labs/{id}", labId).header("If-Match", ifMatch)
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"code": "TST-01", "name": "Lab de Testes", "building": "Bloco T",
                         "capacity": %d, "opensAt": "08:00", "closesAt": "18:00"}
                        """.formatted(capacity)));
    }

    private double counter(String name, String tagKey, String tagValue) {
        var search = metrics.registry().find(name);
        var counter = (tagKey == null ? search : search.tag(tagKey, tagValue)).counter();
        return counter == null ? 0 : counter.count();
    }

    private ResultActions reschedule(long id, String email, String start, String end) throws Exception {
        return mvc.perform(put("/api/reservations/{id}/period", id).contentType(MediaType.APPLICATION_JSON).content("""
                {"requesterEmail": "%s", "startsAt": "%s", "endsAt": "%s"}
                """.formatted(email, start, end)));
    }

    private ResultActions series(String start, String end, int weeks) throws Exception {
        return mvc.perform(post("/api/reservations/series").contentType(MediaType.APPLICATION_JSON).content("""
                {"laboratoryId": %d, "requesterName": "Prof. Silva", "requesterEmail": "professor@facens.br",
                 "purpose": "Aula semanal de laboratorio", "attendees": 18,
                 "startsAt": "%s", "endsAt": "%s", "weeks": %d}
                """.formatted(labId, start, end, weeks)));
    }

    private static long idOf(ResultActions created) throws Exception {
        String body = created.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return ((Number) JsonPath.read(body, "$.id")).longValue();
    }

    @Test
    void labsAreListedAndCodesAreUnique() throws Exception {
        mvc.perform(get("/api/labs")).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(6)));

        mvc.perform(post("/api/labs").contentType(MediaType.APPLICATION_JSON).content("""
                        {"code": "ELE-01", "name": "Duplicado", "building": "Bloco A",
                         "capacity": 10, "opensAt": "08:00", "closesAt": "18:00"}
                        """))
                .andExpect(status().isConflict());
    }

    @Test
    void unknownResourcesReturn404() throws Exception {
        mvc.perform(get("/api/reservations/999999")).andExpect(status().isNotFound());
        mvc.perform(get("/api/labs/999999/availability").param("date", "2026-11-20"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Not found"));
    }
}
