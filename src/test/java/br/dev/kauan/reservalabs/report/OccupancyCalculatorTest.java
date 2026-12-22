package br.dev.kauan.reservalabs.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class OccupancyCalculatorTest {

    private static final LocalTime OPENS = LocalTime.of(8, 0);
    private static final LocalTime CLOSES = LocalTime.of(18, 0);

    private static LocalDateTime at(String time) {
        return LocalDateTime.parse("2026-11-17T" + time);
    }

    @Test
    void openMinutesMultipliesOpeningHoursByDays() {
        assertThat(OccupancyCalculator.openMinutes(OPENS, CLOSES, 7)).isEqualTo(4200);
        assertThat(OccupancyCalculator.openMinutes(LocalTime.of(7, 30), LocalTime.of(22, 30), 1)).isEqualTo(900);
    }

    @ParameterizedTest(name = "{0}-{1} -> {2} min")
    @CsvSource({
            "10:00, 12:00, 120",
            "07:00, 09:00, 60",   // começa antes de abrir
            "17:30, 19:00, 30",   // termina depois de fechar
            "18:00, 20:00, 0",    // totalmente fora do expediente
            "06:00, 07:30, 0",
    })
    void bookedMinutesOnlyCountTimeInsideOpeningHours(String start, String end, long expected) {
        assertThat(OccupancyCalculator.bookedMinutes(at(start), at(end), OPENS, CLOSES)).isEqualTo(expected);
    }

    @Test
    void minutesAreSpreadOverClockHours() {
        Map<Integer, Long> byHour = new TreeMap<>();

        OccupancyCalculator.addMinutesByHour(at("09:30"), at("11:15"), byHour);
        OccupancyCalculator.addMinutesByHour(at("10:00"), at("10:45"), byHour);

        assertThat(byHour).containsExactly(Map.entry(9, 30L), Map.entry(10, 105L), Map.entry(11, 15L));
    }

    @ParameterizedTest(name = "{0}/{1} = {2}%")
    @CsvSource({
            "180, 600, 30.00",
            "1, 3, 33.33",
            "2, 3, 66.67",
            "0, 600, 0.00",
            "5, 0, 0.00",
    })
    void percentHasTwoDecimalsAndHandlesAnEmptyBase(long part, long whole, String expected) {
        assertThat(OccupancyCalculator.percent(part, whole)).isEqualTo(new BigDecimal(expected));
    }
}
