/*
 *    Copyright (C) 2019  Consiglio Nazionale delle Ricerche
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

package it.cnr.si.cool.jconon.service.application;

import it.cnr.cool.cmis.service.CMISService;
import it.cnr.cool.security.service.UserService;
import it.cnr.cool.security.service.impl.alfresco.CMISUser;
import it.cnr.cool.web.scripts.exception.ClientMessageException;
import it.cnr.si.cool.jconon.service.TypeService;
import it.cnr.si.cool.jconon.service.call.CallService;
import org.apache.chemistry.opencmis.client.api.CmisObject;
import org.apache.chemistry.opencmis.client.api.Folder;
import org.apache.chemistry.opencmis.client.api.FolderType;
import org.apache.chemistry.opencmis.client.api.ObjectId;
import org.apache.chemistry.opencmis.client.api.Session;
import org.apache.chemistry.opencmis.commons.PropertyIds;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** Salvataggio della domanda: chi può scrivere, quando e quali campi. */
public class ApplicationSaveTest {
    private static final String ID = "domanda";
    private static final String ESCLUSIONE = "jconon_application:esclusione_rinuncia";
    private static final String TITOLI = "jconon_application:punteggio_titoli";
    private static final String ASPECT_PUNTEGGI = "P:jconon_application:aspect_punteggi";

    private final Session session = mock(Session.class);
    private final Folder application = mock(Folder.class);
    private final Folder call = mock(Folder.class);
    private final CallService callService = mock(CallService.class);
    private ApplicationService service;

    @BeforeEach
    public void setUp() {
        final UserService userService = mock(UserService.class);
        when(userService.loadUserForConfirm(anyString())).thenAnswer(invocation -> user(invocation.getArgument(0)));
        final CMISService cmisService = mock(CMISService.class);
        when(cmisService.createAdminSession()).thenReturn(session);

        final FolderType applicationType = type("F:jconon_application:folder");
        final FolderType callType = type("F:jconon_call_tind:folder");
        when(application.getType()).thenReturn(applicationType);
        when(application.getFolderParent()).thenReturn(call);
        when(application.getId()).thenReturn(ID);
        when(application.getParentId()).thenReturn("bando");
        when(application.updateProperties(any(), anyBoolean())).thenReturn(application);
        when(call.getType()).thenReturn(callType);
        when(session.getObject(ID)).thenReturn(application);
        when(session.getObject("bando")).thenReturn(call);
        when(session.getObject(any(ObjectId.class))).thenReturn(application);
        property("jconon_application:user", "candidato");
        property(PropertyIds.SECONDARY_OBJECT_TYPE_IDS, Collections.singletonList("P:jconon_application:aspect_laurea"));
        when(call.getPropertyValue("jconon_call:elenco_aspects"))
                .thenReturn(Collections.singletonList("P:ente:aspect_dichiarazione"));

        service = spy(new ApplicationService());
        doNothing().when(service).validateAllegatiLinked(any(), any(), any(), any());
        ReflectionTestUtils.setField(service, "userService", userService);
        ReflectionTestUtils.setField(service, "cmisService", cmisService);
        ReflectionTestUtils.setField(service, "callService", callService);
        ReflectionTestUtils.setField(service, "typeService", mock(TypeService.class));
    }

    @Test
    public void sentApplicationCannotBeChangedByTheCandidate() {
        property("jconon_application:stato_domanda", "C");
        property(ESCLUSIONE, "E");
        final ClientMessageException e = assertThrows(ClientMessageException.class,
                () -> save("candidato", values(ESCLUSIONE, null)));
        assertEquals("message.error.domanda.inviata.accesso", e.getMessage());
        verify(application, never()).updateProperties(any(), anyBoolean());
    }

    @Test
    public void stateIsReloadedBeforeTheCheck() {
        property("jconon_application:stato_domanda", "P");
        doAnswer(invocation -> {
            property("jconon_application:stato_domanda", "C");
            return null;
        }).when(application).refresh();
        assertThrows(ClientMessageException.class, () -> save("candidato", values()));
        verify(application, never()).updateProperties(any(), anyBoolean());
    }

