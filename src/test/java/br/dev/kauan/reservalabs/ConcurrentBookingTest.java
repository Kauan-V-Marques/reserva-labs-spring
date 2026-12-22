package br.dev.kauan.reservalabs;

import static org.assertj.core.api.Assertions.assertThat;

import br.dev.kauan.reservalabs.common.Exceptions.ConflictException;
import br.dev.kauan.reservalabs.lab.Laboratory;
import br.dev.kauan.reservalabs.lab.LaboratoryRepository;
import br.dev.kauan.reservalabs.reservation.ReservationDtos.ReservationRequest;
import br.dev.kauan.reservalabs.reservation.ReservationService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * Várias pessoas tentando reservar o mesmo horário ao mesmo tempo, cada uma na sua transação (sem o rollback
 * automático dos outros testes): só uma pode conseguir. No CI roda contra PostgreSQL, com a trava pessimista
 * e a exclusion constraint de verdade.
 */
@SpringBootTest
@ActiveProfiles("test")
class ConcurrentBookingTest {

    private static final int ATTEMPTS = 8;

    @Autowired
    ReservationService service;

    @Autowired
    LaboratoryRepository laboratories;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    Clock clock;

    Long labId;

    @BeforeEach
    void createLab() {
        labId = laboratories.save(new Laboratory("CON-01", "Lab de Concorrencia", "Bloco Z", 30,
                LocalTime.of(7, 0), LocalTime.of(22, 0))).getId();
    }

    @AfterEach
    void removeLab() {
        jdbc.update("DELETE FROM reservations WHERE laboratory_id = ?", labId);
        jdbc.update("DELETE FROM laboratories WHERE id = ?", labId);
    }

    @Test
    void onlyOneOfManySimultaneousRequestsForTheSameSlotSucceeds() throws Exception {
        LocalDate tomorrow = LocalDate.now(clock).plusDays(1);
        CountDownLatch start = new CountDownLatch(1);
        List<String> outcomes = new ArrayList<>();

        try (ExecutorService pool = Executors.newFixedThreadPool(ATTEMPTS)) {
            List<Future<String>> results = IntStream.range(0, ATTEMPTS)
                    .mapToObj(i -> pool.submit(() -> {
                        start.await();
                        try {
                            service.create(new ReservationRequest(labId, "Aluno " + i, "aluno" + i + "@example.com",
                                    "Teste de concorrencia", 5, tomorrow.atTime(10, 0), tomorrow.atTime(11, 0)));
                            return "created";
                        } catch (ConflictException | DataIntegrityViolationException ex) {
                            return "conflict";
                        }
                    }))
                    .toList();
            start.countDown();
            for (Future<String> result : results) {
                outcomes.add(result.get(30, TimeUnit.SECONDS));
            }
        }

        assertThat(outcomes).containsOnlyOnce("created");
        assertThat(outcomes).filteredOn("conflict"::equals).hasSize(ATTEMPTS - 1);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM reservations WHERE laboratory_id = ? AND status = 'CONFIRMED'",
                Integer.class, labId)).isEqualTo(1);
    }

    @Test
    void bookingsForDifferentSlotsDoNotBlockEachOther() throws Exception {
        LocalDate tomorrow = LocalDate.now(clock).plusDays(1);
        CountDownLatch start = new CountDownLatch(1);

        try (ExecutorService pool = Executors.newFixedThreadPool(4)) {
            List<Future<Long>> results = IntStream.range(0, 4)
                    .mapToObj(i -> pool.submit(() -> {
                        start.await();
                        return service.create(new ReservationRequest(labId, "Aluno " + i, "aluno" + i + "@example.com",
                                "Horarios diferentes", 5, tomorrow.atTime(8 + 2 * i, 0), tomorrow.atTime(9 + 2 * i, 0))).id();
                    }))
                    .toList();
            start.countDown();
            for (Future<Long> result : results) {
                assertThat(result.get(30, TimeUnit.SECONDS)).isPositive();
            }
        }
    }
}
