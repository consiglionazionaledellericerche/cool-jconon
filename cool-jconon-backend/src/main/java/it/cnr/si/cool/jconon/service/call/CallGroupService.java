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

package it.cnr.si.cool.jconon.service.call;

import com.fasterxml.jackson.databind.JsonNode;
import it.cnr.cool.cmis.service.CMISService;
import it.cnr.cool.web.scripts.exception.ClientMessageException;
import it.cnr.cool.security.service.UserService;
import it.cnr.si.cool.jconon.cmis.model.JCONONPropertyIds;
import it.cnr.si.cool.jconon.repository.CommonRepository;
import it.cnr.si.cool.jconon.rest.openapi.utils.AlfrescoWebScriptClient;
import org.apache.chemistry.opencmis.client.api.Folder;
import org.apache.chemistry.opencmis.client.bindings.spi.BindingSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

/**
 * Gruppi del bando (commissione, RdP): nome del gruppo, membri, rimozione di un utente e pulizia delle cache
 * delle sue abilitazioni.
 */
@Service
public class CallGroupService {
    private static final Logger LOGGER = LoggerFactory.getLogger(CallGroupService.class);
    public static final String GROUP_PREFIX = "GROUP_";

    @Autowired
    private CMISService cmisService;
    @Autowired
    private UserService userService;
    @Autowired
    private AlfrescoWebScriptClient webScriptClient;
    @Autowired
    private CommonRepository commonRepository;

    /** Nome completo (con GROUP_) del gruppo del bando indicato dalla proprietà (commissione o RdP). */
    public String groupName(Folder call, JCONONPropertyIds property) {
        final String name = Optional.ofNullable(call.<String>getPropertyValue(property.value()))
                .filter(s -> !s.isEmpty())
                .orElseThrow(() -> new ClientMessageException("message.call.group.missing"));
        return name.startsWith(GROUP_PREFIX) ? name : GROUP_PREFIX.concat(name);
    }

    /** Utenti del gruppo (i sottogruppi sono esclusi). */
    public List<String> userMembers(BindingSession bindingSession, String groupName) {
        try {
            return userService.findMembers(groupName, bindingSession).stream()
                    .filter(Objects::nonNull)
                    .filter(member -> !member.startsWith(GROUP_PREFIX))
                    .distinct()
                    .collect(Collectors.toList());
        } catch (Exception e) {
            LOGGER.warn("Unable to read members of {}", groupName, e);
            return Collections.emptyList();
        }
    }

    /**
     * Toglie l'utente (o il gruppo) dal gruppo: il webscript richiede il nodeRef del gruppo padre, ricavato dalla
     * ricerca per nome.
     */
    public void removeFromGroup(BindingSession bindingSession, String groupName, String authority) {
        final JsonNode groups = webScriptClient.get(bindingSession, "cnr/groups/autocomplete-group",
                Collections.singletonMap("filter", Collections.singletonList(groupName)));
        final String parentNodeRef = StreamSupport.stream(groups.path("groups").spliterator(), false)
                .filter(group -> groupName.equals(group.path("authorityName").asText()))
                .map(group -> group.path("nodeRef").asText(null))
                .filter(Objects::nonNull)
                .findFirst()
                .orElseThrow(() -> new ClientMessageException("message.call.group.missing"));
        final Map<String, List<String>> params = new HashMap<>();
        params.put("parentNodeRef", Collections.singletonList(parentNodeRef));
        params.put("childFullName", Collections.singletonList(authority));
        webScriptClient.delete(bindingSession, "cnr/groups/children", params);
        evictUserCache(authority);
    }

    /**
     * Disabilita la commissione del bando: toglie tutti gli utenti dal gruppo della commissione (i componenti restano
     * sul bando, si possono riabilitare). Usata dopo la pubblicazione del provvedimento di graduatoria, con la
     * sessione amministrativa.
     *
     * @return gli utenti disabilitati
     */
    public List<String> disableCommission(Folder call) {
        final String group;
        try {
            group = groupName(call, JCONONPropertyIds.CALL_COMMISSIONE);
        } catch (ClientMessageException e) {
            // bando senza gruppo della commissione: niente da disabilitare
            return Collections.emptyList();
        }
        final BindingSession bindingSession = cmisService.getAdminSession();
        final List<String> members = userMembers(bindingSession, group);
        members.forEach(member -> {
            try {
                removeFromGroup(bindingSession, group, member);
            } catch (RuntimeException e) {
                LOGGER.error("Unable to remove {} from commission group {} of call {}", member, group, call.getId(), e);
            }
        });
        LOGGER.info("Commission of call {} disabled after the classification: {}", call.getId(), members);
        return members;
    }

    /** Le abilitazioni dell'utente cambiano: si svuotano le sue cache (come DELETE /rest/common). */
    public void evictUserCache(String userName) {
        if (userName == null || userName.startsWith(GROUP_PREFIX)) {
            return;
        }
        commonRepository.evictEnableTypeCalls(userName);
        commonRepository.evictManagersCall(userName);
        commonRepository.evictManagersCalls(userName);
        commonRepository.evictCommissionCalls(userName);
        commonRepository.evictGroupsCache(userName);
    }
}
