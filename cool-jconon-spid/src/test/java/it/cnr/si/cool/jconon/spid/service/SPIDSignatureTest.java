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

package it.cnr.si.cool.jconon.spid.service;

import it.cnr.cool.service.PageService;
import it.cnr.si.cool.jconon.spid.config.IdpConfiguration;
import it.cnr.si.cool.jconon.spid.config.SpidProperties;
import it.cnr.si.cool.jconon.spid.model.IdpEntry;
import it.cnr.si.cool.jconon.spid.model.Issuer;
import it.cnr.si.cool.jconon.spid.model.SPIDRequest;
import it.cnr.si.cool.jconon.spid.repository.SPIDRepository;
import org.joda.time.DateTime;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.opensaml.common.SAMLException;
import org.opensaml.common.SAMLObject;
import org.opensaml.common.SignableSAMLObject;
import org.opensaml.common.SAMLVersion;
import org.opensaml.saml2.core.*;
import org.opensaml.xml.Configuration;
import org.opensaml.xml.security.x509.BasicX509Credential;
import org.opensaml.xml.signature.Signature;
import org.opensaml.xml.signature.SignatureConstants;
import org.opensaml.xml.signature.Signer;
import org.opensaml.xml.util.XMLHelper;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;

import javax.xml.namespace.QName;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Risposte SAML firmate con la chiave dell'IdP di prova (localhost:8088), che è pubblica in docker-compose/spid-conf:
 * non devono mai valere per un altro gestore, né in produzione.
 */
public class SPIDSignatureTest {
    private static final String POSTE = "https://posteid.poste.it";
    private static final String TEST_IDP = "http://localhost:8088";
    private static final String DESTINATION = "https://selezionionline.cnr.it/jconon/spid/send-response";
    private static final String SP = "https://selezionionline.cnr.it";
    private static final String LEVEL = "https://www.spid.gov.it/SpidL2";
    private static final String REQUEST_ID = "_richiesta";

    private final Map<String, SPIDRequest> requests = new HashMap<>();
    private SpidProperties properties;

    @BeforeEach
    public void setUp() {
        properties = new SpidProperties();
        properties.setIdp(new HashMap<>());
        properties.getIdp().put("Poste", idp(POSTE, "poste", "prod"));
        properties.getIdp().put("test", idp(TEST_IDP, "test", "dev"));
        final Issuer issuer = new Issuer();
        issuer.setEntityId(SP);
        properties.setIssuer(issuer);
        properties.setDestination(DESTINATION);
        properties.setEnable(true);
        properties.setValidateIssuerFormat(true);
        properties.setErrorOnValidateSignature(true);
        properties.setAuthnContextClassRef(Collections.singletonList(LEVEL));
    }

    @Test
    public void forgedResponseIsRefusedInProduction() throws Exception {
        assertSignatureRefused(service("prod"), response(POSTE, true));
    }

    @Test
    public void forgedResponseIsRefusedWhenTheTestIdpIsActiveToo() throws Exception {
        assertSignatureRefused(service("prod", "dev"), response(POSTE, true));
    }

    @Test
    public void testIdpIsRefusedInProduction() throws Exception {
        assertSignatureRefused(service("prod"), response(TEST_IDP, true));
    }

    @Test
    public void signatureCannotBeDisabledInProduction() throws Exception {
        properties.setErrorOnValidateSignature(false);
        final SPIDIntegrationService service = service("keycloak", "prod");
        assertSignatureRefused(service, response(POSTE, true));
        assertSignatureRefused(service, response(POSTE, false));
    }

    @Test
    public void responseOfTheRequestedIdpIsAcceptedOnlyOnce() throws Exception {
        final SPIDIntegrationService service = service("dev");
        final String response = response(TEST_IDP, true);
        assertNotNull(service.decodeAndValidateSamlResponse(response));
        assertThrows(SAMLException.class, () -> service.decodeAndValidateSamlResponse(response));
    }

    @Test
    public void onlyIdpOfTheActiveProfileAreUsable() throws Exception {
        final SPIDIntegrationService service = service("prod");
        assertTrue(service.findIdp("Poste").isPresent());
        assertFalse(service.findIdp("test").isPresent());
        assertFalse(service.findIdp(null).isPresent());
    }

