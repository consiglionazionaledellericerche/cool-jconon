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
import org.apache.chemistry.opencmis.client.api.ItemIterable;
import org.apache.chemistry.opencmis.client.api.ObjectType;
import org.apache.chemistry.opencmis.client.api.Property;
import org.apache.chemistry.opencmis.client.api.QueryResult;
import org.apache.chemistry.opencmis.client.api.Session;
import org.apache.chemistry.opencmis.client.runtime.OperationContextImpl;
import org.apache.chemistry.opencmis.commons.PropertyIds;
import org.apache.chemistry.opencmis.commons.definitions.PropertyDefinition;
import org.apache.poi.hssf.usermodel.HSSFSheet;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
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
    @SuppressWarnings("unchecked")
    public void setUp() {
        folder("radice", null);
        folder("padre", "radice");
        folder("figlio", "padre");
        folder("altro", "radice");
        domandaFiglio = folder("domandaFiglio", "figlio");
        domandaAltro = folder("domandaAltro", "altro");
        when(domandaFiglio.getPropertyValue("jconon_application:esito_call")).thenReturn("V");
        final ObjectType type = mock(ObjectType.class);
        final PropertyDefinition<Object> definition = mock(PropertyDefinition.class);
        when(definition.getDefaultValue()).thenReturn(Collections.singletonList("Titoli"));
        when(type.getPropertyDefinitions()).thenReturn(Collections.singletonMap("jconon_call:punteggio_1", definition));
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

    @Test
    public void lockedRankingRefusesScoresPositionAndAssignedOutcome() {
        lock("figlio");
        assertLocked(row().put("jconon_application:punteggio_titoli", "9"));
        assertLocked(row().put("jconon_application:punteggio_titoli", ""));
        assertLocked(row().put("jconon_application:graduatoria", "1"));
        assertLocked(row().put("jconon_application:esito_call", "I"));
        verify(domandaFiglio, never()).updateProperties(anyMap());
    }

    @Test
    public void lockedRankingAcceptsNotesAndMissingOutcome() {
        when(domandaFiglio.getPropertyValue("jconon_application:esito_call")).thenReturn(null);
        lock("figlio");
        assertEquals(1, saveRow("figlio", row().put("jconon_application:punteggio_note", "nota")));
        verify(domandaFiglio).updateProperties(anyMap());
    }

    @Test
    public void lockOfTheChildCallHoldsFromTheParent() {
        lock("figlio");
        assertEquals(CallService.GRADUATORIA_BLOCCATA, assertThrows(ClientMessageException.class,
                () -> saveRow("padre", row().put("jconon_application:graduatoria", "1"))).getMessage());
    }

    @Test
    public void lockedRankingRefusesTheImport() {
        lock("figlio");
        assertEquals(CallService.GRADUATORIA_BLOCCATA, assertThrows(ClientMessageException.class,
                () -> importScores("domandaFiglio")).getMessage());
        verify(domandaFiglio, never()).updateProperties(anyMap());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void lockedRankingIsNotCalculatedAgain() {
        lock("figlio");
        final QueryResult item = mock(QueryResult.class);
        when(item.getPropertyValueById(PropertyIds.OBJECT_ID)).thenReturn("domandaFiglio");
        final ItemIterable<QueryResult> items = mock(ItemIterable.class);
        when(items.iterator()).thenAnswer(invocation -> Collections.singletonList(item).iterator());
        when(session.getDefaultContext()).thenReturn(new OperationContextImpl());
        when(session.query(anyString(), anyBoolean(), any())).thenReturn(items);
        assertEquals(CallService.GRADUATORIA_BLOCCATA, assertThrows(ClientMessageException.class,
                () -> callService.graduatoria(session, "padre", Locale.ITALIAN, "", user("padre"))).getMessage());
        verify(domandaFiglio, never()).updateProperties(anyMap());
    }

    private void assertLocked(JSONObject row) {
        assertEquals(CallService.GRADUATORIA_BLOCCATA,
                assertThrows(ClientMessageException.class, () -> saveRow("figlio", row)).getMessage());
    }

    /** Blocca la graduatoria con la domanda già valutata. */
    private void lock(String call) {
        final Folder folder = (Folder) session.getObject(call);
        when(folder.getPropertyValue("jconon_call:graduatoria")).thenReturn(Boolean.TRUE);
        when(folder.getPropertyValue("jconon_call:punteggio_1")).thenReturn("Titoli");
        when(folder.getPropertyValue("jconon_call:punteggio_1_min")).thenReturn("1");
        when(folder.getPropertyValue("jconon_call:punteggio_1_limite")).thenReturn("10");
        when(domandaFiglio.getPropertyValue("jconon_application:punteggio_titoli")).thenReturn("7,5");
        when(domandaFiglio.getPropertyValue("jconon_application:graduatoria")).thenReturn(BigInteger.valueOf(2));
    }

    /** Riga con i valori già presenti sulla domanda. */
    private static JSONObject row() {
        return new JSONObject()
                .put(PropertyIds.OBJECT_ID, "domandaFiglio")
                .put("jconon_application:punteggio_titoli", "7,5")
                .put("jconon_application:graduatoria", "2")
                .put("jconon_application:esito_call", "V");
    }

    private int saveRow(String callId, JSONObject row) {
        return service.punteggi(session, callId, callId, new JSONArray().put(row));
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
