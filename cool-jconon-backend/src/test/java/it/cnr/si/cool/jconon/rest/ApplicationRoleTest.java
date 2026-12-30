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

package it.cnr.si.cool.jconon.rest;

import it.cnr.cool.cmis.service.CMISService;
import it.cnr.cool.exception.CoolException;
import it.cnr.cool.security.service.impl.alfresco.CMISUser;
import it.cnr.si.cool.jconon.service.application.ApplicationService;
import org.apache.chemistry.opencmis.client.api.Folder;
import org.apache.chemistry.opencmis.client.api.FolderType;
import org.apache.chemistry.opencmis.client.api.Session;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.*;

/** Esclusione, riammissione, ritiro e rinuncia dagli indirizzi del vecchio frontend, e apertura della domanda. */
public class ApplicationRoleTest {
    private static final String ID = "domanda";
    private final MockHttpServletRequest request = new MockHttpServletRequest();
    private final ApplicationService service = mock(ApplicationService.class);
    private final CMISService cmisService = mock(CMISService.class);
    private final CMISUser user = mock(CMISUser.class);
    private final Application rest = new Application();

    @BeforeEach
    public void setUp() {
        final Folder application = mock(Folder.class);
        final FolderType type = mock(FolderType.class);
        when(type.getId()).thenReturn("F:jconon_application:folder");
        when(application.getType()).thenReturn(type);
        when(service.loadApplicationById(any(), eq(ID))).thenReturn(application);
        when(application.getProperties()).thenReturn(Collections.emptyList());
        when(service.load(any(), any(), any(), any(), anyBoolean(), any(), any())).thenReturn(application);
        when(user.getId()).thenReturn("candidato");
        when(cmisService.getCMISUserFromSession(request)).thenReturn(user);
        when(cmisService.getCurrentCMISSession(request)).thenReturn(mock(Session.class));
        ReflectionTestUtils.setField(rest, "applicationService", service);
        ReflectionTestUtils.setField(rest, "cmisService", cmisService);
    }

    @Test
    public void candidateIsForbidden() {
        assertStatus(403);
        verifyNothingChanged();
    }

    @Test
    public void guestIsUnauthorized() {
        when(user.isGuest()).thenReturn(true);
        assertStatus(401);
        verifyNothingChanged();
    }

    @Test
    public void managerIsAllowed() throws Exception {
        when(service.canManageApplication(eq(user), any())).thenReturn(true);
        rest.readmission(request, ID);
        rest.reject(request, ID, "documento");
        rest.waiver(request, ID);
        rest.retirement(request, ID);
        verify(service).readmission(any(), eq(ID));
        verify(service).reject(any(), eq(ID), eq("documento"));
        verify(service).waiver(any(), eq(ID));
        verify(service).retirement(any(), eq(ID));
    }

    @Test
    public void applicationIsLoadedForTheSessionUser() {
        final ManageApplication manage = new ManageApplication();
        ReflectionTestUtils.setField(manage, "applicationService", service);
        ReflectionTestUtils.setField(manage, "cmisService", cmisService);
        request.setParameter("userId", "admin");
        manage.loadApplication(request, "bando", ID, false);
        verify(service).load(any(), eq("bando"), eq(ID), eq("candidato"), eq(false), any(), any());
    }

    private void assertStatus(int status) {
        for (Executable operation : new Executable[]{
                () -> rest.readmission(request, ID), () -> rest.reject(request, ID, "documento"),
                () -> rest.waiver(request, ID), () -> rest.retirement(request, ID)}) {
            assertEquals(status, assertThrows(CoolException.class, operation).getStatus());
        }
    }

    private void verifyNothingChanged() {
        verify(service, never()).readmission(any(), any());
        verify(service, never()).reject(any(), any(), any());
        verify(service, never()).waiver(any(), any());
        verify(service, never()).retirement(any(), any());
    }
}
