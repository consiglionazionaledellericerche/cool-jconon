/*
 * Copyright (C) 2019  Consiglio Nazionale delle Ricerche
 *
 *     This program is free software: you can redistribute it and/or modify
 *     it under the terms of the GNU Affero General Public License as
 *     published by the Free Software Foundation, either version 3 of the
 *     License, or (at your option) any later version.
 *
 *     This program is distributed in the hope that it will be useful,
 *     but WITHOUT ANY WARRANTY; without even the implied warranty of
 *     MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *     GNU Affero General Public License for more details.
 *
 *     You should have received a copy of the GNU Affero General Public License
 *     along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package it.cnr.si.cool.jconon.spid.rest;

import it.cnr.si.cool.jconon.spid.config.AuthenticationException;
import it.cnr.si.cool.jconon.spid.config.IdpConfiguration;
import it.cnr.si.cool.jconon.spid.model.IdpEntry;
import it.cnr.si.cool.jconon.spid.service.SPIDIntegrationService;
import org.opensaml.common.SAMLException;
import org.opensaml.xml.util.Base64;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.ui.ModelMap;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.ModelAndView;

import javax.servlet.http.Cookie;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Optional;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/spid")
public class SPID {
    public static final String RELAY_STATE = "relayState";
    private static final Logger LOGGER = LoggerFactory.getLogger(SPID.class);
    public static final String REDIRECT = "redirect=";
    @Autowired
    private IdpConfiguration idpConfiguration;
    @Autowired
    private SPIDIntegrationService spidIntegrationService;

    @Value("${cookie.secure}")
    private Boolean cookieSecure;

    /** Con spid.enable=false il modulo è spento anche negli endpoint, non solo nella pagina di accesso. */
    private void checkEnabled() {
        if (!spidIntegrationService.isEnabled()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
    }

    @GetMapping("/list")
    public ResponseEntity list() throws IOException {
        checkEnabled();
        LOGGER.debug("Lista degli IDP SPID");
        return ResponseEntity.ok(spidIntegrationService.getListIdp());
    }

    @GetMapping("/idp")
    public ModelAndView idp(ModelMap model, HttpServletRequest req, @RequestParam("key") final String key) throws IOException {
        checkEnabled();
        final IdpEntry idpEntry = spidIntegrationService.findIdp(key)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "IdP key not found :" + Optional.ofNullable(key)));
        model.addAttribute("SAMLRequest", spidIntegrationService.encodeAndPrintAuthnRequest(
                spidIntegrationService.buildAuthenticationRequest(idpEntry.getEntityId(), Optional.empty(), Optional.empty())
        ));
        final String redirect = req.getParameterMap().entrySet()
                .stream()
                .filter(stringEntry -> stringEntry.getKey().equalsIgnoreCase(RELAY_STATE))
                .map(stringEntry -> {
                    return Arrays.asList(stringEntry.getValue())
                            .stream()
                            .filter(s -> s.contains(REDIRECT))
                            .findFirst()
                            .map(s -> s.replace(REDIRECT, ""))
                            .orElse("");

                }).findAny().orElse("");

        final String relayState = "/"
                .concat(redirect)
                .concat(
                        req.getParameterMap().entrySet()
                                .stream()
                                .filter(stringEntry -> !stringEntry.getKey().equalsIgnoreCase("key"))
                                .filter(stringEntry -> !stringEntry.getKey().equalsIgnoreCase("d"))
                                .filter(stringEntry -> !stringEntry.getKey().equalsIgnoreCase(RELAY_STATE))
                                .map(stringEntry -> {
                                    return stringEntry.getKey()
                                            .concat("=")
                                            .concat(Arrays.asList(stringEntry.getValue()).stream().findFirst().orElse(""));
                                }).collect(Collectors.joining("&", "?", ""))
                );

        // nuovo frontend (selezioni-online): dopo l'accesso si torna al frontend indicato, se ammesso (frontend.urls)
        final Optional<String> frontend = Optional.ofNullable(req.getParameter(FRONTEND))
                .map(String::trim)
                .filter(this::isAllowedFrontend);
        model.addAttribute("RelayState", Base64.encodeBytes(
                frontend.map(url -> FRONTEND_RELAY.concat(url))
                        .orElse(Optional.ofNullable(relayState).orElse("/"))
                        .getBytes(StandardCharsets.UTF_8), Base64.DONT_BREAK_LINES));
        model.remove(FRONTEND);
        model.addAttribute("SigAlg", idpConfiguration.getSpidProperties().getSignature());
        model.addAttribute("Signature", spidIntegrationService.signQueryString(model.entrySet()
                .stream()
                .map(stringObjectEntry -> {
                    try {
                        return stringObjectEntry.getKey() + "=" + URLEncoder.encode((String) stringObjectEntry.getValue(), "UTF-8");
                    } catch (UnsupportedEncodingException e) {
                        return "";
                    }
                })
                .collect(Collectors.joining("&"))));
        return new ModelAndView("redirect:".concat(idpEntry.getRedirectURL()), model);
    }

    @PostMapping("/send-response")
    public ModelAndView idpResponse(ModelMap model,
                                    HttpServletResponse res,
                                    HttpServletRequest req,
                                    @RequestParam("RelayState") final String relayState,
                                    @RequestParam("SAMLResponse") final String samlResponse) throws URISyntaxException {
        checkEnabled();
        final Optional<String> frontend = Optional.ofNullable(relayState)
                .filter(s -> !s.isEmpty())
                .map(s -> new String(Base64.decode(s), StandardCharsets.UTF_8))
                .filter(s -> s.startsWith(FRONTEND_RELAY))
                .map(s -> s.substring(FRONTEND_RELAY.length()))
                .filter(this::isAllowedFrontend);
        try {
            final String ticket = spidIntegrationService.idpResponse(samlResponse);
            LOGGER.info("SPID login completed");
            res.addCookie(getCookie(ticket, req.isSecure()));
            if (frontend.isPresent()) {
                // il ticket va al frontend nel frammento dell'indirizzo (non arriva ai server), come l'accesso SSO
                return new ModelAndView("redirect:".concat(frontendCallback(frontend.get()))
                        .concat("#ticket=").concat(URLEncoder.encode(ticket, "UTF-8")));
            }
            return new ModelAndView("redirect:".concat(
                    Optional.ofNullable(relayState)
                            .filter(s -> !s.isEmpty())
                            .map(s -> Base64.decode(s))
                            .map(bytes -> new String(bytes, StandardCharsets.UTF_8))
                            .map(SPID::localPath)
                            .orElse("/")
            ));
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        } catch (AuthenticationException e) {
            LOGGER.warn("AuthenticationException: {}", e.getMessage());
            if (frontend.isPresent()) {
                return new ModelAndView("redirect:".concat(frontendCallback(frontend.get())).concat("#error=")
                        .concat(encode(e.getMessage())));
            }
            model.addAttribute("failureMessage", e.getMessage());
            return new ModelAndView("redirect:/login", model);
        } catch (SAMLException e) {
            LOGGER.error("ERROR idpResponse", e);
            if (frontend.isPresent()) {
                return new ModelAndView("redirect:".concat(frontendCallback(frontend.get())).concat("#error=")
                        .concat(encode(e.getMessage())));
            }
            model.addAttribute("failureMessage", e.getMessage());
            return new ModelAndView("redirect:/spid-error", model);
        }
    }

    private static final String FRONTEND = "frontend";
    private static final String FRONTEND_RELAY = "frontend:";

    /** Indirizzi del nuovo frontend ammessi per il ritorno dopo l'accesso SPID (separati da virgola). */
    @Value("${frontend.urls:}")
    private String frontendUrls;

    private boolean isAllowedFrontend(String url) {
        final String candidate = url.replaceAll("/+$", "");
        return !candidate.isEmpty() && Arrays.stream(Optional.ofNullable(frontendUrls).orElse("").split(","))
                .map(String::trim)
                .map(allowed -> allowed.replaceAll("/+$", ""))
                .anyMatch(allowed -> !allowed.isEmpty() && allowed.equalsIgnoreCase(candidate));
    }

    /**
     * Il RelayState arriva da fuori: si torna solo a un percorso di questa applicazione, mai a un altro sito
     * (indirizzo assoluto, //sito, /\\sito o caratteri di controllo che il browser ignora).
     */
    static String localPath(String url) {
        if (!url.startsWith("/") || url.chars().anyMatch(Character::isISOControl)) {
            return "/";
        }
        return "/".concat(url.replaceAll("^[/\\\\]+", ""));
    }

    private static String frontendCallback(String frontend) {
        return frontend.replaceAll("/+$", "").concat("/auth/spid");
    }

    private static String encode(String value) {
        try {
            return URLEncoder.encode(Optional.ofNullable(value).orElse(""), "UTF-8");
        } catch (UnsupportedEncodingException e) {
            return "";
        }
    }

    private Cookie getCookie(String ticket, boolean secure) {
        int maxAge = ticket == null ? 0 : 3600;
        Cookie cookie = new Cookie("ticket", ticket);
        cookie.setPath("/");
        cookie.setMaxAge(maxAge);
        cookie.setSecure(secure && cookieSecure);
        cookie.setHttpOnly(true);
        return cookie;
    }
}
