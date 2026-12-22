package br.dev.kauan.reservalabs.demo;

import br.dev.kauan.reservalabs.lab.Laboratory;
import br.dev.kauan.reservalabs.lab.LaboratoryRepository;
import br.dev.kauan.reservalabs.reservation.ReservationDtos.ReservationRequest;
import br.dev.kauan.reservalabs.reservation.ReservationDtos.ReservationResponse;
import br.dev.kauan.reservalabs.reservation.ReservationDtos.SeriesRequest;
import br.dev.kauan.reservalabs.reservation.ReservationRepository;
import br.dev.kauan.reservalabs.reservation.ReservationService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * Reservas de exemplo (fictícias) para a semana seguinte, criadas pelo próprio serviço para respeitar todas as
 * regras: treinos diários de robótica, uma aula semanal em série, oficinas, práticas e um cancelamento.
 * Só roda no perfil {@code demo} e quando ainda não existe nenhuma reserva.
 */
@Component
@Profile("demo")
public class SampleDataLoader implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SampleDataLoader.class);

    private final ReservationService service;
    private final ReservationRepository reservations;
    private final LaboratoryRepository laboratories;
    private final Clock clock;

    public SampleDataLoader(ReservationService service, ReservationRepository reservations,
                            LaboratoryRepository laboratories, Clock clock) {
        this.service = service;
        this.reservations = reservations;
        this.laboratories = laboratories;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        int created = load();
        log.info("Sample data: {} reservations created", created);
    }

    /** Cria as reservas de exemplo e devolve quantas foram criadas (0 se já havia reservas). */
    public int load() {
        if (reservations.count() > 0) {
            return 0;
        }
        Map<String, Laboratory> labs = laboratories.findAll().stream()
                .collect(Collectors.toMap(Laboratory::getCode, Function.identity()));
        LocalDate first = LocalDate.now(clock).plusDays(1);
        int created = 0;

        Laboratory robotics = labs.get("ROB-01");
        if (robotics != null) {
            for (int day = 0; day < 5; day++) {
                book(robotics, "Robotics team", "robotics.team@example.com", "Sumo robot practice", 8,
                        first.plusDays(day), LocalTime.of(14, 0), LocalTime.of(16, 0));
                created++;
            }
        }

        Laboratory electronics = labs.get("ELE-01");
        if (electronics != null) {
            created += service.createSeries(new SeriesRequest(electronics.getId(), "Prof. Ana Souza",
                    "ana.souza@example.com", "Digital electronics class", 22, first.atTime(19, 0),
                    first.atTime(22, 0), 6)).occurrences();
        }

        Laboratory computers = labs.get("INF-01");
        if (computers != null) {
            for (int day = 0; day < 3; day++) {
                book(computers, "Data Science Club", "datascience.club@example.com", "Python and SQL workshop", 30,
                        first.plusDays(day * 2L), LocalTime.of(8, 0), LocalTime.of(10, 0));
                created++;
            }
        }

        Laboratory physics = labs.get("FIS-01");
        if (physics != null) {
            for (int day : new int[] {1, 3}) {
                book(physics, "Prof. Carlos Lima", "carlos.lima@example.com", "Optics lab practice", 20,
                        first.plusDays(day), LocalTime.of(10, 0), LocalTime.of(12, 0));
                created++;
            }
        }

        Laboratory workshop = labs.get("MEC-01");
        if (workshop != null) {
            ReservationResponse machining = book(workshop, "Mini Baja team", "minibaja@example.com",
                    "Machining of suspension parts", 6, first.plusDays(2), LocalTime.of(13, 0), LocalTime.of(15, 0));
            service.cancel(machining.id(), "minibaja@example.com");
            created++;
        }
        return created;
    }

    private ReservationResponse book(Laboratory lab, String name, String email, String purpose, int attendees,
                                     LocalDate day, LocalTime start, LocalTime end) {
        return service.create(new ReservationRequest(lab.getId(), name, email, purpose, attendees,
                day.atTime(start), day.atTime(end)));
    }
}