    /** I gestori veri di idp.yml devono avere tutti almeno un certificato di firma. */
    @Test
    @SuppressWarnings("unchecked")
    public void everyProductionIdpHasASigningCertificate() throws Exception {
        final org.springframework.core.env.PropertySource<?> yaml = new org.springframework.boot.env.YamlPropertySourceLoader()
                .load("idp", new org.springframework.core.io.ClassPathResource("idp.yml")).get(0);
        final org.springframework.core.env.MutablePropertySources sources =
                new org.springframework.core.env.MutablePropertySources();
        sources.addLast(yaml);
        properties.setIdp(new org.springframework.boot.context.properties.bind.Binder(
                org.springframework.boot.context.properties.source.ConfigurationPropertySources.from(sources))
                .bind("spid.idp", org.springframework.boot.context.properties.bind.Bindable.mapOf(String.class, IdpEntry.class))
                .get());
        final SPIDIntegrationService service = service("prod");
        final Map<String, List<?>> credentials =
                (Map<String, List<?>>) ReflectionTestUtils.getField(service, "credentials");
        assertEquals(9, service.getListIdp().size());
        service.getListIdp().values().forEach(entry ->
                assertFalse(credentials.getOrDefault(entry.getEntityId(), Collections.emptyList()).isEmpty(), entry.getName()));
        assertEquals(9, credentials.size());
    }

    private void assertSignatureRefused(SPIDIntegrationService service, String response) {
        final SAMLException e = assertThrows(SAMLException.class, () -> service.decodeAndValidateSamlResponse(response));
        assertTrue(e.getMessage().startsWith("No signature is present or invalid"), e.getMessage());
    }

    private static IdpEntry idp(String entityId, String file, String profile) {
        final IdpEntry entry = new IdpEntry();
        entry.setEntityId(entityId);
        entry.setName(file);
        entry.setFile("classpath:metadata/idp/" + file + "-metadata.xml");
        entry.setProfile(profile);
        return entry;
    }

    private SPIDIntegrationService service(String... profiles) throws Exception {
        final MockEnvironment env = new MockEnvironment();
        env.setActiveProfiles(profiles);
        final SPIDRepository repository = mock(SPIDRepository.class);
        when(repository.get()).thenReturn(requests);
        final SPIDIntegrationService service = new SPIDIntegrationService();
        ReflectionTestUtils.setField(service, "env", env);
        ReflectionTestUtils.setField(service, "appContext", new GenericApplicationContext());
        ReflectionTestUtils.setField(service, "pageService", mock(PageService.class));
        ReflectionTestUtils.setField(service, "spidRepository", repository);
        ReflectionTestUtils.setField(service, "idpConfiguration", new IdpConfiguration(properties));
        service.afterPropertiesSet();
        return service;
    }

