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

import it.cnr.si.cool.jconon.spid.service.SPIDIntegrationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.ui.ModelMap;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

public class SPIDEndpointTest {
    private final SPIDIntegrationService service = mock(SPIDIntegrationService.class);
    private final SPID spid = new SPID();

    @BeforeEach
    public void setUp() {
        ReflectionTestUtils.setField(spid, "spidIntegrationService", service);
        ReflectionTestUtils.setField(spid, "cookieSecure", true);
        ReflectionTestUtils.setField(spid, "frontendUrls", "");
    }

    @Test
    public void endpointsAreOffWhenSpidIsDisabled() throws Exception {
        when(service.isEnabled()).thenReturn(false);
        assertNotFound(() -> spid.list());
        assertNotFound(() -> spid.idp(new ModelMap(), new MockHttpServletRequest(), "Poste"));
        assertNotFound(() -> sendResponse("/"));
        verify(service, never()).idpResponse(any());
    }

    @Test
    public void idpOfAnotherProfileIsNotFound() {
        when(service.isEnabled()).thenReturn(true);
        when(service.findIdp("test")).thenReturn(Optional.empty());
        assertNotFound(() -> spid.idp(new ModelMap(), new MockHttpServletRequest(), "test"));
    }

    @Test
    public void relayStateStaysOnThisSite() throws Exception {
        when(service.isEnabled()).thenReturn(true);
        when(service.idpResponse(any())).thenReturn("ticket");
        assertEquals("redirect:/call-detail?callId=1", sendResponse("/call-detail?callId=1"));
        assertEquals("redirect:/", sendResponse("https://example.org"));
        assertEquals("redirect:/example.org", sendResponse("//example.org"));
        assertEquals("redirect:/example.org", sendResponse("/\\example.org"));
        assertEquals("redirect:/", sendResponse("/\t/example.org"));
    }

    private String sendResponse(String relayState) throws Exception {
        return spid.idpResponse(new ModelMap(), new MockHttpServletResponse(), new MockHttpServletRequest(),
                Base64.getEncoder().encodeToString(relayState.getBytes(StandardCharsets.UTF_8)), "risposta").getViewName();
    }

    private static void assertNotFound(org.junit.jupiter.api.function.Executable executable) {
        assertEquals(HttpStatus.NOT_FOUND, assertThrows(ResponseStatusException.class, executable).getStatus());
    }
}
