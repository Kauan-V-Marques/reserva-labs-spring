package br.dev.kauan.reservalabs.reservation;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import org.junit.jupiter.api.Test;

class EarliestBookableStartTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 16);

    private static LocalDateTime at(int hour, int minute) {
        return TODAY.atTime(hour, minute);
    }

    @Test
    void todayStartsAtTheNextSlotAfterNow() {
        assertThat(ReservationService.earliestBookableStart(TODAY, at(10, 7))).contains(LocalTime.of(10, 15));
        assertThat(ReservationService.earliestBookableStart(TODAY, at(10, 59))).contains(LocalTime.of(11, 0));
    }

    @Test
    void nowExactlyOnASlotSkipsToTheNextOne() {
        // a reserva precisa começar depois de agora, então 10:00 em ponto já não serve
        assertThat(ReservationService.earliestBookableStart(TODAY, at(10, 0))).contains(LocalTime.of(10, 15));
    }

    @Test
    void secondsArePartOfNow() {
        LocalDateTime now = at(10, 14).withSecond(30);
        assertThat(ReservationService.earliestBookableStart(TODAY, now)).contains(LocalTime.of(10, 15));
    }

    @Test
    void lateTonightThereIsNoSlotLeftToday() {
        assertThat(ReservationService.earliestBookableStart(TODAY, at(23, 50))).isEmpty();
    }

    @Test
    void futureDaysAreOpenFromMidnightUntilTheBookingWindowEnds() {
        LocalDateTime now = at(10, 0);
        assertThat(ReservationService.earliestBookableStart(TODAY.plusDays(1), now)).contains(LocalTime.MIN);
        assertThat(ReservationService.earliestBookableStart(TODAY.plusDays(ReservationRules.MAX_DAYS_AHEAD), now))
                .contains(LocalTime.MIN);
        assertThat(ReservationService.earliestBookableStart(TODAY.plusDays(ReservationRules.MAX_DAYS_AHEAD + 1), now))
                .isEmpty();
    }

    @Test
    void pastDaysHaveNoBookableStart() {
        assertThat(ReservationService.earliestBookableStart(TODAY.minusDays(1), at(10, 0))).isEmpty();
    }
}
