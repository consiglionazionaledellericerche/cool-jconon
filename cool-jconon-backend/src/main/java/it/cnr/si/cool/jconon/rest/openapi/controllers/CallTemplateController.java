/*
 * Copyright (C) 2026  Consiglio Nazionale delle Ricerche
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

package it.cnr.si.cool.jconon.rest.openapi.controllers;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import it.cnr.cool.cmis.service.CMISService;
import it.cnr.cool.security.service.impl.alfresco.CMISUser;
import it.cnr.cool.web.scripts.exception.ClientMessageException;
import it.cnr.si.cool.jconon.rest.openapi.utils.ApiRoutes;
import it.cnr.si.cool.jconon.service.call.CallService;
import it.cnr.si.cool.jconon.service.call.CallTemplateService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import javax.servlet.http.HttpServletRequest;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Modelli di bando: l'elenco lo vede chiunque crei bandi (ciascuno i modelli dei propri gruppi),
 * la gestione è riservata ad amministratori e gruppo CONCORSI.
 */
@RestController
@RequestMapping(ApiRoutes.VERSION_1 + "/call-templates")
@SecurityRequirements({
        @SecurityRequirement(name = "basicAuth"),
        @SecurityRequirement(name = "oidcAuth"),
        @SecurityRequirement(name = "cookieAuth")
})
@Tag(name = "Modelli di bando", description = "Modelli da cui creare un nuovo bando")
public class CallTemplateController {
    private static final Logger LOGGER = LoggerFactory.getLogger(CallTemplateController.class);

    @Autowired
    private CMISService cmisService;
    @Autowired
    private CallService callService;
    @Autowired
    private CallTemplateService callTemplateService;

    @Operation(summary = "Modelli visibili all'utente, eventualmente di una tipologia")
    @GetMapping
    public ResponseEntity<List<Map<String, Object>>> list(HttpServletRequest req, @RequestParam(value = "type", required = false) String type) {
        currentUser(req);
        return ResponseEntity.ok(callTemplateService.list(cmisService.getCurrentCMISSession(req), type));
    }

    @Operation(summary = "Dati del modello con i gruppi che lo vedono")
    @GetMapping("/{id}")
    public ResponseEntity<Map<String, Object>> detail(HttpServletRequest req, @PathVariable String id) {
        checkConcorsi(req);
        return ResponseEntity.ok(callTemplateService.detail(id));
    }

    @Operation(summary = "Sposta tra i modelli il bando con il codice indicato")
    @PostMapping
    public ResponseEntity<Map<String, Object>> fromCall(HttpServletRequest req, @RequestBody TemplateRequest body) {
        checkConcorsi(req);
        if (body.codice == null || body.codice.trim().isEmpty()) {
            throw new ClientMessageException("Indicare il codice del bando da spostare tra i modelli");
        }
        return ResponseEntity.ok(callTemplateService.fromCall(body.codice.trim(), body.title, body.description, body.groups));
    }

    @Operation(summary = "Crea da zero un modello vuoto della tipologia indicata")
    @PostMapping("/new")
    public ResponseEntity<Map<String, Object>> create(HttpServletRequest req, @RequestBody TemplateRequest body) {
        checkConcorsi(req);
        return ResponseEntity.ok(callTemplateService.create(body.type, body.title, body.description, body.groups));
    }

    @Operation(summary = "Aggiorna nome, descrizione e gruppi del modello")
    @PutMapping("/{id}")
    public ResponseEntity<Map<String, Object>> update(HttpServletRequest req, @PathVariable String id, @RequestBody TemplateRequest body) {
        checkConcorsi(req);
        return ResponseEntity.ok(callTemplateService.update(id, body.title, body.description, body.groups));
    }

    @Operation(summary = "Elimina il modello")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(HttpServletRequest req, @PathVariable String id) {
        checkConcorsi(req);
        callTemplateService.delete(id);
        return ResponseEntity.ok().build();
    }

    @ExceptionHandler(ClientMessageException.class)
    public ResponseEntity<Map<String, String>> handleClientMessage(ClientMessageException e) {
        LOGGER.warn("Call template error: {}", e.getMessage());
        return ResponseEntity.badRequest().body(Collections.singletonMap("message", e.getMessage()));
    }

    private CMISUser currentUser(HttpServletRequest req) {
        final CMISUser user = cmisService.getCMISUserFromSession(req);
        if (user == null || user.isGuest()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        return user;
    }

    private void checkConcorsi(HttpServletRequest req) {
        final CMISUser user = currentUser(req);
        if (!user.isAdmin() && !callService.isMemberOfConcorsiGroup(user)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
    }

    public static class TemplateRequest {
        public String codice;
        /** Tipologia del modello creato da zero (id CMIS, es. F:jconon_call_tind:folder). */
        public String type;
        public String title;
        public String description;
        public List<String> groups;
    }
}
