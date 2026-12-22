package br.dev.kauan.reservalabs.common;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** Exceções de negócio traduzidas para Problem Details em {@link ApiExceptionHandler}. */
public final class Exceptions {

    private Exceptions() {
    }

    /**
     * Base das exceções da API. As {@code properties} viram campos extras do Problem Details
     * (por exemplo, a lista de datas em conflito de uma série de reservas).
     */
    public abstract static class ApiException extends RuntimeException {

        private final Map<String, Object> properties;

        protected ApiException(String message, Map<String, Object> properties) {
            super(message);
            this.properties = Collections.unmodifiableMap(new LinkedHashMap<>(properties));
        }

        public Map<String, Object> getProperties() {
            return properties;
        }
    }

    /** Parâmetro de consulta inválido que a Bean Validation não cobre, como um campo de ordenação desconhecido (400). */
    public static class BadRequestException extends ApiException {
        public BadRequestException(String message) {
            super(message, Map.of());
        }
    }

    /** Recurso inexistente (404). */
    public static class NotFoundException extends ApiException {
        public NotFoundException(String message) {
            super(message, Map.of());
        }
    }

    /** Conflito com o estado atual, como horário já reservado (409). */
    public static class ConflictException extends ApiException {
        public ConflictException(String message) {
            this(message, Map.of());
        }

        public ConflictException(String message, Map<String, Object> properties) {
            super(message, properties);
        }
    }

    /** Pedido bem formado, mas que viola uma regra de negócio (422). */
    public static class BusinessRuleException extends ApiException {
        public BusinessRuleException(String message) {
            this(message, Map.of());
        }

        public BusinessRuleException(String message, Map<String, Object> properties) {
            super(message, properties);
        }
    }

    /** A versão enviada em If-Match não é mais a atual (412). */
    public static class PreconditionFailedException extends ApiException {
        public PreconditionFailedException(String message, long currentVersion) {
            super(message, Map.of("currentVersion", currentVersion));
        }
    }

    /** Usuário sem permissão para a operação (403). */
    public static class ForbiddenException extends ApiException {
        public ForbiddenException(String message) {
            super(message, Map.of());
        }
    }
}
