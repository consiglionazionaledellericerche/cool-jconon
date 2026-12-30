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
import org.apache.chemistry.opencmis.client.api.Folder;
import org.apache.chemistry.opencmis.client.api.Session;
import org.apache.chemistry.opencmis.client.runtime.OperationContextImpl;
import org.apache.chemistry.opencmis.commons.PropertyIds;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationContext;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.HashMap;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/** Invio della domanda rispetto alla scadenza del bando, con 10 minuti di tolleranza. */
public class ApplicationSendTest {
    private static final String SCADUTO = "message.error.bando.scaduto";
    /** Errore del controllo successivo: arrivarci vuol dire che la scadenza è stata accettata. */
    private static final String ACCETTATO = "controllo successivo";

    private final Folder call = mock(Folder.class);
    private ApplicationService service;
    private final Session session = mock(Session.class);

    @BeforeEach
    public void setUp() {
        final Folder application = mock(Folder.class);
        when(application.getPropertyValue("jconon_application:user")).thenReturn("candidato");
        when(application.getPropertyValue("jconon_application:stato_domanda")).thenReturn("P");
        when(application.getPropertyValue(PropertyIds.PARENT_ID)).thenReturn("bando");
        when(session.getDefaultContext()).thenReturn(new OperationContextImpl());
        when(session.getObject("domanda")).thenReturn(application);
        when(session.getObject("bando")).thenReturn(call);
        final CMISService cmisService = mock(CMISService.class);
        when(cmisService.createAdminSession()).thenReturn(session);
        final UserService userService = mock(UserService.class);
        when(userService.loadUserForConfirm(anyString())).thenAnswer(invocation -> {
            final String id = invocation.getArgument(0);
            final CMISUser user = mock(CMISUser.class);
            when(user.getId()).thenReturn(id);
            when(user.isAdmin()).thenReturn("admin".equals(id));
            return user;
        });
        service = spy(new ApplicationService());
        doThrow(new ClientMessageException(ACCETTATO)).when(service).validateMacroCall(any(), any(), anyString());
        ReflectionTestUtils.setField(service, "context", mock(ApplicationContext.class));
        ReflectionTestUtils.setField(service, "cmisService", cmisService);
        ReflectionTestUtils.setField(service, "userService", userService);
        ReflectionTestUtils.setField(service, "typeService", mock(TypeService.class));
        ReflectionTestUtils.setField(service, "callService", new CallService());
        ReflectionTestUtils.setField(service, "validateBeans", new String[0]);
        ReflectionTestUtils.setField(service, "sendToleranceMinutes", 10);
    }

    @Test
    public void openCall() {
        assertEquals(ACCETTATO, send("candidato", -60, 60));
        assertEquals(ACCETTATO, send("candidato", -60, null));
    }

    @Test
    public void withinTheTolerance() {
        assertEquals(ACCETTATO, send("candidato", -60, -9));
    }

    @Test
    public void afterTheTolerance() {
        assertEquals(SCADUTO, send("candidato", -60, -11));
    }

    @Test
    public void beforeTheStart() {
        assertEquals(SCADUTO, send("candidato", 5, 60));
        assertEquals(SCADUTO, send("candidato", null, 60));
    }

    @Test
    public void adminIsNotLimited() {
        assertEquals(ACCETTATO, send("admin", -60, -1000));
    }

    private String send(String user, Integer start, Integer end) {
        when(call.getPropertyValue("jconon_call:data_inizio_invio_domande_index")).thenReturn(minutes(start));
        when(call.getPropertyValue("jconon_call:data_fine_invio_domande_index")).thenReturn(minutes(end));
        return assertThrows(ClientMessageException.class, () -> service.sendApplication(session, "domanda", "",
                Locale.ITALIAN, user, new HashMap<>(), new HashMap<>())).getMessage();
    }

    private static Calendar minutes(Integer offset) {
        if (offset == null) {
            return null;
        }
        final Calendar result = new GregorianCalendar();
        result.add(Calendar.MINUTE, offset);
        return result;
    }
}
