package br.dev.kauan.reservalabs.reservation;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * Métricas de negócio no Micrometer, expostas em /actuator/metrics e /actuator/prometheus:
 * reservas criadas (avulsas ou em série), conflitos de horário, cancelamentos e remarcações.
 */
@Component
public class BookingMetrics {

    private final MeterRegistry registry;

    public BookingMetrics(ObjectProvider<MeterRegistry> registry) {
        this.registry = registry.getIfAvailable(SimpleMeterRegistry::new);
    }

    public MeterRegistry registry() {
        return registry;
    }

    void created(String kind, int count) {
        Counter.builder("reservations.created")
                .description("Reservations created")
                .tag("kind", kind)
                .register(registry)
                .increment(count);
    }

    void conflict(String operation) {
        Counter.builder("reservations.conflicts")
                .description("Requests refused because the slot was already booked")
                .tag("operation", operation)
                .register(registry)
                .increment();
    }

    void cancelled(int count) {
        Counter.builder("reservations.cancelled").description("Reservations cancelled").register(registry).increment(count);
    }

    void rescheduled() {
        Counter.builder("reservations.rescheduled").description("Reservations rescheduled").register(registry).increment();
    }
}
