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
}
