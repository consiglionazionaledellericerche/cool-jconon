package it.cnr.si.cool.jconon.rest.openapi.utils;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

import javax.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Indirizzo del frontend da usare nei link delle mail, ricavato dalla richiesta (Origin, o Referer) con le
 * precauzioni necessarie perché una richiesta non possa far inviare mail del CNR con link a siti esterni:
 * <ul>
 *     <li>con frontend.urls configurato vale solo uno di quegli indirizzi;</li>
 *     <li>senza configurazione l'origine vale solo se è schema://host[:porta] (niente percorso, credenziali o
 *     parametri) ed è sullo stesso dominio del backend (es. *.cnr.it), oppure se entrambi sono locali.</li>
 * </ul>
 * Origin e Referer li imposta il browser e il codice di una pagina non li può cambiare.
 */
@Component
public class FrontendUrlResolver {

    private static final List<String> LOCAL = Arrays.asList("localhost", "127.0.0.1", "::1", "[::1]");

    @Value("${frontend.urls:}")
    private String frontendUrls;

    /** Frontend da cui arriva la richiesta, se verificato; altrimenti il primo configurato, altrimenti il backend. */
    public String resolve(HttpServletRequest req) {
        return verified(req).orElseGet(() -> configured().stream().findFirst().orElseGet(() -> backendUrl(req)));
    }

    /**
     * Frontend da cui arriva la richiesta solo se verificato (configurato in frontend.urls o sullo stesso dominio
     * del backend); se frontend.urls è configurato e l'origine non è tra quelli, il primo dell'elenco.
     * Vuoto se nessun indirizzo è affidabile: i link nelle mail vanno omessi.
     */
    public Optional<String> verified(HttpServletRequest req) {
        if (req == null) {
            return configured().stream().findFirst();
        }
        final Optional<String> origin = origin(req);
        final List<String> allowed = configured();
        if (!allowed.isEmpty()) {
            return Optional.of(origin
                    .flatMap(o -> allowed.stream().filter(url -> url.equals(o) || url.startsWith(o + "/")).findFirst())
                    .orElse(allowed.get(0)));
        }
        return origin.filter(o -> sameDomain(host(o), host(backendUrl(req))));
    }

    /** Primo indirizzo configurato in frontend.urls (per gli invii senza richiesta, es. dallo scheduler). */
    public Optional<String> configuredUrl() {
        return configured().stream().findFirst();
    }

    private List<String> configured() {
        return Arrays.stream(Optional.ofNullable(frontendUrls).orElse("").split(","))
                .map(String::trim)
                .filter(url -> !url.isEmpty())
                .map(url -> url.replaceAll("/+$", ""))
                .collect(Collectors.toList());
    }

    /** Origine della richiesta (Origin o, in mancanza, Referer) ridotta a schema://host[:porta]. */
    private static Optional<String> origin(HttpServletRequest req) {
        return Optional.ofNullable(req.getHeader(HttpHeaders.ORIGIN))
                .filter(o -> !o.isEmpty() && !"null".equals(o))
                .map(Optional::of)
                .orElseGet(() -> Optional.ofNullable(req.getHeader(HttpHeaders.REFERER)))
                .map(String::trim)
                .map(url -> url.replaceAll("^(https?://[^/?#]+).*$", "$1"))
                .filter(url -> url.matches("^https?://[A-Za-z0-9.\\-]+(:\\d{1,5})?$|^https?://\\[::1\\](:\\d{1,5})?$"));
    }

    public static String backendUrl(HttpServletRequest req) {
        return req.getScheme() + "://" +
                Optional.ofNullable(req.getHeader("Host")).orElseGet(() -> req.getServerName() + ":"
                        + req.getServerPort()) + req.getContextPath();
    }

    private static String host(String url) {
        try {
            return Optional.ofNullable(URI.create(url).getHost()).orElse("").toLowerCase(Locale.ROOT);
        } catch (IllegalArgumentException e) {
            return "";
        }
    }

    /** Stesso dominio (ultimi due livelli, es. cnr.it) oppure entrambi locali. */
    private static boolean sameDomain(String a, String b) {
        if (a.isEmpty() || b.isEmpty()) {
            return false;
        }
        if (LOCAL.contains(a)) {
            return LOCAL.contains(b);
        }
        return domain(a).equals(domain(b));
    }

    private static String domain(String host) {
        final String[] parts = host.split("\\.");
        return parts.length <= 2 ? host : parts[parts.length - 2] + "." + parts[parts.length - 1];
    }
}
