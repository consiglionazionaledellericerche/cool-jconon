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
import it.cnr.cool.security.service.impl.alfresco.CMISGroup;
import it.cnr.cool.security.service.impl.alfresco.CMISUser;
import it.cnr.cool.web.scripts.exception.ClientMessageException;
import it.cnr.si.cool.jconon.service.call.CallService;
import org.apache.chemistry.opencmis.client.api.Folder;
import org.apache.chemistry.opencmis.client.api.ObjectType;
import org.apache.chemistry.opencmis.client.api.Property;
import org.apache.chemistry.opencmis.client.api.Session;
import org.apache.chemistry.opencmis.commons.PropertyIds;
import org.apache.poi.hssf.usermodel.HSSFSheet;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * Punteggi: chi gestisce un bando può scriverli solo sulle domande di quel bando e dei suoi bandi figli.
 * Struttura: radice / padre / figlio / domandaFiglio e radice / altro / domandaAltro.
 */
public class ApplicationScoresTest {
    private static final String NON_APPARTIENE = "Non è possibile aggiornare i punteggi, la domanda non appartiene al bando!";

    private final Session session = mock(Session.class);
    private final Session adminSession = mock(Session.class);
    private final CallService callService = new CallService();
    private final ApplicationService service = new ApplicationService();
    private Folder domandaFiglio;
    private Folder domandaAltro;

    @BeforeEach
    public void setUp() {
        folder("radice", null);
        folder("padre", "radice");
        folder("figlio", "padre");
        folder("altro", "radice");
        domandaFiglio = folder("domandaFiglio", "figlio");
        domandaAltro = folder("domandaAltro", "altro");
        final ObjectType type = mock(ObjectType.class);
        when(type.getPropertyDefinitions()).thenReturn(Collections.emptyMap());
        when(session.getTypeDefinition(anyString())).thenReturn(type);

        final CMISService cmisService = mock(CMISService.class);
        when(cmisService.createAdminSession()).thenReturn(adminSession);
        final UserService userService = mock(UserService.class);
        when(userService.loadUserForConfirm(anyString())).thenAnswer(invocation -> user(invocation.getArgument(0)));
        ReflectionTestUtils.setField(callService, "cmisService", cmisService);
        ReflectionTestUtils.setField(service, "cmisService", cmisService);
        ReflectionTestUtils.setField(service, "userService", userService);
        ReflectionTestUtils.setField(service, "callService", callService);
    }

    @Test
    public void applicationOfTheCall() {
        assertEquals(1, save("figlio", "figlio", "domandaFiglio"));
        verify(domandaFiglio).updateProperties(anyMap());
    }

    @Test
    public void parentCallManagesTheApplicationsOfItsChildren() {
        assertEquals(1, save("padre", "padre", "domandaFiglio"));
        verify(domandaFiglio).updateProperties(anyMap());
    }

    @Test
    public void applicationOfAnotherCallIsRefused() {
        assertEquals(NON_APPARTIENE, assertThrows(ClientMessageException.class,
                () -> save("figlio", "figlio", "domandaAltro")).getMessage());
        verify(domandaAltro, never()).updateProperties(anyMap());
    }

    @Test
    public void childManagerCannotUseTheParentCall() {
        assertThrows(ClientMessageException.class, () -> save("figlio", "padre", "domandaFiglio"));
        verify(domandaFiglio, never()).updateProperties(anyMap());
    }

    @Test
    public void importRefusesApplicationsOfAnotherCall() {
        assertEquals(NON_APPARTIENE, assertThrows(ClientMessageException.class,
                () -> importScores("domandaAltro")).getMessage());
        verify(domandaAltro, never()).updateProperties(anyMap());
    }

    @Test
    public void importAcceptsApplicationsOfTheCall() throws Exception {
        importScores("domandaFiglio");
        verify(domandaFiglio).updateProperties(anyMap());
    }

    private int save(String managerOf, String callId, String applicationId) {
        return service.punteggi(session, managerOf, callId, new JSONArray().put(new JSONObject()
                .put(PropertyIds.OBJECT_ID, applicationId)
                .put("jconon_application:graduatoria", "1")));
    }

    private void importScores(String applicationId) throws Exception {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (HSSFWorkbook workbook = new HSSFWorkbook()) {
            final HSSFSheet sheet = workbook.createSheet();
            sheet.createRow(0).createCell(0).setCellValue("ID");
            sheet.createRow(1).createCell(0).setCellValue(applicationId);
            workbook.write(out);
        }
        callService.importApplicationForPunteggi(session, "figlio",
                new MockMultipartFile("xls", out.toByteArray()), user("figlio"));
    }

    /** Utente nel gruppo RdP del solo bando che gli dà il nome. */
    private static CMISUser user(String call) {
        final CMISGroup group = mock(CMISGroup.class);
        when(group.getGroup_name()).thenReturn("GROUP_RDP_" + call);
        final CMISUser user = mock(CMISUser.class);
        when(user.getId()).thenReturn(call);
        when(user.getGroups()).thenReturn(Collections.singletonList(group));
        return user;
    }

    @SuppressWarnings("unchecked")
    private Folder folder(String id, String parentId) {
        final Folder folder = mock(Folder.class);
        when(folder.getId()).thenReturn(id);
        when(folder.getPropertyValue(PropertyIds.PARENT_ID)).thenReturn(parentId);
        final Property<Object> rdp = mock(Property.class);
        when(rdp.getValueAsString()).thenReturn("RDP_" + id);
        when(folder.getProperty("jconon_call:rdp")).thenReturn(rdp);
        final Property<Object> commissione = mock(Property.class);
        when(commissione.getValueAsString()).thenReturn("COMMISSIONE_" + id);
        when(folder.getProperty("jconon_call:commissione")).thenReturn(commissione);
        final Property<Object> aspects = mock(Property.class);
        when(aspects.getValues()).thenAnswer(invocation -> new ArrayList<>());
        when(folder.getProperty(PropertyIds.SECONDARY_OBJECT_TYPE_IDS)).thenReturn(aspects);
        when(session.getObject(id)).thenReturn(folder);
        when(adminSession.getObject(id)).thenReturn(folder);
        return folder;
    }
}