    @Test
    public void draftIgnoresReservedFields() {
        property("jconon_application:stato_domanda", "P");
        final Map<String, Object> request = values(
                "jconon_application:cognome", "Rossi",
                TITOLI, 30, "jconon_application:punteggio_colloquio", 30, "jconon_application:fl_punteggio_titoli", true,
                "jconon_application:graduatoria", 1, "jconon_application:esito_call", "V",
                "jconon_application:totale_punteggio", 60, ESCLUSIONE, null,
                "jconon_application:fl_ritiro", false, "jconon_application:user", "altro",
                "jconon_application:stato_domanda", "C", "jconon_application:data_domanda", new GregorianCalendar(),
                "jconon_protocollo:numero", "1", "cm:owner", "candidato",
                "jconon_application:punteggio_laurea", "110");
        request.put(PropertyIds.SECONDARY_OBJECT_TYPE_IDS, new ArrayList<>(Arrays.asList(
                "P:jconon_application:aspect_laurea", "P:jconon_agid:aspect_dichiarazione_3", "P:ente:aspect_dichiarazione",
                ASPECT_PUNTEGGI, "P:jconon_application:aspect_pagopa", "P:jconon_protocollo:common", "P:cm:ownable")));
        final Map<String, ?> saved = save("candidato", request);

        assertEquals("Rossi", saved.get("jconon_application:cognome"));
        assertEquals("110", saved.get("jconon_application:punteggio_laurea"));
        assertEquals(new HashSet<>(Arrays.asList("jconon_application:cognome", "jconon_application:punteggio_laurea",
                "jconon_application:dummy", PropertyIds.OBJECT_ID, PropertyIds.OBJECT_TYPE_ID,
                PropertyIds.SECONDARY_OBJECT_TYPE_IDS)), saved.keySet());
        assertEquals(Arrays.asList("P:jconon_application:aspect_laurea", "P:jconon_agid:aspect_dichiarazione_3",
                "P:ente:aspect_dichiarazione"), saved.get(PropertyIds.SECONDARY_OBJECT_TYPE_IDS));
    }

    @Test
    public void firstSaveMovesTheApplicationToDraft() {
        property("jconon_application:stato_domanda", "I");
        assertEquals("P", save("candidato", values()).get("jconon_application:stato_domanda"));
    }

    @Test
    public void readingAnApplicationIsNotEnoughToChangeIt() {
        property("jconon_application:stato_domanda", "P");
        when(callService.isMemberOfRDPGroup(any(), any())).thenReturn(true);
        assertThrows(ClientMessageException.class, () -> save("commissario", values()));
        verify(application, never()).updateProperties(any(), anyBoolean());
    }

    @Test
    public void adminCanStillCorrectASentApplication() {
        property("jconon_application:stato_domanda", "C");
        assertEquals(30, save("admin", values(TITOLI, 30)).get(TITOLI));
    }

    @Test
    public void onlyTheOfficeManagesExclusions() {
        assertFalse(service.canManageApplication(user("candidato"), application));
        assertTrue(service.canManageApplication(user("admin"), application));
        when(callService.isMemberOfRDPGroup(any(), eq(call))).thenReturn(true);
        assertTrue(service.canManageApplication(user("rdp"), application));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private Map<String, ?> save(String user, Map<String, Object> properties) {
        properties.put(PropertyIds.OBJECT_ID, ID);
        service.save(session, "", Locale.ITALIAN, user, properties, new HashMap<>());
        final ArgumentCaptor<Map> captor = ArgumentCaptor.forClass(Map.class);
        verify(application).updateProperties(captor.capture(), eq(true));
        return captor.getValue();
    }

    private void property(String name, Object value) {
        when(application.getPropertyValue(name)).thenReturn(value);
    }

    private static Map<String, Object> values(Object... pairs) {
        final Map<String, Object> result = new HashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            result.put((String) pairs[i], pairs[i + 1]);
        }
        return result;
    }

    private static FolderType type(String id) {
        final FolderType type = mock(FolderType.class);
        when(type.getId()).thenReturn(id);
        return type;
    }

    private static CMISUser user(String id) {
        final CMISUser user = mock(CMISUser.class);
        when(user.getId()).thenReturn(id);
        when(user.isAdmin()).thenReturn("admin".equals(id));
        return user;
    }
}
