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

package it.cnr.si.cool.jconon.rest.openapi.controllers;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import it.cnr.cool.cmis.service.CMISService;
import it.cnr.cool.security.service.impl.alfresco.CMISUser;
import it.cnr.si.cool.jconon.repository.CacheRepository;
import it.cnr.si.cool.jconon.rest.openapi.utils.ApiRoutes;
import org.apache.chemistry.opencmis.client.api.CmisObject;
import org.apache.chemistry.opencmis.client.api.Folder;
import org.apache.chemistry.opencmis.client.api.Session;
import org.apache.chemistry.opencmis.commons.enums.Action;
import org.apache.chemistry.opencmis.commons.exceptions.CmisObjectNotFoundException;
import org.apache.chemistry.opencmis.commons.exceptions.CmisPermissionDeniedException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import it.cnr.si.cool.jconon.cmis.model.JCONONFolderType;
import it.cnr.si.cool.jconon.cmis.model.JCONONPropertyIds;
import it.cnr.si.cool.jconon.service.PrintService;
import it.cnr.si.cool.jconon.util.Utility;
import org.apache.chemistry.opencmis.client.api.QueryResult;
import org.apache.chemistry.opencmis.commons.PropertyIds;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;
import javax.servlet.http.HttpServletRequest;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Cartelle di documenti delle pagine Documentazione, Graduatorie, PTA e Modelli (pagine legacy manuali, graduatorie,
 * pta e modelli): {cartella dei concorsi}/documents/{cartella}. I documenti si leggono con /v1/children.
 */
@RestController
@RequestMapping(ApiRoutes.VERSION_1 + "/library")
@SecurityRequirements({
        @SecurityRequirement(name = "basicAuth"),
        @SecurityRequirement(name = "oidcAuth"),
        @SecurityRequirement(name = "cookieAuth")
})
@Tag(name = "Documenti", description = "Cartelle di documenti: documentazione, graduatorie, PTA e modelli")
public class LibraryController {
    /** Cartelle visibili anche senza accesso, come la pagina legacy "manuali". */
    private static final String PUBLIC_FOLDER = "manuali";

    @Autowired
    private CMISService cmisService;
    @Autowired
    private CacheRepository cacheRepository;
    @Autowired
    private PrintService printService;

