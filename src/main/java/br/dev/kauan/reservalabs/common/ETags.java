package br.dev.kauan.reservalabs.common;

import br.dev.kauan.reservalabs.common.Exceptions.BadRequestException;
import br.dev.kauan.reservalabs.common.Exceptions.PreconditionFailedException;
import java.util.Arrays;

/** ETags fortes a partir da coluna version ("3"), usados em If-Match (PUT) e If-None-Match (GET). */
public final class ETags {

    private ETags() {
    }

    public static String of(long version) {
        return "\"" + version + "\"";
    }

    /** True quando algum valor do If-None-Match corresponde à versão atual (ou é "*"). */
    public static boolean matches(String ifNoneMatch, long version) {
        if (ifNoneMatch == null || ifNoneMatch.isBlank()) {
            return false;
        }
        String current = of(version);
        return Arrays.stream(ifNoneMatch.split(","))
                .map(String::trim)
                .anyMatch(tag -> tag.equals("*") || tag.equals(current) || tag.equals("W/" + current));
    }

    /**
     * Sem If-Match não há checagem (o cliente aceita sobrescrever). Com If-Match, a versão precisa ser a atual,
     * senão a alteração de outra pessoa seria perdida: 412 com a versão atual.
     */
    public static void checkIfMatch(String ifMatch, long currentVersion) {
        if (ifMatch == null || ifMatch.isBlank() || ifMatch.trim().equals("*")) {
            return;
        }
        String tag = ifMatch.trim();
        if (tag.startsWith("W/")) {
            tag = tag.substring(2);
        }
        tag = tag.replace("\"", "");
        long expected;
        try {
            expected = Long.parseLong(tag);
        } catch (NumberFormatException ex) {
            throw new BadRequestException("If-Match must be the ETag returned by GET, e.g. \"3\".");
        }
        if (expected != currentVersion) {
            throw new PreconditionFailedException(
                    "The resource was changed by someone else (current version %d). Reload it and try again."
                            .formatted(currentVersion), currentVersion);
        }
    }
}
