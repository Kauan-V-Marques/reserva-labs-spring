package br.dev.kauan.reservalabs.reservation;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.info.Info;
import org.springframework.boot.actuate.info.InfoContributor;
import org.springframework.stereotype.Component;

/** Publica as regras de reserva em /actuator/info, para quem opera a API saber os limites em vigor. */
@Component
public class BookingRulesInfoContributor implements InfoContributor {

    private final String timeZone;

    public BookingRulesInfoContributor(@Value("${app.time-zone}") String timeZone) {
        this.timeZone = timeZone;
    }

    @Override
    public void contribute(Info.Builder builder) {
        Map<String, Object> rules = new LinkedHashMap<>();
        rules.put("timeZone", timeZone);
        rules.put("slotMinutes", ReservationRules.SLOT_MINUTES);
        rules.put("minDurationMinutes", ReservationRules.MIN_DURATION.toMinutes());
        rules.put("maxDurationMinutes", ReservationRules.MAX_DURATION.toMinutes());
        rules.put("maxDaysAhead", ReservationRules.MAX_DAYS_AHEAD);
        rules.put("maxSeriesWeeks", ReservationRules.MAX_SERIES_WEEKS);
        builder.withDetail("bookingRules", rules);
    }
}