    @Operation(summary = "Cartella di documenti (es. manuali, graduatorie, pta, Modelli/F_jconon_call_folder)",
            description = "Restituisce id e nome della cartella e se l'utente può caricarvi documenti.")
    @GetMapping("/folder")
    public ResponseEntity<Map<String, Object>> folder(HttpServletRequest req, @RequestParam("folder") String folder) {
        // solo nomi semplici, al massimo due livelli (Modelli/<tipologia>): niente percorsi arbitrari
        if (!folder.matches("[A-Za-z0-9_\\-]{1,80}(/[A-Za-z0-9_\\-]{1,80})?")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "invalid folder");
        }
        if (!PUBLIC_FOLDER.equals(folder)) {
            final CMISUser user = cmisService.getCMISUserFromSession(req);
            if (user == null || user.isGuest()) {
                throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
            }
        }
        final Session session = cmisService.getCurrentCMISSession(req);
        final CmisObject object;
        try {
            object = session.getObjectByPath(cacheRepository.getCompetitionFolder().getPath() + "/documents/" + folder);
        } catch (CmisObjectNotFoundException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        } catch (CmisPermissionDeniedException e) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN);
        }
        if (!(object instanceof Folder)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        final Map<String, Object> result = new HashMap<>();
        result.put("id", object.getId());
        result.put("name", object.getName());
        result.put("canCreate", Optional.ofNullable(object.getAllowableActions())
                .map(actions -> actions.getAllowableActions().contains(Action.CAN_CREATE_DOCUMENT))
                .orElse(false));
        return ResponseEntity.ok(result);
    }

    /* ------------------------------------------------------------------ */
    /* Bandi collegati a un PTA (aspect P:jconon_attachment_pta:aspect)      */
    /* ------------------------------------------------------------------ */

    @Operation(summary = "Bandi collegati a un PTA",
            description = "Bandi con l'aspect del PTA il cui riferimento (jconon_attachment_pta:noderef) è il PTA indicato; " +
                    "si vedono solo i bandi visibili all'utente.")
    // id come parametro e non nel percorso: gli id dei documenti contengono ";1.0" e il firewall di Spring Security
    // rifiuta gli URL con ";" (anche codificato %3B) nel percorso
    @GetMapping("/pta/calls")
    public ResponseEntity<List<Map<String, Object>>> ptaCalls(HttpServletRequest req, @RequestParam("id") String id) {
        final Session session = authenticatedSession(req);
        return ResponseEntity.ok(findPtaCalls(session, id).stream()
                .map(LibraryController::callSummary)
                .collect(Collectors.toList()));
    }

    @Operation(summary = "Estrazione Excel dei bandi collegati a un PTA",
            description = "Stesse colonne dell'estrazione dei bandi.")
    @GetMapping("/pta/calls.xls")
    public ResponseEntity<byte[]> ptaCallsXls(HttpServletRequest req, @RequestParam("id") String id) throws IOException {
        final Session session = authenticatedSession(req);
        final CmisObject pta = session.getObject(id);
        final List<String> ids = findPtaCalls(session, id).stream().map(Folder::getId).collect(Collectors.toList());
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        printService.callsWorkbook(session, ids, Utility.getContextURL(req)).write(out);
        final String codice = Optional.ofNullable(pta.<String>getPropertyValue(JCONONPropertyIds.ATTACHMENT_PTA_CODICE.value()))
                .orElse(pta.getName()).replaceAll("[^A-Za-z0-9_\\-]", "_");
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/vnd.ms-excel"))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename("bandi-pta-" + codice + ".xls").build().toString())
                .body(out.toByteArray());
    }

    private Session authenticatedSession(HttpServletRequest req) {
        final CMISUser user = cmisService.getCMISUserFromSession(req);
        if (user == null || user.isGuest()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
        }
        return cmisService.getCurrentCMISSession(req);
    }

    /** Bandi il cui riferimento al PTA è il nodeRef del documento (come nel legacy, che lo salva in fase di creazione). */
    private List<Folder> findPtaCalls(Session session, String ptaId) {
        final CmisObject pta;
        try {
            pta = session.getObject(ptaId);
        } catch (CmisObjectNotFoundException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        // il riferimento nel bando è l'id CMIS del PTA senza versione (come cmis:versionSeriesId), non "workspace://…"
        final String nodeRef = ManageCallController.noderefId(Optional.ofNullable(pta.<String>getPropertyValue(PropertyIds.VERSION_SERIES_ID))
                .orElse(pta.getId()));
        final String query = "SELECT C.cmis:objectId FROM " + JCONONFolderType.JCONON_CALL.queryName() + " C" +
                " JOIN jconon_attachment_pta:aspect P ON C.cmis:objectId = P.cmis:objectId" +
                // entrambe le forme del riferimento: id CMIS e nodeRef completo
                " WHERE P." + JCONONPropertyIds.CALL_ASPECT_PTA_NODEREF.value() + " IN ('" + nodeRef.replace("'", "\\'") + "'," +
                " 'workspace://SpacesStore/" + nodeRef.replace("'", "\\'") + "')";
        final List<Folder> calls = new ArrayList<>();
        for (QueryResult result : session.query(query, false).getPage(Integer.MAX_VALUE)) {
            final String callId = result.getPropertyValueByQueryName("C.cmis:objectId");
            try {
                final CmisObject call = session.getObject(callId);
                if (call instanceof Folder) {
                    calls.add((Folder) call);
                }
            } catch (CmisObjectNotFoundException | CmisPermissionDeniedException e) {
                // bando non più visibile all'utente
            }
        }
        calls.sort(Comparator.comparing((Folder call) -> Optional.ofNullable(call.<Calendar>getPropertyValue(
                JCONONPropertyIds.CALL_DATA_INIZIO_INVIO_DOMANDE.value())).map(Calendar::getTimeInMillis).orElse(0L)).reversed());
        return calls;
    }

    private static Map<String, Object> callSummary(Folder call) {
        final Map<String, Object> result = new HashMap<>();
        result.put("objectId", call.getId());
        result.put("objectTypeId", call.getType().getId());
        result.put("codice", call.getPropertyValue(JCONONPropertyIds.CALL_CODICE.value()));
        result.put("descrizione", call.getPropertyValue(JCONONPropertyIds.CALL_DESCRIZIONE.value()));
        result.put("numeroPosti", call.getPropertyValue(JCONONPropertyIds.CALL_NUMERO_POSTI.value()));
        result.put("sede", call.getPropertyValue(JCONONPropertyIds.CALL_SEDE.value()));
        result.put("pubblicato", call.getPropertyValue(JCONONPropertyIds.CALL_PUBBLICATO.value()));
        result.put("dataInizio", Optional.ofNullable(call.<Calendar>getPropertyValue(JCONONPropertyIds.CALL_DATA_INIZIO_INVIO_DOMANDE.value()))
                .map(Calendar::getTime).orElse(null));
        result.put("dataFine", Optional.ofNullable(call.<Calendar>getPropertyValue(JCONONPropertyIds.CALL_DATA_FINE_INVIO_DOMANDE.value()))
                .map(Calendar::getTime).orElse(null));
        return result;
    }
}