    /** Risposta completa e corretta in tutto, a nome del gestore indicato, firmata con la chiave di prova. */
    private String response(String idp, boolean signed) throws Exception {
        final DateTime now = DateTime.now();
        requests.put(REQUEST_ID, new SPIDRequest(REQUEST_ID, now.minusMinutes(1), idp));

        final Assertion assertion = build(Assertion.DEFAULT_ELEMENT_NAME);
        assertion.setID("_asserzione");
        assertion.setVersion(SAMLVersion.VERSION_20);
        assertion.setIssueInstant(now);
        assertion.setIssuer(issuer(idp));

        final NameID nameID = build(NameID.DEFAULT_ELEMENT_NAME);
        nameID.setValue("_utente");
        final SubjectConfirmationData data = build(SubjectConfirmationData.DEFAULT_ELEMENT_NAME);
        data.setRecipient(DESTINATION);
        data.setInResponseTo(REQUEST_ID);
        data.setNotOnOrAfter(now.plusMinutes(5));
        final SubjectConfirmation confirmation = build(SubjectConfirmation.DEFAULT_ELEMENT_NAME);
        confirmation.setMethod(SubjectConfirmation.METHOD_BEARER);
        confirmation.setSubjectConfirmationData(data);
        final Subject subject = build(Subject.DEFAULT_ELEMENT_NAME);
        subject.setNameID(nameID);
        subject.getSubjectConfirmations().add(confirmation);
        assertion.setSubject(subject);

        final Audience audience = build(Audience.DEFAULT_ELEMENT_NAME);
        audience.setAudienceURI(SP);
        final AudienceRestriction restriction = build(AudienceRestriction.DEFAULT_ELEMENT_NAME);
        restriction.getAudiences().add(audience);
        final Conditions conditions = build(Conditions.DEFAULT_ELEMENT_NAME);
        conditions.setNotBefore(now.minusMinutes(1));
        conditions.setNotOnOrAfter(now.plusMinutes(5));
        conditions.getAudienceRestrictions().add(restriction);
        assertion.setConditions(conditions);

        final AuthnContextClassRef classRef = build(AuthnContextClassRef.DEFAULT_ELEMENT_NAME);
        classRef.setAuthnContextClassRef(LEVEL);
        final AuthnContext context = build(AuthnContext.DEFAULT_ELEMENT_NAME);
        context.setAuthnContextClassRef(classRef);
        final AuthnStatement statement = build(AuthnStatement.DEFAULT_ELEMENT_NAME);
        statement.setAuthnInstant(now);
        statement.setAuthnContext(context);
        assertion.getAuthnStatements().add(statement);

        final StatusCode code = build(StatusCode.DEFAULT_ELEMENT_NAME);
        code.setValue(StatusCode.SUCCESS_URI);
        final Status status = build(Status.DEFAULT_ELEMENT_NAME);
        status.setStatusCode(code);
        final Response response = build(Response.DEFAULT_ELEMENT_NAME);
        response.setID("_risposta");
        response.setVersion(SAMLVersion.VERSION_20);
        response.setIssueInstant(now);
        response.setInResponseTo(REQUEST_ID);
        response.setDestination(DESTINATION);
        response.setIssuer(issuer(idp));
        response.setStatus(status);
        response.getAssertions().add(assertion);

        final List<Signature> signatures = new ArrayList<>();
        if (signed) {
            signatures.add(sign(assertion));
            signatures.add(sign(response));
        }
        final org.w3c.dom.Element element =
                Configuration.getMarshallerFactory().getMarshaller(response).marshall(response);
        for (Signature signature : signatures) {
            Signer.signObject(signature);
        }
        return Base64.getEncoder().encodeToString(XMLHelper.nodeToString(element).getBytes(StandardCharsets.UTF_8));
    }

    private static org.opensaml.saml2.core.Issuer issuer(String value) {
        final org.opensaml.saml2.core.Issuer issuer = build(org.opensaml.saml2.core.Issuer.DEFAULT_ELEMENT_NAME);
        issuer.setFormat(NameIDType.ENTITY);
        issuer.setValue(value);
        return issuer;
    }

    private static Signature sign(SignableSAMLObject object) throws Exception {
        final BasicX509Credential credential = new BasicX509Credential();
        credential.setPrivateKey(publicTestKey());
        final Signature signature = (Signature) Configuration.getBuilderFactory()
                .getBuilder(Signature.DEFAULT_ELEMENT_NAME).buildObject(Signature.DEFAULT_ELEMENT_NAME);
        signature.setSigningCredential(credential);
        signature.setSignatureAlgorithm(SignatureConstants.ALGO_ID_SIGNATURE_RSA_SHA256);
        signature.setCanonicalizationAlgorithm(SignatureConstants.ALGO_ID_C14N_EXCL_OMIT_COMMENTS);
        object.setSignature(signature);
        return signature;
    }

    private static PrivateKey publicTestKey() throws Exception {
        final String pem = new String(
                Files.readAllBytes(Paths.get("..", "docker-compose", "spid-conf", "idp.key")), StandardCharsets.US_ASCII);
        return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(
                Base64.getMimeDecoder().decode(pem.replaceAll("-----[A-Z ]+-----", ""))));
    }

    @SuppressWarnings("unchecked")
    private static <T extends SAMLObject> T build(QName name) {
        return (T) Configuration.getBuilderFactory().getBuilder(name).buildObject(name);
    }
}
