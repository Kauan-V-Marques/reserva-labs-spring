package br.dev.kauan.reservalabs.demo;

import static org.assertj.core.api.Assertions.assertThat;

import br.dev.kauan.reservalabs.lab.LaboratoryRepository;
import br.dev.kauan.reservalabs.reservation.BookingMetrics;
import br.dev.kauan.reservalabs.reservation.Reservation;
import br.dev.kauan.reservalabs.reservation.ReservationDtos.ReservationRequest;
import br.dev.kauan.reservalabs.reservation.ReservationRepository;
import br.dev.kauan.reservalabs.reservation.ReservationService;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

/**
 * Os dados de demo rodam a cada inicialização (o Render reinicia e hiberna o serviço com frequência):
 * reiniciar não pode duplicar reservas nem falhar, e semanas depois a agenda volta a ter reservas futuras.
 */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class SampleDataLoaderTest {

    private static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");

    private static final Set<String> DEMO_EMAILS = Set.of("robotics.team@example.com", "ana.souza@example.com",
            "datascience.club@example.com", "carlos.lima@example.com", "minibaja@example.com");

    /** Segunda-feira, 16/11/2026, 08:00. */
    private static final LocalDateTime MONDAY = LocalDateTime.of(2026, 11, 16, 8, 0);

    @Autowired
    ReservationRepository reservations;

    @Autowired
    LaboratoryRepository laboratories;

    @Autowired
    BookingMetrics metrics;

    @Test
    void restartingInTheSameWeekCreatesNothingNew() {
        LocalDateTime wednesday = MONDAY.plusDays(2).withHour(10);

        // Quarta 10:00: o que já passou nesta semana é pulado; a próxima semana vem completa
        assertThat(loaderAt(wednesday).load()).isEqualTo(23);
        List<Reservation> afterFirstBoot = demoReservations();

        assertThat(loaderAt(wednesday.withHour(15)).load()).isZero();
        assertThat(loaderAt(wednesday.plusDays(1)).load()).isZero();

        assertThat(demoReservations()).hasSameSizeAs(afterFirstBoot);
        assertNoDuplicates();
    }

    @Test
    void bootingWeeksLaterTopsUpTheScheduleWithoutDuplicates() {
        assertThat(loaderAt(MONDAY).load()).isEqualTo(27);

        // Uma semana depois: a semana atual já existe e a série semanal ainda cobre a próxima segunda-feira
        assertThat(loaderAt(MONDAY.plusWeeks(1)).load()).isEqualTo(11);
        assertNoDuplicates();

        // Onze semanas depois tudo ficou no passado: a agenda é recriada a partir de agora
        LocalDateTime muchLater = MONDAY.plusWeeks(11);
        assertThat(loaderAt(muchLater).load()).isEqualTo(27);
        assertNoDuplicates();
        assertThat(demoReservations())
                .filteredOn(r -> r.getStatus() == Reservation.Status.CONFIRMED && r.getStartsAt().isAfter(muchLater))
                .hasSize(25);
        assertThat(loaderAt(muchLater).load()).isZero();
    }

    @Test
    void aSlotAlreadyTakenThroughTheApiIsSkippedInsteadOfFailingTheBoot() {
        Long robotics = laboratories.findAll().stream().filter(lab -> lab.getCode().equals("ROB-01")).findFirst()
                .orElseThrow().getId();
        serviceAt(MONDAY).create(new ReservationRequest(robotics, "Visitor", "visitor@example.org", "Demo test", 4,
                MONDAY.plusDays(1).withHour(14).withMinute(30), MONDAY.plusDays(1).withHour(15).withMinute(30)));

        assertThat(loaderAt(MONDAY).load()).isEqualTo(26);
        assertThat(loaderAt(MONDAY).load()).isZero();
        assertNoDuplicates();
    }

    private SampleDataLoader loaderAt(LocalDateTime now) {
        return new SampleDataLoader(serviceAt(now), reservations, laboratories, clockAt(now));
    }

    private ReservationService serviceAt(LocalDateTime now) {
        return new ReservationService(reservations, laboratories, clockAt(now), metrics);
    }

    private static Clock clockAt(LocalDateTime now) {
        return Clock.fixed(now.atZone(ZONE).toInstant(), ZONE);
    }

    private List<Reservation> demoReservations() {
        return reservations.findAll().stream().filter(r -> DEMO_EMAILS.contains(r.getRequesterEmail())).toList();
    }

    private void assertNoDuplicates() {
        List<Reservation> demo = demoReservations();
        Set<String> distinct = demo.stream()
                .map(r -> r.getLaboratory().getId() + "|" + r.getStartsAt() + "|" + r.getRequesterEmail())
                .collect(Collectors.toSet());
        assertThat(distinct).hasSize(demo.size());
    }
}
