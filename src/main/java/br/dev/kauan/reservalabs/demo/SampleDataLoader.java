package br.dev.kauan.reservalabs.demo;

import br.dev.kauan.reservalabs.common.Exceptions.BusinessRuleException;
import br.dev.kauan.reservalabs.common.Exceptions.ConflictException;
import br.dev.kauan.reservalabs.lab.Laboratory;
import br.dev.kauan.reservalabs.lab.LaboratoryRepository;
import br.dev.kauan.reservalabs.reservation.ReservationDtos.ReservationRequest;
import br.dev.kauan.reservalabs.reservation.ReservationDtos.ReservationResponse;
import br.dev.kauan.reservalabs.reservation.ReservationDtos.SeriesRequest;
import br.dev.kauan.reservalabs.reservation.ReservationRepository;
import br.dev.kauan.reservalabs.reservation.ReservationService;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.TemporalAdjusters;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;

/**
 * Reservas de exemplo (fictícias), criadas pelo próprio serviço para respeitar todas as regras: treinos diários
 * de robótica, uma aula semanal em série, oficinas, práticas e um cancelamento. Só roda no perfil {@code demo}.
 *
 * <p>Roda a cada inicialização e é idempotente: a agenda é ancorada na segunda-feira da semana atual e da
 * seguinte, e cada reserva só é criada se ainda não existir uma do mesmo solicitante no mesmo laboratório e
 * horário. Reiniciar na mesma semana não duplica nada; reiniciar semanas depois completa a agenda a partir de
 * "agora", então a demo sempre tem reservas futuras. Horários que já passaram ou que alguém já ocupou pela API
 * são simplesmente pulados.
 */
@Component
@Profile("demo")
public class SampleDataLoader implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SampleDataLoader.class);

    static final int SERIES_WEEKS = 6;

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
        try {
            log.info("Sample data: {} reservations created", load());
        } catch (RuntimeException ex) {
            // Dados de demonstração nunca devem impedir a API de subir
            log.warn("Sample data could not be loaded", ex);
        }
    }

    /** Completa a agenda de exemplo da semana atual e da próxima e devolve quantas reservas foram criadas. */
    public int load() {
        Map<String, Laboratory> labs = laboratories.findAll().stream()
                .collect(Collectors.toMap(Laboratory::getCode, Function.identity()));
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate thisMonday = now.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));

        int created = 0;
        for (LocalDate monday : new LocalDate[] {thisMonday, thisMonday.plusWeeks(1)}) {
            created += loadWeek(labs, monday, now);
        }
        return created;
    }

    private int loadWeek(Map<String, Laboratory> labs, LocalDate monday, LocalDateTime now) {
        int created = 0;

        Laboratory robotics = labs.get("ROB-01");
        if (robotics != null) {
            for (int day = 0; day < 5; day++) {
                created += book(robotics, "Robotics team", "robotics.team@example.com", "Sumo robot practice", 8,
                        monday.plusDays(day).atTime(14, 0), LocalTime.of(16, 0), now, false);
            }
        }

        Laboratory electronics = labs.get("ELE-01");
        if (electronics != null) {
            // Uma série de semanas seguidas: só começa outra quando a anterior já não cobre esta segunda-feira
            created += series(electronics, "Prof. Ana Souza", "ana.souza@example.com", "Digital electronics class",
                    22, monday.atTime(19, 0), LocalTime.of(22, 0), now);
        }

        Laboratory computers = labs.get("INF-01");
        if (computers != null) {
            for (int day : new int[] {0, 2, 4}) {
                created += book(computers, "Data Science Club", "datascience.club@example.com",
                        "Python and SQL workshop", 30, monday.plusDays(day).atTime(8, 0), LocalTime.of(10, 0), now,
                        false);
            }
        }

        Laboratory physics = labs.get("FIS-01");
        if (physics != null) {
            for (int day : new int[] {1, 3}) {
                created += book(physics, "Prof. Carlos Lima", "carlos.lima@example.com", "Optics lab practice", 20,
                        monday.plusDays(day).atTime(10, 0), LocalTime.of(12, 0), now, false);
            }
        }

        Laboratory workshop = labs.get("MEC-01");
        if (workshop != null) {
            created += book(workshop, "Mini Baja team", "minibaja@example.com", "Machining of suspension parts", 6,
                    monday.plusDays(2).atTime(13, 0), LocalTime.of(15, 0), now, true);
        }
        return created;
    }

    /** Cria uma reserva (e opcionalmente a cancela) se o horário ainda está no futuro e ela ainda não existe. */
    private int book(Laboratory lab, String name, String email, String purpose, int attendees, LocalDateTime start,
                     LocalTime end, LocalDateTime now, boolean cancel) {
        if (!start.isAfter(now) || alreadyExists(lab, start, email)) {
            return 0;
        }
        try {
            ReservationResponse reservation = service.create(new ReservationRequest(lab.getId(), name, email, purpose,
                    attendees, start, start.toLocalDate().atTime(end)));
            if (cancel) {
                service.cancel(reservation.id(), email);
            }
            return 1;
        } catch (ConflictException | BusinessRuleException | DataIntegrityViolationException ex) {
            log.debug("Sample reservation at {} on {} skipped: {}", lab.getCode(), start, ex.getMessage());
            return 0;
        }
    }

    private int series(Laboratory lab, String name, String email, String purpose, int attendees,
                       LocalDateTime firstStart, LocalTime end, LocalDateTime now) {
        if (!firstStart.isAfter(now) || alreadyExists(lab, firstStart, email)) {
            return 0;
        }
        try {
            return service.createSeries(new SeriesRequest(lab.getId(), name, email, purpose, attendees, firstStart,
                    firstStart.toLocalDate().atTime(end), SERIES_WEEKS)).occurrences();
        } catch (ConflictException | BusinessRuleException | DataIntegrityViolationException ex) {
            log.debug("Sample series at {} from {} skipped: {}", lab.getCode(), firstStart, ex.getMessage());
            return 0;
        }
    }

    private boolean alreadyExists(Laboratory lab, LocalDateTime start, String email) {
        return reservations.existsByLaboratoryIdAndStartsAtAndRequesterEmail(lab.getId(), start, email);
    }
}
