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

package it.cnr.si.cool.jconon.service.call;


import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import it.cnr.cool.cmis.model.ACLType;
import it.cnr.cool.cmis.model.CoolPropertyIds;
import it.cnr.cool.cmis.service.*;
import it.cnr.cool.exception.CoolUserFactoryException;
import it.cnr.cool.mail.MailService;
import it.cnr.cool.mail.model.EmailMessage;
import it.cnr.cool.rest.util.Util;
import it.cnr.cool.security.GroupsEnum;
import it.cnr.cool.security.service.GroupService;
import it.cnr.cool.security.service.UserService;
import it.cnr.cool.security.service.impl.alfresco.CMISGroup;
import it.cnr.cool.security.service.impl.alfresco.CMISUser;
import it.cnr.cool.service.I18nService;
import it.cnr.cool.util.CMISUtil;
import it.cnr.cool.util.MimeTypes;
import it.cnr.cool.util.StrServ;
import it.cnr.cool.util.StringUtil;
import it.cnr.cool.web.PermissionServiceImpl;
import it.cnr.cool.web.scripts.exception.ClientMessageException;
import it.cnr.ict.domain.User;
import it.cnr.jada.firma.arss.ArubaSignServiceClient;
import it.cnr.jada.firma.arss.stub.PdfSignApparence;
import it.cnr.si.cool.jconon.cmis.model.*;
import it.cnr.si.cool.jconon.configuration.PECConfiguration;
import it.cnr.si.cool.jconon.configuration.SignConfiguration;
import it.cnr.si.cool.jconon.dto.ExamSessionDTO;
import it.cnr.si.cool.jconon.dto.VerificaPECTask;
import it.cnr.si.cool.jconon.io.model.InlineResponse201;
import it.cnr.si.cool.jconon.io.model.MessageContent2;
import it.cnr.si.cool.jconon.io.model.NewMessage;
import it.cnr.si.cool.jconon.io.repository.IO;
import it.cnr.si.cool.jconon.model.PrintParameterModel;
import it.cnr.si.cool.jconon.pagopa.model.PAGOPAObjectType;
import it.cnr.si.cool.jconon.pagopa.model.PAGOPAPropertyIds;
import it.cnr.si.cool.jconon.push.PushNotificationService;
import it.cnr.si.cool.jconon.repository.CacheRepository;
import it.cnr.si.cool.jconon.repository.CallRepository;
import it.cnr.si.cool.jconon.repository.ProtocolRepository;
import it.cnr.si.cool.jconon.rest.openapi.model.CallParamsDTO;
import it.cnr.si.cool.jconon.rest.openapi.model.UserDTO;
import it.cnr.si.cool.jconon.service.JCONONNodeMetadataService;
import it.cnr.si.cool.jconon.service.PrintService;
import it.cnr.si.cool.jconon.service.QueueService;
import it.cnr.si.cool.jconon.service.TypeService;
import it.cnr.si.cool.jconon.service.application.ApplicationService;
import it.cnr.si.cool.jconon.service.cache.CompetitionFolderService;
import it.cnr.si.cool.jconon.service.helpdesk.HelpdeskService;
import it.cnr.si.cool.jconon.util.*;
import it.cnr.si.firmadigitale.firma.arss.ArubaSignServiceException;
import it.cnr.si.opencmis.criteria.Criteria;
import it.cnr.si.opencmis.criteria.CriteriaFactory;
import it.cnr.si.opencmis.criteria.Order;
import it.cnr.si.opencmis.criteria.restrictions.Restrictions;
import org.apache.chemistry.opencmis.client.api.*;
import org.apache.chemistry.opencmis.client.api.Folder;
import org.apache.chemistry.opencmis.client.api.Session;
import org.apache.chemistry.opencmis.client.bindings.impl.CmisBindingsHelper;
import org.apache.chemistry.opencmis.client.bindings.spi.BindingSession;
import org.apache.chemistry.opencmis.client.bindings.spi.http.Output;
import org.apache.chemistry.opencmis.client.bindings.spi.http.Response;
import org.apache.chemistry.opencmis.client.runtime.ObjectIdImpl;
import org.apache.chemistry.opencmis.client.util.OperationContextUtils;
import org.apache.chemistry.opencmis.commons.PropertyIds;
import org.apache.chemistry.opencmis.commons.data.ContentStream;
import org.apache.chemistry.opencmis.commons.data.PropertyData;
import org.apache.chemistry.opencmis.commons.definitions.PropertyDefinition;
import org.apache.chemistry.opencmis.commons.enums.*;
import org.apache.chemistry.opencmis.commons.exceptions.CmisContentAlreadyExistsException;
import org.apache.chemistry.opencmis.commons.exceptions.CmisObjectNotFoundException;
import org.apache.chemistry.opencmis.commons.exceptions.CmisRuntimeException;
import org.apache.chemistry.opencmis.commons.impl.UrlBuilder;
import org.apache.chemistry.opencmis.commons.impl.dataobjects.ContentStreamImpl;
import org.apache.commons.httpclient.HttpStatus;
import org.apache.commons.io.IOUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.mail.EmailAttachment;
import org.apache.commons.mail.EmailException;
import org.apache.commons.mail.MultiPartEmail;
import org.apache.commons.text.StrSubstitutor;
import org.apache.poi.hssf.usermodel.HSSFSheet;
import org.apache.poi.hssf.usermodel.HSSFWorkbook;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.json.JSONObject;
import org.json.JSONTokener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;
import org.springframework.web.multipart.commons.CommonsMultipartResolver;

import javax.inject.Inject;
import javax.mail.*;
import javax.mail.internet.AddressException;
import javax.mail.internet.InternetAddress;
import javax.mail.search.SearchTerm;
import javax.mail.search.SubjectTerm;
import javax.mail.util.ByteArrayDataSource;
import javax.servlet.http.HttpServletRequest;
import java.io.*;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.text.NumberFormat;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * Call Service
 */
@Service
public class CallService {
    public static final String FINAL_APPLICATION = "Domande definitive",
            FINAL_SCHEDE = "Schede di valutazione",
            GRADUATORIA_BLOCCATA = "La graduatoria del bando è stata generata: punteggi, posizioni ed esiti già assegnati non sono modificabili!";

    public static final String JCONON_ESCLUSIONE_STATO = "jconon_esclusione:stato";
    public static final String JCONON_COMUNICAZIONE_STATO = "jconon_comunicazione:stato";
    public static final SimpleDateFormat DATEFORMAT = new SimpleDateFormat("dd/MM/yyyy", Locale.ITALY);
    public static final SimpleDateFormat DATETIMEFORMAT = new SimpleDateFormat("dd/MM/yyyy 'alle' HH:mm:ss", Locale.ITALY);
    public static final SimpleDateFormat ISO8601DATEFORMAT = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSSZ", Locale.ITALY);
    public static final String GROUP_CONCORSI_RDP = "GROUP_CONCORSI_RDP";
    public static final String GROUP_CONCORSI_COMMISSIONE = "GROUP_CONCORSI_COMMISSIONE";
    private static final Logger LOGGER = LoggerFactory.getLogger(CallService.class);
    private static final String JCONON_CONVOCAZIONE_STATO = "jconon_convocazione:stato";
    @Autowired
    protected CMISService cmisService;
    @Autowired
    protected PermissionServiceImpl permission;
    @Autowired
    protected I18nService i18NService;
    @Autowired
    protected FolderService folderService;
    @Autowired
    protected VersionService versionService;
    @Autowired
    protected ACLService aclService;
    @Autowired
    protected CommonsMultipartResolver resolver;
    @Autowired
    private PushNotificationService pushNotificationService;
    @Autowired
    protected MailService mailService;
    @Autowired
    protected UserService userService;
    @Autowired
    protected TypeService typeService;
    @Autowired
    protected HelpdeskService helpdeskService;
    @Autowired
    protected ApplicationContext context;
    @Autowired
    protected CallRepository callRepository;
    @Autowired
    protected CompetitionFolderService competitionService;
    @Autowired
    protected PrintService printService;
    @Autowired
    protected NodeVersionService nodeVersionService;
    @Inject
    private Environment env;
    @Autowired
    protected QueueService queueService;
    @Autowired
    protected ProtocolRepository protocolRepository;
    @Autowired
    protected CacheRepository cacheRepository;
    @Autowired
    protected PECConfiguration pecConfiguration;
    @Autowired
    protected JCONONNodeMetadataService nodeMetadataService;
    @Autowired(required = false)
    private IO ioClient;
    @Autowired
    private GroupService groupService;


    @Autowired
    protected SignConfiguration signConfiguration;
    @Autowired
    private ArubaSignServiceClient arubaFirmaAutomaticaSignServiceClient;
    @Autowired(required = false)
    private it.cnr.si.firmadigitale.firma.arss.ArubaSignServiceClient arubaFirmaDigitaleSignServiceClient;
    @Value("${firma.alfresco:false}")
    private Boolean firmaAlfresco;
    @Autowired
    private it.cnr.si.cool.jconon.rest.openapi.utils.FrontendUrlResolver frontendUrlResolver;

    @Autowired
    @Lazy
    private ApplicationService applicationService;


    @Deprecated
    public long findTotalNumApplication(Session cmisSession, Folder call) {
        Criteria criteria = CriteriaFactory.createCriteria(JCONONFolderType.JCONON_APPLICATION.queryName());
        criteria.addColumn(PropertyIds.OBJECT_ID);
        criteria.addColumn(PropertyIds.NAME);
        criteria.add(Restrictions.inTree(call.getId()));
        ItemIterable<QueryResult> iterable = criteria.executeQuery(cmisSession, false, cmisSession.getDefaultContext());
        return iterable.getTotalNumItems();
    }

    public long getTotalNumApplication(Session cmisSession, Folder macroCall, Folder application, String userId, String statoDomanda) {
        if (macroCall != null) {
            Criteria criteria = CriteriaFactory.createCriteria(JCONONFolderType.JCONON_APPLICATION.queryName());
            criteria.addColumn(PropertyIds.OBJECT_ID);
            criteria.addColumn(PropertyIds.NAME);
            criteria.addColumn(JCONONPropertyIds.APPLICATION_STATO_DOMANDA.value());

            criteria.add(Restrictions.inTree(macroCall.getId()));
            if (userId != null) {
                criteria.add(Restrictions.eq(JCONONPropertyIds.APPLICATION_USER.value(), userId));
            }
            if (application != null) {
                criteria.add(Restrictions.ne(PropertyIds.OBJECT_ID, application.getId()));
            }
            ItemIterable<QueryResult> iterable = criteria.executeQuery(cmisSession, false, cmisSession.getDefaultContext());
            return StreamSupport.stream(iterable.spliterator(), false)
                    .filter(queryResult -> {
                        if (statoDomanda != null)
                            return queryResult.getPropertyValueById(JCONONPropertyIds.APPLICATION_STATO_DOMANDA.value()).equals(statoDomanda);
                        return Boolean.TRUE;
                    })
                    .count();
        } else {
            return 0;
        }
    }

    public List<String> findDocumentFinal(Session cmisSession, BindingSession bindingSession, String objectIdBando, JCONONDocumentType documentType) {
         return findDocumentFinal(cmisSession, bindingSession, objectIdBando, documentType, Collections.emptyList());
    }
    public List<String> findDocumentFinal(Session cmisSession, BindingSession bindingSession, String objectIdBando, JCONONDocumentType documentType, List<String> applications) {
        List<String> result = new ArrayList<String>();
        Criteria criteriaDomande = CriteriaFactory.createCriteria(JCONONFolderType.JCONON_APPLICATION.queryName());
        criteriaDomande.addColumn(PropertyIds.OBJECT_ID);
        criteriaDomande.add(Restrictions.inTree(objectIdBando));
        criteriaDomande.add(Restrictions.eq(JCONONPropertyIds.APPLICATION_STATO_DOMANDA.value(), ApplicationService.StatoDomanda.CONFERMATA.getValue()));
        criteriaDomande.add(Restrictions.isNull(JCONONPropertyIds.APPLICATION_ESCLUSIONE_RINUNCIA.value()));
        if(Optional.ofNullable(applications).filter(list -> !list.isEmpty()).isPresent()) {
            criteriaDomande.add(Restrictions.in(PropertyIds.OBJECT_ID, applications.toArray()));
        }
        ItemIterable<QueryResult> domande = criteriaDomande.executeQuery(cmisSession, false, cmisSession.getDefaultContext());
        if (domande.getTotalNumItems() > 0) {
            for (QueryResult queryResultDomande : domande.getPage(Integer.MAX_VALUE)) {
                final String applicationId = queryResultDomande.getPropertyValueById(PropertyIds.OBJECT_ID);
                Optional.ofNullable(competitionService.findAttachmentId(cmisSession, applicationId, documentType, true))
                        .ifPresent(s -> result.add(s));
            }
        }
        return result;
    }

    public String findAttachmentName(Session cmisSession, String source, String name) {
        Criteria criteria = CriteriaFactory.createCriteria(BaseTypeId.CMIS_DOCUMENT.value());
        criteria.addColumn(PropertyIds.OBJECT_ID);
        criteria.addColumn(PropertyIds.NAME);
        criteria.add(Restrictions.inFolder(source));
        criteria.add(Restrictions.eq(PropertyIds.NAME, name));
        ItemIterable<QueryResult> iterable = criteria.executeQuery(cmisSession, false, cmisSession.getDefaultContext());
        for (QueryResult queryResult : iterable) {
            return (String) queryResult.getPropertyById(PropertyIds.OBJECT_ID).getFirstValue();
        }
        return null;
    }

    public void sollecitaApplication(Session cmisSession) {
        Criteria criteria = CriteriaFactory.createCriteria(JCONONFolderType.JCONON_CALL.queryName());
        criteria.add(Restrictions.inTree(competitionService.getCompetitionFolder().getString("id")));
        ItemIterable<QueryResult> bandi = criteria.executeQuery(cmisSession, false, cmisSession.getDefaultContext());

        for (QueryResult call : bandi.getPage(Integer.MAX_VALUE)) {
            BigInteger numGiorniSollecito = (BigInteger) call.getPropertyById(
                    JCONONPropertyIds.CALL_NUM_GIORNI_MAIL_SOLLECITO.value()).getFirstValue();
            if (numGiorniSollecito == null)
                numGiorniSollecito = new BigInteger("8");
            Calendar dataLimite = Calendar.getInstance();
            dataLimite.add(Calendar.DAY_OF_YEAR, numGiorniSollecito.intValue());

            Calendar dataFineDomande = (Calendar) call.getPropertyById(JCONONPropertyIds.CALL_DATA_FINE_INVIO_DOMANDE.value()).getFirstValue();
            if (dataFineDomande == null)
                continue;
            if (dataFineDomande.before(dataLimite) && dataFineDomande.after(Calendar.getInstance())) {
                sollecitaApplication(cmisSession, call, dataFineDomande, frontendUrlResolver.configuredUrl().orElse(null));
            }
        }
    }

    /**
     * Promemoria immediato alle domande ancora in bozza di un bando non scaduto (azione degli amministratori dal dettaglio
     * del bando): stessa email e notifica push del sollecito automatico. Restituisce quante email sono partite.
     */
    public int sollecitaApplication(Session cmisSession, String callId) {
        return sollecitaApplication(cmisSession, callId, null);
    }

    /**
     * Come sopra, con l'indirizzo del frontend per i link della mail (già verificato dal chiamante, vedi
     * FrontendUrlResolver); se null si usa frontend.urls, se manca anche quello la mail parte senza link.
     */
    public int sollecitaApplication(Session cmisSession, String callId, String frontendUrl) {
        Criteria criteria = CriteriaFactory.createCriteria(JCONONFolderType.JCONON_CALL.queryName());
        criteria.add(Restrictions.eq(PropertyIds.OBJECT_ID, callId));
        for (QueryResult call : criteria.executeQuery(cmisSession, false, cmisSession.getDefaultContext()).getPage(1)) {
            Calendar dataFineDomande = (Calendar) call.getPropertyById(JCONONPropertyIds.CALL_DATA_FINE_INVIO_DOMANDE.value()).getFirstValue();
            if (dataFineDomande == null || !dataFineDomande.after(Calendar.getInstance())) {
                throw new ClientMessageException("Il bando è scaduto: il promemoria si invia solo per i bandi aperti");
            }
            return sollecitaApplication(cmisSession, call, dataFineDomande,
                    Optional.ofNullable(frontendUrl).orElseGet(() -> frontendUrlResolver.configuredUrl().orElse(null)));
        }
        throw new ClientMessageException("Bando non trovato");
    }

    /** Email e notifica push di promemoria ai candidati con domanda in bozza del bando; restituisce quante email sono partite. */
    private int sollecitaApplication(Session cmisSession, QueryResult call, Calendar dataFineDomande, String frontendUrl) {
        int sent = 0;
        Criteria criteriaDomande = CriteriaFactory.createCriteria(JCONONFolderType.JCONON_APPLICATION.queryName());
        criteriaDomande.addColumn(JCONONPropertyIds.APPLICATION_USER.value());
        criteriaDomande.addColumn(JCONONPropertyIds.APPLICATION_NOME.value());
        criteriaDomande.addColumn(JCONONPropertyIds.APPLICATION_COGNOME.value());
        criteriaDomande.addColumn(JCONONPropertyIds.APPLICATION_EMAIL_COMUNICAZIONI.value());
        criteriaDomande.add(Restrictions.inFolder((String) call.getPropertyById(PropertyIds.OBJECT_ID).getFirstValue()));
        criteriaDomande.add(Restrictions.eq(JCONONPropertyIds.APPLICATION_STATO_DOMANDA.value(), ApplicationService.StatoDomanda.PROVVISORIA.getValue()));
        ItemIterable<QueryResult> domande = criteriaDomande.executeQuery(cmisSession, false, cmisSession.getDefaultContext());
        for (QueryResult application : domande.getPage(Integer.MAX_VALUE)) {
            EmailMessage message = new EmailMessage();
            List<String> emailList = new ArrayList<String>();
            try {
                CMISUser user = userService.loadUserForConfirm((String) application.getPropertyById(JCONONPropertyIds.APPLICATION_USER.value()).getFirstValue());
                if (Optional.ofNullable(call.<String>getPropertyValueById(JCONONPropertyIds.CALL_GROUP_CAN_SUBMIT_APPLICATION.value()))
                        .map(groupName -> user.getGroupsArray().contains(groupName))
                        .orElse(Boolean.TRUE)) {
                    // stesso promemoria come notifica push, per chi l'ha attivata (anche senza email)
                    pushNotificationService.notifyDeadline(user.getId(),
                            (String) call.getPropertyById(JCONONPropertyIds.CALL_CODICE.value()).getFirstValue(), dataFineDomande);
                    final String email = Optional.ofNullable(
                            application.<String>getPropertyValueById(JCONONPropertyIds.APPLICATION_EMAIL_COMUNICAZIONI.value())
                    ).orElse(user.getEmail());
                    if (user != null && email != null) {
                        emailList.add(email);
                        message.setRecipients(emailList);
                        message.setSubject(
                                i18NService.getLabel("subject-info", Locale.ITALY) +
                                        i18NService.getLabel("subject-reminder-domanda", Locale.ITALY,
                                                call.getPropertyById(JCONONPropertyIds.CALL_CODICE.value()).getFirstValue(),
                                                removeHtmlFromString((String) call.getPropertyById(JCONONPropertyIds.CALL_DESCRIZIONE.value()).getFirstValue()),
                                                new SimpleDateFormat("dd/MM/yyyy", Locale.ITALY).format(dataFineDomande.getTime())));
                        Map<String, Object> templateModel = new HashMap<String, Object>();
                        templateModel.put("call", call);
                        templateModel.put("folder", application);
                        templateModel.put("message", context.getBean("messageMethod", Locale.ITALY));
                        // link alla domanda, al bando, a "Le mie domande" e all'HelpDesk (vuoto se frontend.urls non è configurato)
                        templateModel.put("frontendUrl", frontendUrl);
                        templateModel.put("callId", call.getPropertyById(PropertyIds.OBJECT_ID).getFirstValue());
                        String body = Util.processTemplate(templateModel, "/pages/call/call.reminder.application.html.ftl");
                        message.setBody(body);
                        mailService.send(message);
                        sent++;
                        LOGGER.info("Spedita mail a {} per il bando {}", email, message.getSubject());
                    }
                }
            } catch (Exception e) {
                LOGGER.error("Cannot send email for scheduler reminder application for call", e);
            }
        }
        return sent;
    }

    /**
     * Comunicazione di riapertura dei termini: invia a tutti i candidati del bando (domande provvisorie e inviate) una
     * mail con la nuova scadenza, su richiesta del gestore (es. premi e borse dei Lincei riaperti). Il bando deve
     * essere ancora aperto. Restituisce il numero di indirizzi a cui è partita la mail.
     */
    public int notificaRiapertura(Session cmisSession, String callId) {
        final Folder call = (Folder) cmisSession.getObject(callId);
        final Calendar dataFineDomande = call.getPropertyValue(JCONONPropertyIds.CALL_DATA_FINE_INVIO_DOMANDE.value());
        if (dataFineDomande == null || dataFineDomande.before(Calendar.getInstance())) {
            throw new ClientMessageException("message.error.call.reopening.closed");
        }
        final Criteria criteriaDomande = CriteriaFactory.createCriteria(JCONONFolderType.JCONON_APPLICATION.queryName());
        criteriaDomande.addColumn(JCONONPropertyIds.APPLICATION_USER.value());
        criteriaDomande.addColumn(JCONONPropertyIds.APPLICATION_NOME.value());
        criteriaDomande.addColumn(JCONONPropertyIds.APPLICATION_COGNOME.value());
        criteriaDomande.addColumn(JCONONPropertyIds.APPLICATION_EMAIL_COMUNICAZIONI.value());
        criteriaDomande.add(Restrictions.inFolder(call.getId()));
        criteriaDomande.add(Restrictions.in(JCONONPropertyIds.APPLICATION_STATO_DOMANDA.value(),
                ApplicationService.StatoDomanda.PROVVISORIA.getValue(), ApplicationService.StatoDomanda.CONFERMATA.getValue()));
        final Set<String> sent = new HashSet<>();
        final String codice = call.getPropertyValue(JCONONPropertyIds.CALL_CODICE.value());
        final String subject = i18NService.getLabel("subject-info", Locale.ITALY) +
                i18NService.getLabel("subject-reopening-domanda", Locale.ITALY, codice,
                        removeHtmlFromString(call.getPropertyValue(JCONONPropertyIds.CALL_DESCRIZIONE.value())));
        for (QueryResult application : criteriaDomande.executeQuery(cmisSession, false, cmisSession.getDefaultContext())
                .getPage(Integer.MAX_VALUE)) {
            try {
                final CMISUser user = userService.loadUserForConfirm(application.getPropertyValueById(JCONONPropertyIds.APPLICATION_USER.value()));
                final String email = Optional.ofNullable(
                        application.<String>getPropertyValueById(JCONONPropertyIds.APPLICATION_EMAIL_COMUNICAZIONI.value())
                ).orElse(user == null ? null : user.getEmail());
                if (email == null || !sent.add(email.toLowerCase())) {
                    continue;
                }
                final Map<String, Object> templateModel = new HashMap<String, Object>();
                templateModel.put("call", call);
                templateModel.put("folder", application);
                templateModel.put("message", context.getBean("messageMethod", Locale.ITALY));
                final EmailMessage message = new EmailMessage();
                message.setRecipients(Collections.singletonList(email));
                message.setSubject(subject);
                message.setBody(Util.processTemplate(templateModel, "/pages/call/call.reopening.application.html.ftl"));
                mailService.send(message);
                LOGGER.info("Spedita mail di riapertura a {} per il bando {}", email, codice);
            } catch (Exception e) {
                LOGGER.error("Cannot send email for reopening of call {}", codice, e);
            }
        }
        return sent.size();
    }

    public void sollecitaProdotti(Session cmisSession) {
        Criteria criteria = CriteriaFactory.createCriteria(JCONONFolderType.JCONON_CALL.queryName());
        Criteria criteriaProfile = criteria.createCriteria(
                JCONONPolicyType.JCONON_CALL_ASPECT_PRODUCTS_AFTER_COMMISSION.queryName(),
                JCONONPolicyType.JCONON_CALL_ASPECT_PRODUCTS_AFTER_COMMISSION.queryName()
        );
        criteriaProfile.addJoinCriterion(Restrictions.eqProperty(
                criteria.prefix(PropertyIds.OBJECT_ID),
                criteriaProfile.prefix(PropertyIds.OBJECT_ID)));
        ItemIterable<QueryResult> bandi = criteria.executeQuery(cmisSession, false, cmisSession.getDefaultContext());
        for (QueryResult queryResult : bandi.getPage(Integer.MAX_VALUE)) {
            Calendar dataInizioCaricamento = queryResult.<Calendar>getPropertyValueById(JCONONPropertyIds.CALL_SELECTED_PRODUCT_START_DATE.value());
            Calendar dataFineCaricamento = queryResult.<Calendar>getPropertyValueById(JCONONPropertyIds.CALL_SELECTED_PRODUCT_END_DATE.value());
            if (dataFineCaricamento == null || dataInizioCaricamento == null)
                continue;
            Folder call = Optional.ofNullable(cmisSession.getObject(queryResult.<String>getPropertyValueById(PropertyIds.OBJECT_ID)))
                    .filter(Folder.class::isInstance)
                    .map(Folder.class::cast)
                    .orElseThrow(() -> new ClientMessageException("Object is not folder"));

            Calendar dataLimite = Calendar.getInstance();
            dataLimite.add(Calendar.DAY_OF_YEAR, 3);

            if (dataFineCaricamento.before(dataLimite) && dataFineCaricamento.after(Calendar.getInstance())) {
                Criteria criteriaDomande = CriteriaFactory.createCriteria(JCONONFolderType.JCONON_APPLICATION.queryName());
                criteriaDomande.add(Restrictions.inFolder((String) queryResult.getPropertyById(PropertyIds.OBJECT_ID).getFirstValue()));
                criteriaDomande.add(Restrictions.eq(JCONONPropertyIds.APPLICATION_STATO_DOMANDA.value(), ApplicationService.StatoDomanda.CONFERMATA.getValue()));
                criteriaDomande.add(Restrictions.isNull(JCONONPropertyIds.APPLICATION_ESCLUSIONE_RINUNCIA.value()));
                ItemIterable<QueryResult> domande = criteriaDomande.executeQuery(cmisSession, false, cmisSession.getDefaultContext());
                for (QueryResult queryResultDomande : domande.getPage(Integer.MAX_VALUE)) {
                    EmailMessage message = new EmailMessage();
                    List<String> emailList = new ArrayList<String>();
                    CMISUser user = userService.loadUserForConfirm((String) queryResultDomande.getPropertyById(JCONONPropertyIds.APPLICATION_USER.value()).getFirstValue());
                    final String email = Optional.ofNullable(
                            queryResult.<String>getPropertyValueById(JCONONPropertyIds.APPLICATION_EMAIL_COMUNICAZIONI.value())
                    ).orElse(user.getEmail());

                    if (Optional.ofNullable(call.<Boolean>getPropertyValue(JCONONPropertyIds.CALL_SELECTED_PRODUCT_ONLY_LIST.value())).orElse(Boolean.FALSE)) {
                        if (Optional.ofNullable(competitionService.findAttachmentId(
                                cmisSession,
                                queryResultDomande.getPropertyValueById(PropertyIds.OBJECT_ID),
                                JCONONDocumentType.JCONON_CVPEOPLE_ATTACHMENT_ELENCO_PRODOTTI_SCELTI))
                                .map(s -> cmisSession.getObject(s))
                                .map(cmisObject -> cmisObject.<Boolean>getPropertyValue(PropertyIds.IS_MAJOR_VERSION))
                                .orElse(Boolean.FALSE)) {
                            try {
                                if (user != null && email != null) {
                                    emailList.add(email);
                                    message.setRecipients(emailList);
                                    message.setSubject(i18NService.getLabel("subject-info", Locale.ITALY) + i18NService.getLabel("subject-reminder-selectedproducts-list", Locale.ITALY,
                                            queryResult.getPropertyById(JCONONPropertyIds.CALL_CODICE.value()).getFirstValue(),
                                            removeHtmlFromString((String) queryResult.getPropertyById(JCONONPropertyIds.CALL_DESCRIZIONE.value()).getFirstValue())));
                                    Map<String, Object> templateModel = new HashMap<String, Object>();
                                    templateModel.put("call", queryResult);
                                    templateModel.put("folder", queryResultDomande);
                                    templateModel.put("message", context.getBean("messageMethod", Locale.ITALY));
                                    String body = Util.processTemplate(templateModel, "/pages/call/call.reminder.selectedproducts.list.html.ftl");
                                    message.setBody(body);
                                    mailService.send(message);
                                    LOGGER.info("Spedita mail a {} per il bando {} con testo {}", email, message.getSubject(), body);
                                }
                            } catch (Exception e) {
                                LOGGER.error("Cannot send email for scheduler reminder application for call", e);
                            }
                        }
                    } else {
                        if (!Optional.ofNullable(competitionService.findAttachmentId(cmisSession, queryResultDomande.getPropertyValueById(PropertyIds.OBJECT_ID),
                                JCONONDocumentType.JCONON_ATTACHMENT_CURRICULUM_PROD_SCELTI_MULTIPLO)).isPresent()) {
                            try {
                                if (user != null && email != null) {
                                    emailList.add(email);
                                    message.setRecipients(emailList);
                                    message.setSubject(i18NService.getLabel("subject-info", Locale.ITALY) + i18NService.getLabel("subject-reminder-selectedproducts", Locale.ITALY,
                                            queryResult.getPropertyById(JCONONPropertyIds.CALL_CODICE.value()).getFirstValue(),
                                            removeHtmlFromString((String) queryResult.getPropertyById(JCONONPropertyIds.CALL_DESCRIZIONE.value()).getFirstValue())));
                                    Map<String, Object> templateModel = new HashMap<String, Object>();
                                    templateModel.put("call", queryResult);
                                    templateModel.put("folder", queryResultDomande);
                                    templateModel.put("message", context.getBean("messageMethod", Locale.ITALY));
                                    String body = Util.processTemplate(templateModel, "/pages/call/call.reminder.selectedproducts.html.ftl");
                                    message.setBody(body);
                                    mailService.send(message);
                                    LOGGER.info("Spedita mail a {} per il bando {} con testo {}", email, message.getSubject(), body);
                                }
                            } catch (Exception e) {
                                LOGGER.error("Cannot send email for scheduler reminder application for call", e);
                            }
                        }
                    }
                }
            }
        }
    }

    private String removeHtmlFromString(String stringWithHtml) {
        if (stringWithHtml == null) return null;
        return stringWithHtml
                .replace("&rsquo;", "'")
                .replace("&amp;", "'")
                .replaceAll("\\<.*?>", "")
                .replaceAll("\\&.*?\\;", "")
                .replace("\r\n", " ")
                .replace("\r", " ")
                .replace("\n", " ");
    }

    public String getCodiceBando(Folder call) {
        return call.getProperty(JCONONPropertyIds.CALL_CODICE.value()).getValueAsString();
    }

    public String getCodiceBandoTruncated(Folder call) {
        String codiceBando = getCodiceBando(call);
        if (codiceBando.length() > 12)
            codiceBando = codiceBando.substring(0, 12);
        return codiceBando.trim();
    }

    private String createGroupCommissioneName(Folder call) {
        String codiceBando = getCodiceBandoTruncated(call);
        return "COMMISSIONE_".concat(codiceBando).concat("_").concat(call.getId());
    }

    private String createGroupRdPName(Folder call) {
        String codiceBando = getCodiceBandoTruncated(call);
        return "RDP_".concat(codiceBando).concat("_").concat(call.getId());
    }

    public String getCallGroupRdPName(Folder call) {
        return call.getProperty(JCONONPropertyIds.CALL_RDP.value()).getValueAsString();
    }

    public String getCallGroupCommissioneName(Folder call) {
        return call.getProperty(JCONONPropertyIds.CALL_COMMISSIONE.value()).getValueAsString();
    }

    public List<String> getGroupsCallToApplication(Folder call) {
        List<String> results = new ArrayList<String>();
        results.add("GROUP_" + call.getProperty(JCONONPropertyIds.CALL_COMMISSIONE.value()).getValueAsString());
        Folder macroCall = competitionService.getMacroCall(cmisService.createAdminSession(), call);
        if (macroCall != null) {
            results.add("GROUP_" + macroCall.getProperty(JCONONPropertyIds.CALL_COMMISSIONE.value()).getValueAsString());
        }
        return results;
    }

    public boolean isBandoInCorso(Folder call) {
        Calendar dtPubblBando = call.getPropertyValue(JCONONPropertyIds.CALL_DATA_INIZIO_INVIO_DOMANDE.value());
        Calendar dtScadenzaBando = call.getPropertyValue(JCONONPropertyIds.CALL_DATA_FINE_INVIO_DOMANDE.value());
        Calendar currDate = new GregorianCalendar();
        Boolean isBandoInCorso = Boolean.FALSE;
        if (dtScadenzaBando == null && dtPubblBando != null && dtPubblBando.before(currDate))
            isBandoInCorso = Boolean.TRUE;
        if (dtScadenzaBando != null && dtPubblBando != null && dtPubblBando.before(currDate) && dtScadenzaBando.after(currDate))
            isBandoInCorso = Boolean.TRUE;
        return isBandoInCorso;
    }

    /**
     * Invio della domanda: bando iniziato e non scaduto da più dei minuti di tolleranza, concessi a chi sta
     * completando la domanda alla scadenza.
     */
    public boolean isInvioConsentito(Folder call, int tolleranzaMinuti) {
        final Calendar inizio = call.getPropertyValue(JCONONPropertyIds.CALL_DATA_INIZIO_INVIO_DOMANDE.value());
        final Calendar fine = call.getPropertyValue(JCONONPropertyIds.CALL_DATA_FINE_INVIO_DOMANDE.value());
        final Calendar adesso = new GregorianCalendar();
        if (inizio == null || !inizio.before(adesso)) {
            return false;
        }
        if (fine == null) {
            return true;
        }
        final Calendar limite = (Calendar) fine.clone();
        limite.add(Calendar.MINUTE, tolleranzaMinuti);
        return adesso.before(limite);
    }

    public boolean isBandoFuturo(Folder call) {
        return Optional.ofNullable(call.getPropertyValue(JCONONPropertyIds.CALL_DATA_INIZIO_INVIO_DOMANDE.value()))
                .filter(Calendar.class::isInstance)
                .map(Calendar.class::cast)
                .map(calendar -> calendar.after(new GregorianCalendar()))
                .orElse(Boolean.FALSE);
    }

    public void isBandoInCorso(Folder call, CMISUser loginUser) {
        if (!isBandoInCorso(call) && !loginUser.isAdmin())
            throw new ClientMessageException("message.error.bando.scaduto");
    }


    private void moveCall(Session cmisSession, GregorianCalendar dataInizioInvioDomande, Folder call) {
        String year = String.valueOf(dataInizioInvioDomande.get(Calendar.YEAR));
        String month = String.valueOf(dataInizioInvioDomande.get(Calendar.MONTH) + 1);
        Folder folderYear = folderService.createFolderFromPath(cmisSession, competitionService.getCompetitionFolder().getString("path"), year);
        Folder folderMonth = folderService.createFolderFromPath(cmisSession, folderYear.getPath(), month);
        Folder callFolder = ((Folder) cmisSession.getObject(call.getId()));

        Criteria criteria = CriteriaFactory.createCriteria(JCONONFolderType.JCONON_APPLICATION.queryName());
        if (Boolean.valueOf(env.getProperty(EnvParameter.QUERY_INDEX_ENABLE, "true")))
            criteria.add(Restrictions.inTree(call.getId()));
        else
            criteria.add(Restrictions.inFolder(call.getId()));
        ItemIterable<QueryResult> applications = criteria.executeQuery(cmisSession, false, cmisSession.getDefaultContext());
        if (applications.getTotalNumItems() == 0 && !folderMonth.getId().equals(callFolder.getParentId())) {
            callFolder.move(new ObjectIdImpl(callFolder.getParentId()), folderMonth);
        }
    }

    public boolean isAlphaNumeric(String s) {
        String pattern = "^[a-zA-Z0-9.,\\\\'-]+(?: [a-zA-Z0-9.,\\\\'-]+)*$";
        return s.matches(pattern);
    }

    private boolean existsProvvedimentoProrogaTermini(Session cmisSession, Folder call) {
        Criteria criteria = CriteriaFactory.createCriteria(JCONONDocumentType.JCONON_ATTACHMENT_CALL_ABSTRACT.queryName());
        criteria.add(Restrictions.inFolder(call.getId()));
        ItemIterable<QueryResult> attachments = criteria.executeQuery(cmisSession, false, cmisSession.getDefaultContext());
        for (QueryResult queryResult : attachments) {
            if (queryResult.getPropertyById(PropertyIds.SECONDARY_OBJECT_TYPE_IDS).getValues().contains(JCONONPolicyType.JCONON_ATTACHMENT_PROROGATION.value()))
                return true;
        }
        return false;
    }

    private static final String JCONON_CALL_NAMESPACE = "http://www.cnr.it/model/jconon_call/cmis";

    private boolean isEditableProperty(Property<?> property) {
        return !property.getDefinition().isInherited()
                || property.getDefinition().getLocalNamespace().equalsIgnoreCase(JCONON_CALL_NAMESPACE);
    }

    @Autowired
    @org.springframework.context.annotation.Lazy
    private it.cnr.si.cool.jconon.repository.CommonRepository commonRepositoryForSedi;

    private static final String CALL_SEDE_ID = "jconon_call:sede_id";

    /**
     * Sede di lavoro prescelta (come il widget ui.gestorisedi del legacy): obbligatoria tranne che per amministratori e
     * gruppo CONCORSI e, per i gestori limitati ad alcune sedi, tra quelle abilitate per la tipologia di bando. Resta
     * ammessa la sede già presente sul bando, anche se non è più tra quelle abilitate.
     */
    @org.springframework.beans.factory.annotation.Value("${call.sede-id.required:true}")
    private boolean sedeIdRequired;

    private void checkSedeId(Session cmisSession, BindingSession bindingSession, String userId, Map<String, Object> properties) {
        // installazioni senza sedi Siper (es. Lincei): call.sede-id.required=false
        if (!sedeIdRequired) {
            return;
        }
        final CMISUser user = userService.loadUserForConfirm(userId);
        if (user == null || user.isAdmin() || isMemberOfConcorsiGroup(user) || properties.get(PropertyIds.OBJECT_TYPE_ID).equals(JCONONFolderType.JCONON_CALL_EMPLOYEES.value())) {
            return;
        }
        final String sedeId = Optional.ofNullable(properties.get(CALL_SEDE_ID)).map(String::valueOf).map(String::trim)
                .filter(s -> !s.isEmpty() && !s.equalsIgnoreCase("null")).orElse(null);
        if (sedeId == null) {
            throw new ClientMessageException("message.error.call.sede.required");
        }
        final Optional<Folder> existing = Optional.ofNullable(properties.get(PropertyIds.OBJECT_ID))
                .map(id -> (Folder) cmisSession.getObject(String.valueOf(id)));
        if (existing.map(call -> sedeId.equals(call.<String>getPropertyValue(CALL_SEDE_ID))).orElse(Boolean.FALSE)) {
            return;
        }
        final String callType = Optional.ofNullable(properties.get(PropertyIds.OBJECT_TYPE_ID)).map(String::valueOf)
                .orElseGet(() -> existing.map(call -> call.getType().getId()).orElse(null));
        final List<it.cnr.si.cool.jconon.dto.SiperSede> enabled = Optional.ofNullable(
                commonRepositoryForSedi.getManagersCall(userId, user, bindingSession))
                .map(managers -> managers.get(callType)).orElse(Collections.emptyList());
        if (!enabled.isEmpty() && enabled.stream().noneMatch(sede -> sedeId.equals(sede.getSedeId()))) {
            throw new ClientMessageException("message.error.call.sede.not.enabled");
        }
    }

    public Folder save(Session cmisSession, BindingSession bindingSession, String contextURL, Locale locale, String userId,
                       Map<String, Object> properties, Map<String, Object> aspectProperties) {
        Folder call;
        properties.putAll(aspectProperties);
        // codice ripulito dagli spazi; senza codice (es. salvataggio di una sezione che non lo invia) il nome della
        // cartella diventerebbe "BANDO null": prima String.valueOf(null) dava "null" e il controllo sotto non scattava
        final String codiceBando = Optional.ofNullable(properties.get(JCONONPropertyIds.CALL_CODICE.value()))
                .map(String::valueOf)
                .map(String::trim)
                .filter(codice -> !codice.isEmpty())
                .orElse(null);
        properties.put(JCONONPropertyIds.CALL_CODICE.value(), codiceBando);

        /**
         * Verifico inizialmente se sto in creazione del Bando
         */
        if (codiceBando == null)
            throw new ClientMessageException("message.error.required.codice");

        if (!isAlphaNumeric(codiceBando)) {
            throw new ClientMessageException("message.error.codice.not.valid");
        }
        checkSedeId(cmisSession, bindingSession, userId, properties);
        String name = Optional.ofNullable(i18NService.getLabel("call.name", locale)).orElse("").concat(codiceBando);
        if (properties.get(JCONONPropertyIds.CALL_SEDE.value()) != null)
            name = name.concat(" - ").
                    concat(properties.get(JCONONPropertyIds.CALL_SEDE.value()).toString());
        properties.put(PropertyIds.NAME, folderService.integrityChecker(name));
        if (properties.get(PropertyIds.OBJECT_ID) == null) {
            properties.put(JCONONPropertyIds.CALL_DATA_INIZIO_INVIO_DOMANDE.value(), properties.get(JCONONPropertyIds.CALL_DATA_INIZIO_INVIO_DOMANDE_INITIAL.value()));
            properties.put(JCONONPropertyIds.CALL_DATA_FINE_INVIO_DOMANDE.value(), properties.get(JCONONPropertyIds.CALL_DATA_FINE_INVIO_DOMANDE_INITIAL.value()));
        }
        GregorianCalendar dataInizioInvioDomande = (GregorianCalendar) properties.get(JCONONPropertyIds.CALL_DATA_INIZIO_INVIO_DOMANDE.value());
        Map<String, Object> otherProperties = new HashMap<String, Object>();
        if (properties.get(PropertyIds.OBJECT_ID) == null) {
            try {
                if (properties.get(PropertyIds.PARENT_ID) == null)
                    properties.put(PropertyIds.PARENT_ID, competitionService.getCompetitionFolder().get("id"));
                call = (Folder) cmisSession.getObject(
                        cmisSession.createFolder(properties, new ObjectIdImpl((String) properties.get(PropertyIds.PARENT_ID))));
                aclService.setInheritedPermission(bindingSession, call.getProperty(CoolPropertyIds.ALFCMIS_NODEREF.value()).getValueAsString(), false);
                if (dataInizioInvioDomande != null && properties.get(PropertyIds.PARENT_ID) == null) {
                    moveCall(cmisSession, dataInizioInvioDomande, call);
                }
                cacheRepository.evictManagersCalls(userId);
            } catch (CmisContentAlreadyExistsException _ex) {
                throw new ClientMessageException("message.error.call.already.exists");
            }
        } else {
            call = (Folder) cmisSession.getObject((String) properties.get(PropertyIds.OBJECT_ID));
            if (!call.<Boolean>getPropertyValue(JCONONPropertyIds.CALL_PUBBLICATO.value())) {
                properties.put(JCONONPropertyIds.CALL_DATA_INIZIO_INVIO_DOMANDE.value(), properties.get(JCONONPropertyIds.CALL_DATA_INIZIO_INVIO_DOMANDE_INITIAL.value()));
                properties.put(JCONONPropertyIds.CALL_DATA_FINE_INVIO_DOMANDE.value(), properties.get(JCONONPropertyIds.CALL_DATA_FINE_INVIO_DOMANDE_INITIAL.value()));
            }
            CMISUser user = userService.loadUserForConfirm(userId);
            if ((Boolean) call.getPropertyValue(JCONONPropertyIds.CALL_PUBBLICATO.value()) && !(user.isAdmin() || isMemberOfConcorsiGroup(user))) {
                if (!existsProvvedimentoProrogaTermini(cmisSession, call)) {
                    /**
                     * Controllo cosa è cambiato nel bando
                     */
                    Set<String> keysCallChanged = changedKeysCall(call.getProperties()
                            .stream()
                            .filter(this::isEditableProperty)
                            .collect(
                                    HashMap::new,
                                    (m, e) -> m.put(e.getId(), e.getValue()),
                                    HashMap::putAll
                            ), properties);
                    if (!keysCallChanged.isEmpty()) {
                        LOGGER.warn("Cannot modify this properties {} of call", keysCallChanged);
                        throw new ClientMessageException("message.error.call.cannnot.modify");
                    }
                }
            }
            /**
             * Controllo se è attivo l'aspect winner e se devo intervenire sui permessi per i vincitori
             */
            if (call.<List<String>>getPropertyValue(PropertyIds.SECONDARY_OBJECT_TYPE_IDS).contains(JCONONPolicyType.JCONON_CALL_ASPECT_WINNER.value())) {
                Boolean activeOldValue = call.<Boolean>getPropertyValue(JCONONPropertyIds.CALL_WINNER_ACTIVE.value());
                Boolean activeNewValue = Optional.ofNullable(properties.get(JCONONPropertyIds.CALL_WINNER_ACTIVE.value()))
                        .filter(Boolean.class::isInstance)
                        .map(Boolean.class::cast)
                        .orElse(Boolean.FALSE);
                if (!activeOldValue.equals(activeNewValue)) {
                    Criteria criteriaDomande = CriteriaFactory.createCriteria(JCONONFolderType.JCONON_APPLICATION.queryName());
                    criteriaDomande.add(Restrictions.inFolder(call.getId()));
                    criteriaDomande.add(Restrictions.eq(JCONONPropertyIds.APPLICATION_ESITO_CALL.value(), "V"));
                    criteriaDomande.add(Restrictions.eq(JCONONPropertyIds.APPLICATION_STATO_DOMANDA.value(), ApplicationService.StatoDomanda.CONFERMATA.getValue()));
                    criteriaDomande.add(Restrictions.isNull(JCONONPropertyIds.APPLICATION_ESCLUSIONE_RINUNCIA.value()));
                    ItemIterable<QueryResult> domande = criteriaDomande.executeQuery(cmisSession, false, cmisSession.getDefaultContext());
                    for (QueryResult application : domande.getPage(Integer.MAX_VALUE)) {
                        if (activeNewValue) {
                            aclService.addAcl(cmisService.getAdminSession(),
                                    application.<String>getPropertyValueById(CoolPropertyIds.ALFCMIS_NODEREF.value()),
                                    Collections.singletonMap(application.<String>getPropertyValueById(JCONONPropertyIds.APPLICATION_USER.value()), ACLType.Contributor)
                            );
                        } else {
                            aclService.removeAcl(cmisService.getAdminSession(),
                                    application.<String>getPropertyValueById(CoolPropertyIds.ALFCMIS_NODEREF.value()),
                                    Collections.singletonMap(application.<String>getPropertyValueById(JCONONPropertyIds.APPLICATION_USER.value()), ACLType.Contributor)
                            );
                        }
                    }
                }
            }
            call.updateProperties(properties, true);
            if (!call.getParentId().equals(properties.get(PropertyIds.PARENT_ID)) && properties.get(PropertyIds.PARENT_ID) != null)
                call.move(call.getFolderParent(), new ObjectIdImpl((String) properties.get(PropertyIds.PARENT_ID)));
        }
        otherProperties.put(JCONONPropertyIds.CALL_HAS_MACRO_CALL.value(), cmisSession.getObject(call.getParentId()).getType().getId().equals(call.getType().getId()));
        List<Object> secondaryTypes = call.getProperty(PropertyIds.SECONDARY_OBJECT_TYPE_IDS).getValues();
        if (!typeService.hasSecondaryType(call, JCONONPolicyType.JCONON_MACRO_CALL.value())) {
            secondaryTypes.add(JCONONPolicyType.JCONON_CALL_SUBMIT_APPLICATION.value());
        } else {
            secondaryTypes.remove(JCONONPolicyType.JCONON_CALL_SUBMIT_APPLICATION.value());
        }
        otherProperties.put(PropertyIds.SECONDARY_OBJECT_TYPE_IDS, secondaryTypes);
        call.updateProperties(otherProperties);
        creaGruppoRdP(call, userId);

        Map<String, ACLType> aces = new HashMap<String, ACLType>();
        aces.put(JcononGroups.CONCORSI.group(), ACLType.Coordinator);
        aclService.addAcl(bindingSession, call.getProperty(CoolPropertyIds.ALFCMIS_NODEREF.value()).getValueAsString(), aces);
        return call;
    }


    public Set<String> changedKeysCall(Map<String, Object> oldMap, Map<String, Object> newMap) {
        List<String> whiteListProperties = Arrays.asList(
                JCONONPropertyIds.CALL_WINNER_ACTIVE.value(),
                JCONONPropertyIds.CALL_WINNER_ELENCO_FILE.value(),
                JCONONPropertyIds.CALL_NUM_GIORNI_MAIL_SOLLECITO.value(),
                JCONONPropertyIds.CALL_BLOCCO_INVIO_DOMANDE.value(),
                JCONONPropertyIds.CALL_BLOCCO_INVIO_DOMANDE_MESSAGE.value(),
                JCONONPropertyIds.CALL_GROUP_CAN_SUBMIT_APPLICATION.value(),

                JCONONPropertyIds.CALL_PUNTEGGIO_1.value(),
                JCONONPropertyIds.CALL_PUNTEGGIO_1_MIN.value(),
                JCONONPropertyIds.CALL_PUNTEGGIO_1_LIMITE.value(),
                JCONONPropertyIds.CALL_PUNTEGGIO_2.value(),
                JCONONPropertyIds.CALL_PUNTEGGIO_2_MIN.value(),
                JCONONPropertyIds.CALL_PUNTEGGIO_2_LIMITE.value(),
                JCONONPropertyIds.CALL_PUNTEGGIO_3.value(),
                JCONONPropertyIds.CALL_PUNTEGGIO_3_MIN.value(),
                JCONONPropertyIds.CALL_PUNTEGGIO_3_LIMITE.value(),
                JCONONPropertyIds.CALL_PUNTEGGIO_4.value(),
                JCONONPropertyIds.CALL_PUNTEGGIO_4_MIN.value(),
                JCONONPropertyIds.CALL_PUNTEGGIO_4_LIMITE.value(),
                JCONONPropertyIds.CALL_PUNTEGGIO_5.value(),
                JCONONPropertyIds.CALL_PUNTEGGIO_5_MIN.value(),
                JCONONPropertyIds.CALL_PUNTEGGIO_5_LIMITE.value(),
                JCONONPropertyIds.CALL_PUNTEGGIO_6.value(),
                JCONONPropertyIds.CALL_PUNTEGGIO_6_MIN.value(),
                JCONONPropertyIds.CALL_PUNTEGGIO_6_LIMITE.value(),
                JCONONPropertyIds.CALL_PUNTEGGIO_7.value(),
                JCONONPropertyIds.CALL_PUNTEGGIO_7_MIN.value(),
                JCONONPropertyIds.CALL_PUNTEGGIO_7_LIMITE.value()
        );
        return oldMap.keySet().stream()
                .filter(newMap::containsKey)
                .filter(key -> {
                    Object oldVal = oldMap.get(key);
                    Object newVal = newMap.get(key);
                    return !Utility.valuesEqual(oldVal, newVal);
                })
                .filter(key -> {
                    return !whiteListProperties.contains(key);
                })
                .collect(Collectors.toSet());
    }

    public void delete(Session cmisSession, String contextURL, String objectId,
                       String objectTypeId, String userId) {
        Folder call = (Folder) cmisSession.getObject(objectId);
        CMISUser user = userService.loadUserForConfirm(userId);
        if ((Boolean) call.getPropertyValue(JCONONPropertyIds.CALL_PUBBLICATO.value()) && isBandoInCorso(call) && !(user.isAdmin() || isMemberOfConcorsiGroup(user))) {
            throw new ClientMessageException("message.error.call.cannnot.modify");
        }
        if (Optional.ofNullable(call)
                .map(folder -> folder.getDescendants(2))
                .map(cmisObjects -> {
                    return cmisObjects
                            .stream()
                            .map(Tree::getItem)
                            .filter(fileableCmisObject -> fileableCmisObject.getType().getId().equals(JCONONFolderType.JCONON_APPLICATION.value()))
                            .filter(fileableCmisObject -> !fileableCmisObject.getPropertyValue(JCONONPropertyIds.APPLICATION_STATO_DOMANDA.value())
                                    .equals(ApplicationService.StatoDomanda.INIZIALE.getValue()))
                            .findAny().isPresent();
                }).orElse(Boolean.FALSE)) {
            throw new ClientMessageException("message.error.call.cannot.delete");
        }
        if (LOGGER.isDebugEnabled())
            LOGGER.debug("Try to delete :" + objectId);
        call.deleteTree(true, UnfileObject.DELETE, true);
        cacheRepository.evictManagersCalls(userId);
    }

    protected boolean isCallAttachmentPresent(Session cmisSession, Folder source, JCONONDocumentType documentType) {
        Criteria criteria = CriteriaFactory.createCriteria(documentType.queryName());
        criteria.add(Restrictions.inFolder(source.getId()));
        return criteria.executeQuery(cmisSession, false, cmisSession.getDefaultContext()).getTotalNumItems() != 0;
    }

    private void addACL(String principal, ACLType aclType, String nodeRef) {
        Map<String, ACLType> aces = new HashMap<String, ACLType>();
        aces.put(principal, aclType);
        aclService.addAcl(cmisService.getAdminSession(), nodeRef, aces);
    }

    private void addContibutorCommission(String groupName, String nodeRefCall) {
        addACL("GROUP_" + groupName, ACLType.Contributor, nodeRefCall);
    }

    private void addCoordinatorRdp(String groupName, String nodeRefCall) {
        addACL("GROUP_" + groupName, ACLType.Coordinator, nodeRefCall);
    }

    protected void creaGruppoRdP(final Folder call, String userId) {
        if (call.getPropertyValue(JCONONPropertyIds.CALL_RDP.value()) != null)
            return;
        //Creazione del gruppo per i Responsabili del Procedimento
        final String groupRdPName = createGroupRdPName(call);
        try {
            String link = cmisService.getBaseURL().concat("service/cnr/groups/group");
            UrlBuilder url = new UrlBuilder(link);
            Response response = CmisBindingsHelper.getHttpInvoker(
                    cmisService.getAdminSession()).invokePOST(url, MimeTypes.JSON.mimetype(),
                    new Output() {
                        @Override
                        public void write(OutputStream out) throws Exception {
                            String groupJson = "{";
                            groupJson = groupJson.concat("\"parent_group_name\":\"" + JcononGroups.RDP_CONCORSO.group() + "\",");
                            groupJson = groupJson.concat("\"group_name\":\"" + groupRdPName + "\",");
                            groupJson = groupJson.concat("\"display_name\":\"" + "RESPONSABILI BANDO [".concat(call.getPropertyValue(JCONONPropertyIds.CALL_CODICE.value())) + "]\",");
                            groupJson = groupJson.concat("\"zones\":[\"AUTH.ALF\",\"APP.DEFAULT\"]");
                            groupJson = groupJson.concat("}");
                            out.write(groupJson.getBytes());
                        }
                    }, cmisService.getAdminSession());
            JSONObject jsonObject = new JSONObject(StringUtil.convertStreamToString(response.getStream()));
            String nodeRefRdP = jsonObject.optString("nodeRef");
            if (nodeRefRdP == "")
                return;
            /**
             * Aggiorno il bando con il NodeRef del gruppo rdp
             */
            Map<String, Object> propertiesRdP = new HashMap<String, Object>();
            propertiesRdP.put(JCONONPropertyIds.CALL_RDP.value(), groupRdPName);
            call.updateProperties(propertiesRdP, true);
            /**
             * Il Gruppo dei responsabili del procedimento deve avere il controllo completo sul bando
             */
            addCoordinatorRdp(groupRdPName, call.getProperty(CoolPropertyIds.ALFCMIS_NODEREF.value()).getValueAsString());
            Map<String, ACLType> acesGroup = new HashMap<String, ACLType>();
            acesGroup.put(userId, ACLType.FullControl);
            acesGroup.put(JcononGroups.CONCORSI.group(), ACLType.FullControl);
            if (call.getType().getId().equalsIgnoreCase(JCONONFolderType.JCONON_CALL_TDET_PNRR.value())) {
                acesGroup.put(JcononGroups.GESTORI_TDET_PNRR.group(), ACLType.FullControl);
            }
            if (call.getType().getId().equalsIgnoreCase(JCONONFolderType.JCONON_CALL_BSTD.value())) {
                acesGroup.put(JcononGroups.GESTORI_BORSE_DI_STUDIO.group(), ACLType.FullControl);
                groupService.addAuthority(cmisService.getAdminSession(), String.format("GROUP_%s", groupRdPName), JcononGroups.GESTORI_BORSE_DI_STUDIO.group());
            }
            aclService.addAcl(cmisService.getAdminSession(), nodeRefRdP, acesGroup);
        } catch (Exception e) {
            LOGGER.error("ACL error", e);
        }
    }

    private void creaGruppoCommissione(final Folder call, String userId) {
        if (call.getPropertyValue(JCONONPropertyIds.CALL_COMMISSIONE.value()) != null)
            return;
        //Creazione del gruppo per la commissione di Concorso
        final String groupRdPName = getCallGroupRdPName(call);
        final String groupCommissioneName = createGroupCommissioneName(call);
        try {
            String link = cmisService.getBaseURL().concat("service/cnr/groups/group");
            UrlBuilder url = new UrlBuilder(link);
            Response response = CmisBindingsHelper.getHttpInvoker(
                    cmisService.getAdminSession()).invokePOST(url, MimeTypes.JSON.mimetype(),
                    new Output() {
                        @Override
                        public void write(OutputStream out) throws Exception {
                            String groupJson = "{";
                            groupJson = groupJson.concat("\"parent_group_name\":\"" + JcononGroups.COMMISSIONI_CONCORSO.group() + "\",");
                            groupJson = groupJson.concat("\"group_name\":\"" + groupCommissioneName + "\",");
                            groupJson = groupJson.concat("\"display_name\":\"" + "COMMISSIONE BANDO [".concat(call.getPropertyValue(JCONONPropertyIds.CALL_CODICE.value())) + "]\",");
                            groupJson = groupJson.concat("\"zones\":[\"AUTH.ALF\",\"APP.DEFAULT\"]");
                            groupJson = groupJson.concat("}");
                            out.write(groupJson.getBytes());
                        }
                    }, cmisService.getAdminSession());
            JSONObject jsonObject = new JSONObject(StringUtil.convertStreamToString(response.getStream()));
            String nodeRef = jsonObject.optString("nodeRef");
            if (nodeRef == "")
                return;

            /**
             * Aggiorno il bando con il NodeRef del gruppo commissione
             */
            Map<String, Object> propertiesCommissione = new HashMap<String, Object>();
            propertiesCommissione.put(JCONONPropertyIds.CALL_COMMISSIONE.value(), groupCommissioneName);
            call.updateProperties(propertiesCommissione, true);
            /**
             * Il Gruppo della Commissione deve avere il ruolo di contributor sul bando
             */
            addContibutorCommission(groupCommissioneName, call.getProperty(CoolPropertyIds.ALFCMIS_NODEREF.value()).getValueAsString());
            Map<String, ACLType> acesGroup = new HashMap<String, ACLType>();
            acesGroup.put(JcononGroups.CONCORSI.group(), ACLType.FullControl);
            acesGroup.put("GROUP_" + groupRdPName, ACLType.FullControl);
            aclService.addAcl(cmisService.getAdminSession(), nodeRef, acesGroup);
        } catch (Exception e) {
            LOGGER.error("ACL error", e);
        }
    }

    public boolean isMemberOfConcorsiGroup(CMISUser user) {
        return user.getGroups()
                .stream()
                .map(CMISGroup::getGroup_name)
                .anyMatch(s -> s.equalsIgnoreCase(JcononGroups.CONCORSI.group()));
    }

    public boolean isMemberOfJcononGroup(CMISUser user, JcononGroups jcononGroups) {
        return user.getGroups()
                .stream()
                .map(CMISGroup::getGroup_name)
                .anyMatch(s -> s.equalsIgnoreCase(jcononGroups.group()));
    }

    public boolean isMemberOfRDPGroup(CMISUser user, Folder call) {
        return user.getGroups()
                .stream()
                .map(CMISGroup::getGroup_name)
                .anyMatch(s -> s.equalsIgnoreCase("GROUP_" + getCallGroupRdPName(call)) ||
                        s.equalsIgnoreCase(GROUP_CONCORSI_RDP));
    }

    public boolean isMemberOfCommissioneGroup(CMISUser user, Folder call) {
        return user.getGroups()
                .stream()
                .map(CMISGroup::getGroup_name)
                .anyMatch(s -> s.equalsIgnoreCase("GROUP_" + getCallGroupCommissioneName(call)) ||
                        s.equalsIgnoreCase(GROUP_CONCORSI_COMMISSIONE));
    }

    public Folder publish(Session cmisSession, BindingSession currentBindingSession, String userId, String objectId, boolean publish,
                          String contextURL, Locale locale) {
        final Folder call = (Folder) cmisSession.getObject(objectId);
        CMISUser user = userService.loadUserForConfirm(userId);
        if (!(user.isAdmin() || isMemberOfConcorsiGroup(user) || isMemberOfRDPGroup(user, call) ||call.getPropertyValue(PropertyIds.CREATED_BY).equals(userId)))
            throw new ClientMessageException("message.error.call.cannot.publish");

        Map<String, ACLType> aces = new HashMap<String, ACLType>();
        aces.put(JcononGroups.EVERYONE.group(), ACLType.Consumer);
        GregorianCalendar dataInizioInvioDomande = call.getPropertyValue(JCONONPropertyIds.CALL_DATA_INIZIO_INVIO_DOMANDE.value());
        if (!publish && !(user.isAdmin() || isMemberOfConcorsiGroup(user))) {
            if (!dataInizioInvioDomande.after(Calendar.getInstance()) && getApplicationConfirmed(cmisService.createAdminSession(), call).getTotalNumItems() > 0)
                throw new ClientMessageException("message.error.call.cannot.publish");
        }
        if (JCONONPolicyType.isIncomplete(call))
            throw new ClientMessageException("message.error.call.incomplete");

        if (call.getType().getId().equalsIgnoreCase(JCONONFolderType.JCONON_CALL_MOBILITY.value()) ||
                call.getType().getId().equalsIgnoreCase(JCONONFolderType.JCONON_CALL_MOBILITY_OPEN.value())||
                call.getType().getId().equalsIgnoreCase(JCONONFolderType.JCONON_CALL_COMANDO_DISTACCO.value())) {
            if (!isCallAttachmentPresent(cmisSession, call, JCONONDocumentType.JCONON_ATTACHMENT_CALL_MOBILITY)) {
                throw new ClientMessageException("message.error.call.mobility.incomplete.attachment");
            }
        } else if (call.getType().getId().equalsIgnoreCase(JCONONFolderType.JCONON_CALL_MAN_INTESESSE.value())) {
            if (!isCallAttachmentPresent(cmisSession, call, JCONONDocumentType.JCONON_ATTACHMENT_CALL_MANIFESTAZIONE_INTERESSE)) {
                throw new ClientMessageException("message.error.call.man.intesse.incomplete.attachment");
            }
        } else {
            if (!isCallAttachmentPresent(cmisSession, call, JCONONDocumentType.JCONON_ATTACHMENT_CALL_IT))
                throw new ClientMessageException("message.error.call.incomplete.attachment");
        }
        if (dataInizioInvioDomande != null && call.getParentId().equals(competitionService.getCompetitionFolder().get("id"))) {
            moveCall(cmisSession, dataInizioInvioDomande, call);
        }
        if (publish &&
                (call.<List<String>>getPropertyValue(JCONONPropertyIds.CALL_ELENCO_SEZIONI_DOMANDA.value())
                .stream()
                .anyMatch(s -> s.equalsIgnoreCase("affix_tabDichiarazioni")) &&
                Optional.ofNullable(call.<List<String>>getPropertyValue(JCONONPropertyIds.CALL_ELENCO_ASPECTS.value())).map(List::isEmpty).orElse(Boolean.TRUE))  ||
                (call.<List<String>>getPropertyValue(JCONONPropertyIds.CALL_ELENCO_SEZIONI_DOMANDA.value())
                        .stream()
                        .noneMatch(s -> s.equalsIgnoreCase("affix_tabDichiarazioni")) &&
                        Optional.ofNullable(call.<List<String>>getPropertyValue(JCONONPropertyIds.CALL_ELENCO_ASPECTS.value())).map(strings -> !strings.isEmpty()).orElse(Boolean.FALSE))
        ) {
            throw new ClientMessageException("message.error.call.incomplete.section.affix_tabDichiarazioni");
        }
        if (publish && call.<List<String>>getPropertyValue(JCONONPropertyIds.CALL_ELENCO_SEZIONI_DOMANDA.value())
                .stream()
                .anyMatch(s -> s.equalsIgnoreCase("affix_tabUlterioriDati")) &&
                Optional.ofNullable(call.<List<String>>getPropertyValue(JCONONPropertyIds.CALL_ELENCO_ASPECTS_ULTERIORI_DATI.value()))
                        .map(List::isEmpty).orElse(Boolean.TRUE)) {
            throw new ClientMessageException("message.error.call.incomplete.section.affix_tabUlterioriDati");
        }
        if (publish && call.<List<String>>getPropertyValue(JCONONPropertyIds.CALL_ELENCO_SEZIONI_DOMANDA.value())
                .stream()
                .anyMatch(s -> s.equalsIgnoreCase("affix_tabSezione4")) &&
                Optional.ofNullable(call.<List<String>>getPropertyValue(JCONONPropertyIds.CALL_ELENCO_ASPECTS_SEZIONE_4.value()))
                        .map(List::isEmpty).orElse(Boolean.TRUE)) {
            throw new ClientMessageException("message.error.call.incomplete.section.affix_tabSezione4");
        }
        if (publish && call.<List<String>>getPropertyValue(JCONONPropertyIds.CALL_ELENCO_SEZIONI_DOMANDA.value())
                .stream()
                .anyMatch(s -> s.equalsIgnoreCase("affix_tabSezione5")) &&
                Optional.ofNullable(call.<List<String>>getPropertyValue(JCONONPropertyIds.CALL_ELENCO_ASPECTS_SEZIONE_5.value()))
                        .map(List::isEmpty).orElse(Boolean.TRUE)) {
            throw new ClientMessageException("message.error.call.incomplete.section.affix_tabSezione5");
        }
        if (publish && call.<List<String>>getPropertyValue(JCONONPropertyIds.CALL_ELENCO_SEZIONI_DOMANDA.value())
                .stream()
                .anyMatch(s -> s.equalsIgnoreCase("affix_tabDatiCNR")) &&
                Optional.ofNullable(call.<List<String>>getPropertyValue(JCONONPropertyIds.CALL_ELENCO_ASPECTS_SEZIONE_CNR.value()))
                        .map(List::isEmpty).orElse(Boolean.TRUE)) {
            throw new ClientMessageException("message.error.call.incomplete.section.affix_tabDatiCNR");
        }
        if (publish && (call.<List<String>>getPropertyValue(JCONONPropertyIds.CALL_ELENCO_SEZIONI_DOMANDA.value())
                .stream()
                .anyMatch(s -> s.equalsIgnoreCase("affix_tabTitoli")) &&
                Optional.ofNullable(call.<List<String>>getPropertyValue(JCONONPropertyIds.CALL_ELENCO_ASSOCIATIONS.value()))
                        .map(List::isEmpty).orElse(Boolean.TRUE)) || (call.<List<String>>getPropertyValue(JCONONPropertyIds.CALL_ELENCO_SEZIONI_DOMANDA.value())
                .stream()
                .noneMatch(s -> s.equalsIgnoreCase("affix_tabTitoli")) &&
                Optional.ofNullable(call.<List<String>>getPropertyValue(JCONONPropertyIds.CALL_ELENCO_ASSOCIATIONS.value()))
                        .map(strings -> !strings.isEmpty()).orElse(Boolean.FALSE))) {
            throw new ClientMessageException("message.error.call.incomplete.section.affix_tabTitoli");
        }
        if (publish && call.<List<String>>getPropertyValue(JCONONPropertyIds.CALL_ELENCO_SEZIONI_DOMANDA.value())
                .stream()
                .anyMatch(s -> s.equalsIgnoreCase("affix_tabCurriculum")) &&
                Optional.ofNullable(call.<List<String>>getPropertyValue(JCONONPropertyIds.CALL_ELENCO_SEZIONE_CURRICULUM.value()))
                        .map(List::isEmpty).orElse(Boolean.TRUE)) {
            throw new ClientMessageException("message.error.call.incomplete.section.affix_tabCurriculum");
        }
        if (publish && call.<List<String>>getPropertyValue(JCONONPropertyIds.CALL_ELENCO_SEZIONI_DOMANDA.value())
                .stream()
                .anyMatch(s -> s.equalsIgnoreCase("affix_tabElencoProdotti")) &&
                Optional.ofNullable(call.<List<String>>getPropertyValue(JCONONPropertyIds.CALL_ELENCO_SEZIONE_PRODOTTI.value()))
                        .map(List::isEmpty).orElse(Boolean.TRUE)) {
            throw new ClientMessageException("message.error.call.incomplete.section.affix_tabElencoProdotti");
        }
        if (publish &&
                Optional.ofNullable(call.<Boolean>getPropertyValue(PAGOPAPropertyIds.CALL_PAGAMENTO_PAGOPA.value())).orElse(Boolean.FALSE) &&
                Optional.ofNullable(call.<List<String>>getPropertyValue(JCONONPropertyIds.CALL_ELENCO_ASSOCIATIONS.value()))
                    .orElse(Collections.emptyList())
                    .stream()
                    .noneMatch(s -> s.equalsIgnoreCase(PAGOPAObjectType.JCONON_ATTACHMENT_PAGAMENTI_DIRITTI_SEGRETERIA.value()))
        ) {
            throw new ClientMessageException("message.error.call.incomplete.pagopa");
        }
        final boolean alreadyPublished = Optional.ofNullable(call.<Boolean>getPropertyValue(JCONONPropertyIds.CALL_PUBBLICATO.value()))
                .orElse(Boolean.FALSE);
        Map<String, Object> properties = new HashMap<String, Object>();
        properties.put(JCONONPropertyIds.CALL_PUBBLICATO.value(), publish);
        if (publish) {
            creaGruppoCommissione(call, userId);
            if (call.getPropertyValue(JCONONPropertyIds.CALL_ID_CATEGORIA_TECNICO_HELPDESK.value()) == null) {
                Integer idCategoriaCallType = helpdeskService.getCategoriaMaster(call.getType().getId());
                Integer idCategoriaHelpDESK = helpdeskService.createCategoria(idCategoriaCallType,
                        "BANDO " + getCodiceBandoTruncated(call),
                        "BANDO " + call.getPropertyValue(JCONONPropertyIds.CALL_CODICE.value()));
                Integer idCategoriaTecnicoHelpDESK = helpdeskService.createCategoria(idCategoriaHelpDESK, "Problema Tecnico", "Problema Tecnico");
                Integer idCategoriaNormativaHelpDESK = helpdeskService.createCategoria(idCategoriaHelpDESK, "Problema Normativo", "Problema Normativo");
                properties.put(JCONONPropertyIds.CALL_ID_CATEGORIA_TECNICO_HELPDESK.value(), idCategoriaTecnicoHelpDESK);
                properties.put(JCONONPropertyIds.CALL_ID_CATEGORIA_NORMATIVA_HELPDESK.value(), idCategoriaNormativaHelpDESK);
            }
            aces.put(JcononGroups.CONCORSI.group(), ACLType.Coordinator);
            aclService.addAcl(currentBindingSession, call.getProperty(CoolPropertyIds.ALFCMIS_NODEREF.value()).getValueAsString(), aces);
        } else {
            aclService.removeAcl(currentBindingSession, call.getProperty(CoolPropertyIds.ALFCMIS_NODEREF.value()).getValueAsString(), aces);
        }
        call.updateProperties(properties, true);
        if (publish && !alreadyPublished && !typeService.hasSecondaryType(call, JCONONPolicyType.JCONON_MACRO_CALL.value())) {
            // notifica push agli iscritti (asincrona)
            pushNotificationService.notifyNewCall(
                    call.getId(),
                    call.getPropertyValue(JCONONPropertyIds.CALL_CODICE.value()),
                    call.getPropertyValue(JCONONPropertyIds.CALL_PROFILO.value()),
                    call.getPropertyValue(JCONONPropertyIds.CALL_DESCRIZIONE.value()),
                    call.getPropertyValue(JCONONPropertyIds.CALL_DATA_FINE_INVIO_DOMANDE.value()));
        }
        return call;
    }

    @SuppressWarnings("unchecked")
    public String createChildCall(Session cmisSession, BindingSession currentBindingSession, String userId,
                                Map<String, Object> extractFormParams, String contextURL,
                                Locale locale) {
        Folder parent = (Folder) cmisSession.getObject(String.valueOf(extractFormParams.get(PropertyIds.PARENT_ID)));
        Map<String, Object> properties = new HashMap<String, Object>();
        properties.putAll(extractFormParams);
        for (Property<?> property : parent.getProperties()
                .stream()
                .filter(property -> !property.getDefinition().getId().equalsIgnoreCase(JCONONPropertyIds.CALL_COMMISSIONE.value()))
                .filter(property -> !property.getDefinition().getId().equalsIgnoreCase(JCONONPropertyIds.CALL_RDP.value()))
                .filter(property -> !property.getDefinition().getId().startsWith("sys"))
                .collect(Collectors.toList())) {
            if (!extractFormParams.containsKey(property.getId()) &&
                    !property.getDefinition().getUpdatability().equals(Updatability.READONLY)) {
                LOGGER.debug("Add property " + property.getId() + " for create child.");
                properties.put(property.getId(), property.getValue());
            }
        }
        String codiceBando = String.valueOf(properties.get(JCONONPropertyIds.CALL_CODICE.value()));
        if (!isAlphaNumeric(codiceBando)) {
            throw new ClientMessageException("message.error.codice.not.valid");
        }
        String name = i18NService.getLabel("call.name", locale).concat(codiceBando);
        if (properties.get(JCONONPropertyIds.CALL_SEDE.value()) != null)
            name = name.concat(" - ").
                    concat(properties.get(JCONONPropertyIds.CALL_SEDE.value()).toString());
        properties.put(PropertyIds.NAME, folderService.integrityChecker(name));

        for (PropertyDefinition<?> property : cmisSession.getTypeDefinition(JCONONPolicyType.JCONON_MACRO_CALL.value()).
                getPropertyDefinitions().values()) {
            if (!property.isInherited())
                properties.remove(property.getId());
        }
        properties.put(JCONONPropertyIds.CALL_HAS_MACRO_CALL.value(), true);
        List<String> secondaryTypes = ((List<String>) properties.get(PropertyIds.SECONDARY_OBJECT_TYPE_IDS));
        secondaryTypes.add(JCONONPolicyType.JCONON_CALL_SUBMIT_APPLICATION.value());
        parent.<List<String>>getPropertyValue(PropertyIds.SECONDARY_OBJECT_TYPE_IDS)
                .stream()
                .filter(s -> s.equalsIgnoreCase(JCONONPolicyType.JCONON_CALL_ASPECT_GU.value()))
                .findAny()
                .ifPresent(s -> secondaryTypes.add(s));
        parent.<List<String>>getPropertyValue(PropertyIds.SECONDARY_OBJECT_TYPE_IDS)
                .stream()
                .filter(s -> s.equalsIgnoreCase(JCONONPolicyType.JCONON_CALL_ASPECT_INPA.value()))
                .findAny()
                .ifPresent(s -> secondaryTypes.add(s));
        parent.<List<String>>getPropertyValue(PropertyIds.SECONDARY_OBJECT_TYPE_IDS)
                .stream()
                .filter(s -> s.equalsIgnoreCase(JCONONPolicyType.JCONON_CALL_ASPECT_PTA.value()))
                .findAny()
                .ifPresent(s -> secondaryTypes.add(s));
        properties.put(PropertyIds.SECONDARY_OBJECT_TYPE_IDS, secondaryTypes);
        properties.put(JCONONPropertyIds.CALL_PUBBLICATO.value(), false);
        if (properties.containsKey(JCONONPropertyIds.CALL_ASPECT_PTA_NODEREF.value())) {
            properties.put(JCONONPropertyIds.CALL_ASPECT_PTA_NODEREF.value(),
                    cmisSession.getObject((String) properties.get(JCONONPropertyIds.CALL_ASPECT_PTA_NODEREF.value()))
                            .getPropertyValue(CoolPropertyIds.ALFCMIS_NODEREF.value()));
        }
        Folder child = parent.createFolder(properties);
        aclService.setInheritedPermission(currentBindingSession,
                child.getProperty(CoolPropertyIds.ALFCMIS_NODEREF.value()).getValueAsString(),
                false);

        creaGruppoRdP(child, userId);

        Map<String, ACLType> aces = new HashMap<String, ACLType>();
        aces.put(JcononGroups.CONCORSI.group(), ACLType.Coordinator);
        aclService.addAcl(currentBindingSession, child.getProperty(CoolPropertyIds.ALFCMIS_NODEREF.value()).getValueAsString(), aces);


        Criteria criteria = CriteriaFactory.createCriteria(JCONONDocumentType.JCONON_ATTACHMENT_CALL_ABSTRACT.queryName());
        criteria.addColumn(PropertyIds.OBJECT_ID);
        criteria.add(Restrictions.inFolder(child.getParentId()));
        ItemIterable<QueryResult> attachments = criteria.executeQuery(cmisSession, false, cmisSession.getDefaultContext());
        for (QueryResult attachment : attachments) {
            Document attachmentFile = (Document) cmisSession.getObject(
                    String.valueOf(attachment.getPropertyById(PropertyIds.OBJECT_ID).getFirstValue()));
            Map<String, Object> childProperties = new HashMap<String, Object>();
            for (Property<?> property : attachmentFile.getProperties()) {
                if (!property.getDefinition().getUpdatability().equals(Updatability.READONLY))
                    childProperties.put(property.getId(), property.getValue());
            }
            Map<String, Object> initialProperties = new HashMap<String, Object>();
            initialProperties.put(PropertyIds.NAME, childProperties.get(PropertyIds.NAME));
            initialProperties.put(PropertyIds.OBJECT_TYPE_ID, childProperties.get(PropertyIds.OBJECT_TYPE_ID));
            Document newDocument = child.createDocument(initialProperties, attachmentFile.getContentStream(), VersioningState.MAJOR);
            newDocument.updateProperties(childProperties);
        }
        /**
         * Copio anche l'eventuale file delle etichette personalizzate
         */
        Optional.ofNullable(findAttachmentName(cmisSession, parent.getId(), CallRepository.LABELS_JSON))
                .map(s -> cmisSession.getObject(s))
                .filter(Document.class::isInstance)
                .map(Document.class::cast)
                .ifPresent(document -> {
                    Map<String, Object> propertiesLabels = new HashMap<String, Object>();
                    propertiesLabels.put(PropertyIds.NAME, document.getName());
                    propertiesLabels.put(PropertyIds.OBJECT_TYPE_ID, document.getDocumentType().getId());
                    child.createDocument(propertiesLabels, document.getContentStream(), VersioningState.MAJOR);
                });
        Optional.ofNullable(extractFormParams.get(JCONONPropertyIds.CALL_PUBBLICATO.value()))
                .ifPresent(o -> {
                    Folder call = publish(cmisSession, currentBindingSession, userId, child.getId(), true, contextURL, locale);
                    Optional.ofNullable(extractFormParams.get("helpdesk_tecnico"))
                            .map(String.class::cast)
                            .ifPresent(s -> {
                                helpdeskService.manageEsperto(
                                        call.getPropertyValue(JCONONPropertyIds.CALL_ID_CATEGORIA_TECNICO_HELPDESK.value()),
                                        s,
                                        false
                                );
                            });
                    Optional.ofNullable(extractFormParams.get("helpdesk_normativo"))
                            .map(String.class::cast)
                            .ifPresent(s -> {
                                helpdeskService.manageEsperto(
                                        call.getPropertyValue(JCONONPropertyIds.CALL_ID_CATEGORIA_NORMATIVA_HELPDESK.value()),
                                        s,
                                        false
                                );
                            });


                });

        return child.getId();
    }

    public JsonObject getJSONLabels(ObjectId objectId, Session cmisSession) {
        LOGGER.debug("loading json labels for " + objectId);
        String labelId = findAttachmentName(cmisSession, objectId.getId(), CallRepository.LABELS_JSON);
        if (labelId != null)
            return new JsonParser().parse(new InputStreamReader(cmisSession.getContentStream(new ObjectIdImpl(labelId)).getStream())).getAsJsonObject();
        return null;
    }

    public JsonObject storeDynamicLabels(ObjectId objectId, Session cmisSession, String key, String oldLabel, String newLabel, boolean delete) {
        LOGGER.debug("store dynamic labels for " + objectId);
        String labelId = callRepository.findAttachmentLabels(cmisSession, objectId.getId());
        ContentStreamImpl contentStream = new ContentStreamImpl();
        JsonObject labels = new JsonObject();
        if (labelId != null) {
            contentStream = (ContentStreamImpl) cmisSession.getContentStream(new ObjectIdImpl(labelId));
            labels = new JsonParser().parse(new InputStreamReader(cmisSession.getContentStream(new ObjectIdImpl(labelId)).getStream())).getAsJsonObject();
        }
        if (delete) {
            labels.remove(key);
        } else {
            if (labels.has(key)) {
                JsonObject value = labels.get(key).getAsJsonObject();
                value.addProperty("newLabel", newLabel);
            } else {
                JsonObject value = new JsonObject();
                value.addProperty("oldLabel", oldLabel);
                value.addProperty("newLabel", newLabel);
                labels.add(key, value);
            }
        }
        contentStream.setStream(new ByteArrayInputStream(labels.toString().getBytes()));
        if (labelId != null) {
            ((Document) cmisSession.getObject(labelId)).setContentStream(contentStream, true);
        } else {
            contentStream.setMimeType("application/json");
            Map<String, Object> properties = new HashMap<String, Object>();
            properties.put(PropertyIds.NAME, CallRepository.LABELS_JSON);
            properties.put(PropertyIds.OBJECT_TYPE_ID, BaseTypeId.CMIS_DOCUMENT.value());
            cmisSession.createDocument(properties, objectId, contentStream, VersioningState.MAJOR);
        }
        callRepository.removeDynamicLabels(objectId.getId());
        return labels;
    }

    @Async("threadPoolTaskExecutor")
    public Long convocazioniAsync(Session session, MultipartHttpServletRequest mRequest, BindingSession bindingSession, String contextURL, Locale locale, String userId) throws IOException {
        final Long aLong = convocazioni(session, mRequest, bindingSession, contextURL, locale, userId);
        CMISUser user = userService.loadUserForConfirm(userId);
        EmailMessage message = new EmailMessage();
        message.setBody(i18NService.getLabel("message.convocazioni.async.email.body", locale, aLong));
        message.setHtmlBody(true);
        message.setSubject(i18NService.getLabel("subject-info", locale));
        message.setRecipients(Arrays.asList(user.getEmail()));
        mailService.send(message);
        return aLong;
    }

    public Map<String, List<ExamSessionDTO>> examSessions(Session session, String callId) {
        Criteria criteriaConvocations = CriteriaFactory.createCriteria(JCONONDocumentType.JCONON_ATTACHMENT_CONVOVCAZIONE.queryName());
        criteriaConvocations.addColumn(PropertyIds.OBJECT_ID);
        criteriaConvocations.add(Restrictions.inTree(callId));
        criteriaConvocations.add(Restrictions.ne(JCONONPropertyIds.CONVOCAZIONE_STATO.value(), StatoComunicazione.GENERATO.name()));
        ItemIterable<QueryResult> applications = criteriaConvocations.executeQuery(session, false, session.getDefaultContext());
        List<ExamSessionDTO> examSessionDTOS = new ArrayList<>();
        SimpleDateFormat dateFormat = new SimpleDateFormat("dd/MM/yyyy");
        SimpleDateFormat dateTimeFormat = new SimpleDateFormat("dd/MM/yyyy HH:mm");
        for (QueryResult queryResult : applications.getPage(Integer.MAX_VALUE)) {
            Document convocazione = session.getLatestDocumentVersion(queryResult.<String>getPropertyValueById(PropertyIds.OBJECT_ID));
            Folder application = convocazione.getParents().stream().findAny().orElseThrow(() -> new RuntimeException("Cannot find parent folder!"));
            CmisObject personalDocument = session.getObject(
                    competitionService.findAttachmentId(
                            session,
                            application.getId(),
                            JCONONDocumentType.JCONON_ATTACHMENT_DOCUMENTO_RICONOSCIMENTO
                    )
            );
            examSessionDTOS.add(
                ExamSessionDTO.builder()
                    .uid(application.getId())
                    .firstName(application.getPropertyValue(JCONONPropertyIds.APPLICATION_NOME.value()))
                    .lastName(application.getPropertyValue(JCONONPropertyIds.APPLICATION_COGNOME.value()))
                    .birthdate(Optional.ofNullable(application.getProperty(JCONONPropertyIds.APPLICATION_DATA_NASCITA.value()).getValue()).map(
                            map -> dateFormat.format(((Calendar) map).getTime())).orElse(""))
                    .fiscalCode(Optional.ofNullable(application.<String>getPropertyValue(JCONONPropertyIds.APPLICATION_CODICE_FISCALE.value())).orElse(""))
                    .documentType(Optional.ofNullable(personalDocument)
                            .map(cmisObject -> cmisObject.<String>getPropertyValue(JCONONPropertyIds.DOCUMENTO_RICONOSCIMENTO_TIPOLOGIA.value()))
                            .orElse(""))
                    .documentNumber(Optional.ofNullable(personalDocument)
                            .map(cmisObject -> cmisObject.<String>getPropertyValue(JCONONPropertyIds.DOCUMENTO_RICONOSCIMENTO_NUMERO.value()))
                            .orElse(""))
                    .documentDate(Optional.ofNullable(personalDocument)
                            .map(cmisObject -> cmisObject.<Calendar>getPropertyValue(JCONONPropertyIds.DOCUMENTO_RICONOSCIMENTO_DATA_SCADENZA.value()))
                            .map(c -> dateFormat.format(c.getTime()))
                            .orElse(""))
                    .documentIssuedBy(Optional.ofNullable(personalDocument)
                            .map(cmisObject -> cmisObject.<String>getPropertyValue(JCONONPropertyIds.DOCUMENTO_RICONOSCIMENTO_EMITTENTE.value()))
                            .orElse(""))
                    .documentId(Optional.ofNullable(personalDocument).map(CmisObject::getId).orElse(null))
                    .location(convocazione.getPropertyValue(JCONONPropertyIds.CONVOCAZIONE_LUOGO.value()))
                    .date(convocazione.getPropertyValue(JCONONPropertyIds.CONVOCAZIONE_DATA.value()))
                    .email(application.getPropertyValue(JCONONPropertyIds.APPLICATION_EMAIL_COMUNICAZIONI.value()))
                    .build()
            );
        }
        return examSessionDTOS
                .stream()
                .sorted((examSessionDTO, t1) -> examSessionDTO.getLastName().compareTo(t1.getLastName()))
                .filter(dto -> dto.getLocation() != null && dto.getDate() != null)
                .collect(Collectors.groupingBy(dto ->
                        dto.getLocation() + " - " + dateTimeFormat.format(dto.getDate().getTime())
                ));
    }

    public Long convocazioniSync(Session session, MultipartHttpServletRequest mRequest, BindingSession bindingSession, String contextURL, Locale locale, String userId) throws IOException {
        return convocazioni(session, mRequest, bindingSession, contextURL, locale, userId);
    }

    protected Long convocazioni(Session session, MultipartHttpServletRequest mRequest, BindingSession bindingSession, String contextURL, Locale locale, String userId) throws IOException {

        String callId = mRequest.getParameter("callId");
        String tipoSelezione = mRequest.getParameter("tipoSelezione");
        Boolean testoLibero = Boolean.valueOf(mRequest.getParameter("testoLibero"));
        String appellativo = Optional.ofNullable(mRequest.getParameter("appellativo")).filter(s -> !s.equalsIgnoreCase("null")).orElse(null);
        Boolean printQRCODE = Optional.ofNullable(mRequest.getParameter("printQRCODE")).map(Boolean::valueOf).orElse(Boolean.FALSE);

        String luogo = mRequest.getParameter("luogo");
        Calendar data = Optional.ofNullable(mRequest.getParameter("data"))
                .filter(s -> !s.isEmpty())
                .map(s -> {
                    try {
                        return DateUtils.parse(s);
                    } catch (ParseException e) {
                        return null;
                    }
                })
                .orElse(null);
        String note = Optional.ofNullable(mRequest.getParameter("note")).filter(s -> !s.equalsIgnoreCase("null")).orElse(null);
        String firma = Optional.ofNullable(mRequest.getParameter("firma")).filter(s -> !s.equalsIgnoreCase("null")).orElse(null);
        List<String> applicationsId = Arrays.asList(
                Optional.ofNullable(mRequest.getParameterValues("application")).orElse(new String[0])
        );
        Integer numeroConvocazione = Optional.ofNullable(mRequest.getParameter("numeroConvocazione"))
                .map(map -> Integer.valueOf(map))
                .orElse(1);

        Folder call = (Folder) session.getObject(String.valueOf(callId));
        if (!call.getAllowableActions().getAllowableActions().contains(Action.CAN_UPDATE_PROPERTIES))
            throw new ClientMessageException("message.error.call.cannnot.modify");

        List<String> nodeRefAllegato = addAttachmentToCall(session, bindingSession, call, mRequest.getFiles("file"));

        Criteria criteriaApplications = CriteriaFactory.createCriteria(JCONONFolderType.JCONON_APPLICATION.queryName());
        criteriaApplications.add(Restrictions.inTree(call.getPropertyValue(PropertyIds.OBJECT_ID)));
        criteriaApplications.add(Restrictions.eq(JCONONPropertyIds.APPLICATION_STATO_DOMANDA.value(), ApplicationService.StatoDomanda.CONFERMATA.getValue()));
        criteriaApplications.add(Restrictions.isNull(JCONONPropertyIds.APPLICATION_ESCLUSIONE_RINUNCIA.value()));
        applicationsId.stream().filter(string -> !string.isEmpty()).findAny().map(map -> criteriaApplications.add(Restrictions.in(PropertyIds.OBJECT_ID, applicationsId.toArray())));
        long index = 0;
        ItemIterable<QueryResult> applications = criteriaApplications.executeQuery(session, false, session.getDefaultContext());
        for (QueryResult application : applications.getPage(Integer.MAX_VALUE)) {
            Folder applicationObject = (Folder) session.getObject((String) application.getPropertyById(PropertyIds.OBJECT_ID).getFirstValue());
            StrSubstitutor sub = formatPlaceHolder(applicationObject, applicationObject.getFolderParent());

            byte[] bytes = printService.printConvocazione(session, applicationObject, contextURL, locale,
                    Optional.ofNullable(tipoSelezione)
                            .map(s -> call.<String>getPropertyValue(s))
                            .map(s -> maleFemale(s, " il ", " la ") + s + maleFemale(s, " previsto ", " prevista "))
                            .orElse(null), luogo, data, testoLibero, sub.replace(note), firma, appellativo, printQRCODE);
            String name = "CONV_" + applicationObject.getPropertyValue(JCONONPropertyIds.APPLICATION_COGNOME.value()) + " " +
                    applicationObject.getPropertyValue(JCONONPropertyIds.APPLICATION_NOME.value()) +
                    "_" + applicationObject.getPropertyValue(JCONONPropertyIds.APPLICATION_USER.value()) + "_" +
                    StrServ.lpad(String.valueOf(numeroConvocazione), 4) + ".pdf";
            Map<String, Object> properties = new HashMap<String, Object>();
            properties.put(PropertyIds.OBJECT_TYPE_ID, JCONONDocumentType.JCONON_ATTACHMENT_CONVOVCAZIONE.value());
            properties.put(PropertyIds.NAME, name);
            properties.put(JCONONPropertyIds.ATTACHMENT_USER.value(), applicationObject.getPropertyValue(JCONONPropertyIds.APPLICATION_USER.value()));
            properties.put(JCONONPropertyIds.CONVOCAZIONE_NUMERO.value(), numeroConvocazione);
            properties.put(JCONONPropertyIds.CONVOCAZIONE_STATO.value(), StatoComunicazione.GENERATO.name());
            properties.put(JCONONPropertyIds.CONVOCAZIONE_DATA.value(), data);
            properties.put(JCONONPropertyIds.CONVOCAZIONE_LUOGO.value(), luogo);
            properties.put(JCONONPropertyIds.CONVOCAZIONE_TIPO_SELEZIONE.value(), Optional.ofNullable(tipoSelezione)
                    .map(s -> call.<String>getPropertyValue(s)).orElse(null));
            properties.put(JCONONPropertyIds.CONVOCAZIONE_EMAIL.value(), applicationObject.getPropertyValue(JCONONPropertyIds.APPLICATION_EMAIL_COMUNICAZIONI.value()));
            properties.put(JCONONPropertyIds.CONVOCAZIONE_EMAIL_PEC.value(), applicationObject.getPropertyValue(JCONONPropertyIds.APPLICATION_EMAIL_PEC_COMUNICAZIONI.value()));
            List<String> aspects = Stream.of(JCONONPolicyType.JCONON_ATTACHMENT_GENERIC_DOCUMENT.value(),
                    JCONONPolicyType.JCONON_ATTACHMENT_FROM_RDP.value()).collect(Collectors.toList());
            if (!nodeRefAllegato.isEmpty()) {
                properties.put(JCONONPropertyIds.ATTACHMENT_RELATED.value(), nodeRefAllegato.stream().collect(Collectors.joining(",")));
                aspects.add(JCONONPolicyType.JCONON_ATTACHMENT_ATTACHED.value());
            }
            properties.put(PropertyIds.SECONDARY_OBJECT_TYPE_IDS, aspects);

            ContentStreamImpl contentStream = new ContentStreamImpl();
            contentStream.setStream(new ByteArrayInputStream(bytes));
            contentStream.setMimeType("application/pdf");
            String documentPresentId = findAttachmentName(session, applicationObject.getId(), name);
            if (documentPresentId == null) {
                index++;
                Document doc = applicationObject.createDocument(properties, contentStream, VersioningState.MAJOR);
                aclService.setInheritedPermission(bindingSession, doc.getPropertyValue(CoolPropertyIds.ALFCMIS_NODEREF.value()), false);
                Map<String, ACLType> acesGroup = new HashMap<String, ACLType>();
                acesGroup.put(JcononGroups.CONCORSI.group(), ACLType.Coordinator);
                acesGroup.put("GROUP_" + getCallGroupRdPName(call), ACLType.Coordinator);
                aclService.addAcl(bindingSession, doc.getPropertyValue(CoolPropertyIds.ALFCMIS_NODEREF.value()), acesGroup);
            } else {
                Document doc = (Document) session.getObject(documentPresentId);
                if (doc.getPropertyValue("jconon_convocazione:stato").equals(StatoComunicazione.GENERATO.name())) {
                    index++;
                    doc.updateProperties(properties);
                    doc.setContentStream(contentStream, true);
                }
            }
        }
        if (numeroConvocazione >= Optional.ofNullable(call.getPropertyValue("jconon_call:numero_convocazione")).map(map -> Integer.valueOf(map.toString())).orElse(1)) {
            Map<String, Object> callProperties = new HashMap<String, Object>();
            callProperties.put("jconon_call:numero_convocazione", numeroConvocazione);
            call.updateProperties(callProperties);
        }
        return index;
    }

    private String maleFemale(String source, String male, String female) {
        return source.toUpperCase().endsWith("O") ? male : female;
    }

    /**
     * Graduatoria privata inviata con le comunicazioni: allegato del bando di tipo
     * D:jconon_attachment:call_classification_private con data e numero di protocollo, senza ereditare i permessi
     * del bando (gestito da CONCORSI e dall'RdP del bando). Un documento con lo stesso nome già presente viene
     * aggiornato con i nuovi dati di protocollo.
     */
    private List<String> addClassificationPrivateToCall(Session session, BindingSession bindingSession, Folder call,
                                                        List<MultipartFile> files, Calendar dataProtocollo,
                                                        String numeroProtocollo) throws IOException {
        final List<String> result = new ArrayList<String>();
        for (MultipartFile file : Optional.ofNullable(files).orElse(Collections.emptyList())) {
            if (Optional.ofNullable(file).map(MultipartFile::isEmpty).orElse(Boolean.TRUE)) {
                continue;
            }
            final Map<String, Object> properties = new HashMap<String, Object>();
            properties.put(PropertyIds.OBJECT_TYPE_ID, JCONONDocumentType.JCONON_ATTACHMENT_CALL_CLASSIFICATION_PRIVATE.value());
            properties.put(PropertyIds.NAME, file.getOriginalFilename());
            properties.put(PropertyIds.SECONDARY_OBJECT_TYPE_IDS, Arrays.asList(
                    JCONONPolicyType.JCONON_ATTACHMENT_GENERIC_DOCUMENT.value(),
                    JCONONPolicyType.JCONON_PROTOCOLLO.value()));
            properties.put(JCONONPropertyIds.PROTOCOLLO_DATA.value(), dataProtocollo);
            properties.put(JCONONPropertyIds.PROTOCOLLO_NUMERO.value(), numeroProtocollo);
            final ContentStreamImpl contentStream = new ContentStreamImpl();
            contentStream.setStream(file.getInputStream());
            contentStream.setMimeType(file.getContentType());
            contentStream.setFileName(file.getOriginalFilename());
            final String presentId = findAttachmentName(session, call.getId(), file.getOriginalFilename());
            final Document document;
            if (presentId == null) {
                document = call.createDocument(properties, contentStream, VersioningState.MAJOR);
            } else {
                document = (Document) session.getObject(presentId);
                final Map<String, Object> update = new HashMap<String, Object>(properties);
                update.remove(PropertyIds.OBJECT_TYPE_ID);
                document.updateProperties(update);
                document.setContentStream(contentStream, true);
            }
            final String nodeRef = document.getPropertyValue(CoolPropertyIds.ALFCMIS_NODEREF.value());
            aclService.setInheritedPermission(bindingSession, nodeRef, false);
            final Map<String, ACLType> aces = new HashMap<String, ACLType>();
            aces.put(JcononGroups.CONCORSI.group(), ACLType.Coordinator);
            Optional.ofNullable(getCallGroupRdPName(call)).ifPresent(rdp -> aces.put("GROUP_" + rdp, ACLType.Coordinator));
            aclService.addAcl(bindingSession, nodeRef, aces);
            result.add(document.getId());
        }
        return result;
    }

    /** Data di protocollo dal form: ISO (anche con ora e fuso, come il datepicker legacy), yyyy-MM-dd o dd/MM/yyyy. */
    static Calendar parseDataProtocollo(String value) {
        if (value == null || value.trim().isEmpty() || value.trim().equalsIgnoreCase("null")) {
            return null;
        }
        final String text = value.trim();
        final String[][] attempts = {
                {"yyyy-MM-dd'T'HH:mm:ss.SSSXXX", text},
                {"yyyy-MM-dd'T'HH:mm:ss.SSSZ", text},
                {"yyyy-MM-dd'T'HH:mm:ssXXX", text},
                {"yyyy-MM-dd", text.length() >= 10 ? text.substring(0, 10) : text},
                {"dd/MM/yyyy", text}
        };
        for (String[] attempt : attempts) {
            try {
                final java.text.SimpleDateFormat format = new java.text.SimpleDateFormat(attempt[0]);
                format.setLenient(false);
                final Calendar calendar = Calendar.getInstance();
                calendar.setTime(format.parse(attempt[1]));
                return calendar;
            } catch (java.text.ParseException e) {
                // formato successivo
            }
        }
        return null;
    }

    private List<String> addAttachmentToCall(Session session, BindingSession bindingSession, Folder call, List<MultipartFile> files) throws IOException {
        List<String> result = new ArrayList<String>();
        for (MultipartFile file : files) {
            if (!Optional.ofNullable(file).map(MultipartFile::isEmpty).orElse(Boolean.TRUE)) {
                ContentStreamImpl contentStream = new ContentStreamImpl();
                contentStream.setStream(file.getInputStream());
                contentStream.setMimeType(file.getContentType());
                Optional<String> nodeRefAllegato = Optional.ofNullable(findAttachmentName(session, call.getId(), file.getOriginalFilename()));
                if (!nodeRefAllegato.isPresent()) {
                    Document document = call.createDocument(
                            Stream.of(
                                    new AbstractMap.SimpleEntry<>(PropertyIds.NAME, file.getOriginalFilename()),
                                    new AbstractMap.SimpleEntry<>(PropertyIds.SECONDARY_OBJECT_TYPE_IDS,
                                            Arrays.asList(JCONONPolicyType.JCONON_ATTACHMENT_GENERIC_DOCUMENT.value())
                                    ),
                                    new AbstractMap.SimpleEntry<>(PropertyIds.OBJECT_TYPE_ID, JCONONDocumentType.JCONON_ATTACHMENT_CALL_GENERIC.value()))
                                    .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)),
                            contentStream, VersioningState.MAJOR);
                    aclService.setInheritedPermission(
                            bindingSession,
                            document.getPropertyValue(CoolPropertyIds.ALFCMIS_NODEREF.value()),
                            false
                    );
                    aclService.addAcl(
                            bindingSession,
                            document.getPropertyValue(CoolPropertyIds.ALFCMIS_NODEREF.value()),
                            Stream.of(
                                    new AbstractMap.SimpleEntry<>(GroupsEnum.CONCORSI.value(), ACLType.Coordinator)
                            ).collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue))
                    );
                    nodeRefAllegato = Optional.ofNullable(document.getId());
                }
                result.add(nodeRefAllegato.get());
            }
        }
        return result;
    }
    @Async("threadPoolTaskExecutor")
    public Long esclusioniAsync(Session session, MultipartHttpServletRequest mRequest, BindingSession bindingSession, String contextURL, Locale locale, String userId) throws IOException {
        final Long aLong = internalEsclusioni(session, mRequest, bindingSession, contextURL, locale, userId);
        CMISUser user = userService.loadUserForConfirm(userId);
        EmailMessage message = new EmailMessage();
        message.setBody(i18NService.getLabel("message.esclusioni.async.email.body", locale, aLong));
        message.setHtmlBody(true);
        message.setSubject(i18NService.getLabel("subject-info", locale));
        message.setRecipients(Arrays.asList(user.getEmail()));
        mailService.send(message);
        return aLong;
    }
    public Long esclusioniSync(Session session, MultipartHttpServletRequest mRequest, BindingSession bindingSession, String contextURL, Locale locale, String userId) throws IOException {
        return internalEsclusioni(session, mRequest, bindingSession, contextURL, locale, userId);
    }
    protected Long internalEsclusioni(Session session, MultipartHttpServletRequest mRequest, BindingSession bindingSession, String contextURL, Locale locale, String userId) throws IOException {
        String callId = mRequest.getParameter("callId");
        String note = Optional.ofNullable(mRequest.getParameter("note")).filter(s -> !s.equalsIgnoreCase("null")).orElse(null);
        String firma = Optional.ofNullable(mRequest.getParameter("firma")).filter(s -> !s.equalsIgnoreCase("null")).orElse(null);
        String appellativo = Optional.ofNullable(mRequest.getParameter("appellativo")).filter(s -> !s.equalsIgnoreCase("null")).orElse(null);
        List<String> applicationsId = Arrays.asList(
                Optional.ofNullable(mRequest.getParameterValues("application")).orElse(new String[0])
        );
        String query = mRequest.getParameter("query");
        boolean stampaPunteggi = Boolean.valueOf(mRequest.getParameter("stampaPunteggi"));

        Folder call = (Folder) session.getObject(String.valueOf(callId));
        if (!call.getAllowableActions().getAllowableActions().contains(Action.CAN_UPDATE_PROPERTIES))
            throw new ClientMessageException("message.error.call.cannnot.modify");

        List<String> nodeRefAllegato = addAttachmentToCall(session, bindingSession, call, mRequest.getFiles("file"));

        Criteria criteriaApplications = CriteriaFactory.createCriteria(JCONONFolderType.JCONON_APPLICATION.queryName());
        criteriaApplications.add(Restrictions.inTree(call.getPropertyValue(PropertyIds.OBJECT_ID)));
        criteriaApplications.add(Restrictions.eq(JCONONPropertyIds.APPLICATION_STATO_DOMANDA.value(), ApplicationService.StatoDomanda.CONFERMATA.getValue()));
        criteriaApplications.add(Restrictions.or(
                    Restrictions.isNull(JCONONPropertyIds.APPLICATION_ESCLUSIONE_RINUNCIA.value()),
                    Restrictions.eq(JCONONPropertyIds.APPLICATION_ESCLUSIONE_RINUNCIA.value(), ApplicationService.StatoDomanda.SCHEDA_ANONIMA_RESPINTA.getValue())
                )
        );
        applicationsId.stream().filter(string -> !string.isEmpty()).findAny().map(map -> criteriaApplications.add(Restrictions.in(PropertyIds.OBJECT_ID, applicationsId.toArray())));

        long result = 0;
        ItemIterable<QueryResult> applications;
        if (applicationsId.stream().filter(string -> !string.isEmpty()).findAny().filter(s -> s.length() > 0).isPresent()) {
            applications = criteriaApplications.executeQuery(session, false, session.getDefaultContext());
        } else {
            applications = session.query(query, false, session.getDefaultContext());
        }
        for (QueryResult application : applications.getPage(Integer.MAX_VALUE)) {
            Folder applicationObject = (Folder) session.getObject((String) application.getPropertyById(PropertyIds.OBJECT_ID).getFirstValue());
            List<String> proveConseguite = new ArrayList<String>();
            boolean flPunteggioTitoli = Optional.ofNullable(applicationObject.<Boolean>getPropertyValue("jconon_application:fl_punteggio_titoli")).orElse(false),
                    flPunteggioScritto = Optional.ofNullable(applicationObject.<Boolean>getPropertyValue("jconon_application:fl_punteggio_scritto")).orElse(false),
                    flPunteggioSecondoScritto = Optional.ofNullable(applicationObject.<Boolean>getPropertyValue("jconon_application:fl_punteggio_secondo_scritto")).orElse(false),
                    flPunteggioColloquio = Optional.ofNullable(applicationObject.<Boolean>getPropertyValue("jconon_application:fl_punteggio_colloquio")).orElse(false),
                    flPunteggioProvaPratica = Optional.ofNullable(applicationObject.<Boolean>getPropertyValue("jconon_application:fl_punteggio_prova_pratica")).orElse(false),
                    flPunteggio6 = Optional.ofNullable(applicationObject.<Boolean>getPropertyValue("jconon_application:fl_punteggio_6")).orElse(false),
                    flPunteggio7 = Optional.ofNullable(applicationObject.<Boolean>getPropertyValue("jconon_application:fl_punteggio_7")).orElse(false);
            result++;
            if (flPunteggioTitoli)
                proveConseguite.add(call.getPropertyValue(JCONONPropertyIds.CALL_PUNTEGGIO_1.value()));
            if (flPunteggioScritto)
                proveConseguite.add(call.getPropertyValue(JCONONPropertyIds.CALL_PUNTEGGIO_2.value()));
            if (flPunteggioSecondoScritto)
                proveConseguite.add(call.getPropertyValue(JCONONPropertyIds.CALL_PUNTEGGIO_3.value()));
            if (flPunteggioColloquio)
                proveConseguite.add(call.getPropertyValue(JCONONPropertyIds.CALL_PUNTEGGIO_4.value()));
            if (flPunteggioProvaPratica)
                proveConseguite.add(call.getPropertyValue(JCONONPropertyIds.CALL_PUNTEGGIO_5.value()));
            if (flPunteggio6)
                proveConseguite.add(call.getPropertyValue(JCONONPropertyIds.CALL_PUNTEGGIO_6.value()));
            if (flPunteggio7)
                proveConseguite.add(call.getPropertyValue(JCONONPropertyIds.CALL_PUNTEGGIO_7.value()));
            final Optional<String> attachmentId = Optional.ofNullable(
                    competitionService.findAttachmentId(
                            session,
                            applicationObject.getId(),
                            JCONONDocumentType.JCONON_ATTACHMENT_ESCLUSIONE
                    )
            );
            if (attachmentId.isPresent()){
                if (Optional.ofNullable(session.getObject(attachmentId.get()).<String>getPropertyValue(JCONON_ESCLUSIONE_STATO))
                        .filter(s -> s.equalsIgnoreCase(StatoComunicazione.GENERATO.name())).isPresent()){
                    continue;
                }
            }

            StrSubstitutor sub = formatPlaceHolder(applicationObject, applicationObject.getFolderParent());

            byte[] bytes = printService.printEsclusione(session, applicationObject, contextURL, locale,
                    stampaPunteggi, sub.replace(note), firma, proveConseguite.stream().collect(Collectors.joining(", ")), appellativo);


            String name = "ESCLUSIONE_" + applicationObject.getPropertyValue(JCONONPropertyIds.APPLICATION_COGNOME.value()) + " " +
                    applicationObject.getPropertyValue(JCONONPropertyIds.APPLICATION_NOME.value()) +
                    "_" + applicationObject.getPropertyValue(JCONONPropertyIds.APPLICATION_USER.value()) +
                    "_" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")) +
                    ".pdf";

            Map<String, Object> properties = new HashMap<String, Object>();
            properties.put(PropertyIds.OBJECT_TYPE_ID, JCONONDocumentType.JCONON_ATTACHMENT_ESCLUSIONE.value());
            properties.put(PropertyIds.NAME, name);
            properties.put(JCONONPropertyIds.ATTACHMENT_USER.value(), applicationObject.getPropertyValue(JCONONPropertyIds.APPLICATION_USER.value()));
            properties.put(JCONON_ESCLUSIONE_STATO, StatoComunicazione.GENERATO.name());
            properties.put("jconon_esclusione:email", applicationObject.getPropertyValue(JCONONPropertyIds.APPLICATION_EMAIL_COMUNICAZIONI.value()));
            properties.put("jconon_esclusione:email_pec", applicationObject.getPropertyValue(JCONONPropertyIds.APPLICATION_EMAIL_PEC_COMUNICAZIONI.value()));
            List<String> aspects = Stream.of(JCONONPolicyType.JCONON_ATTACHMENT_GENERIC_DOCUMENT.value(),
                    JCONONPolicyType.JCONON_ATTACHMENT_FROM_RDP.value()).collect(Collectors.toList());
            if (!nodeRefAllegato.isEmpty()) {
                properties.put(JCONONPropertyIds.ATTACHMENT_RELATED.value(), nodeRefAllegato.stream().collect(Collectors.joining(",")));
                aspects.add(JCONONPolicyType.JCONON_ATTACHMENT_ATTACHED.value());
            }
            properties.put(PropertyIds.SECONDARY_OBJECT_TYPE_IDS, aspects);
            ContentStreamImpl contentStream = new ContentStreamImpl();
            contentStream.setStream(new ByteArrayInputStream(bytes));
            contentStream.setMimeType("application/pdf");
            String documentPresentId = findAttachmentName(session, applicationObject.getId(), name);
            if (documentPresentId == null) {
                Document doc = applicationObject.createDocument(properties, contentStream, VersioningState.MAJOR);
                aclService.setInheritedPermission(bindingSession, doc.getPropertyValue(CoolPropertyIds.ALFCMIS_NODEREF.value()), false);
                Map<String, ACLType> acesGroup = new HashMap<String, ACLType>();
                acesGroup.put(JcononGroups.CONCORSI.group(), ACLType.Coordinator);
                acesGroup.put("GROUP_" + getCallGroupRdPName(call), ACLType.Coordinator);
                aclService.addAcl(bindingSession, doc.getPropertyValue(CoolPropertyIds.ALFCMIS_NODEREF.value()), acesGroup);
            } else {
                Document doc = (Document) session.getObject(documentPresentId);
                doc.updateProperties(properties);
                doc.setContentStream(contentStream, true);
            }
        }
        return result;
    }

    private StrSubstitutor formatPlaceHolder(Folder application, Folder call) {
        final Map<String, String> collect = Stream.concat(application.getProperties().stream(), call.getProperties().stream())
                .filter(property -> !call.getBaseType().getPropertyDefinitions().containsKey(property.getId()))
                .collect(Collectors.toMap(Property::getId, property -> {
                    if (Optional.ofNullable(property.getValueAsString()).isPresent()) {
                        if (property.getDefinition().getPropertyType().equals(PropertyType.DATETIME)) {
                            return DATEFORMAT.format(property.<Calendar>getValue().getTime());
                        } else if (property.getDefinition().getPropertyType().equals(PropertyType.DECIMAL)) {
                            return NumberFormat.getNumberInstance(Locale.ITALIAN).format(property.<BigDecimal>getValue());
                        } else {
                            return property.getValueAsString();
                        }
                    }
                    return "";
                }));
        return new StrSubstitutor(collect, "[[", "]]");
    }
    @Async("threadPoolTaskExecutor")
    public Long comunicazioniAsync(Session session, MultipartHttpServletRequest mRequest, BindingSession bindingSession, String contextURL, Locale locale, String userId) throws IOException {
        final Long aLong = comunicazioni(session, mRequest, bindingSession, contextURL, locale, userId);
        CMISUser user = userService.loadUserForConfirm(userId);
        EmailMessage message = new EmailMessage();
        message.setBody(i18NService.getLabel("message.comunicazioni.async.email.body", locale, aLong));
        message.setHtmlBody(true);
        message.setSubject(i18NService.getLabel("subject-info", locale));
        message.setRecipients(Arrays.asList(user.getEmail()));
        mailService.send(message);
        return aLong;
    }
    public Long comunicazioniSync(Session session, MultipartHttpServletRequest mRequest, BindingSession bindingSession, String contextURL, Locale locale, String userId) throws IOException {
        return comunicazioni(session, mRequest, bindingSession, contextURL, locale, userId);
    }
    protected Long comunicazioni(Session session, MultipartHttpServletRequest mRequest, BindingSession bindingSession,
                              String contextURL, Locale locale, String userId) throws IOException {
        String callId = mRequest.getParameter("callId");
        String note = Optional.ofNullable(mRequest.getParameter("note")).filter(s -> !s.equalsIgnoreCase("null")).orElse(null);
        String firma = Optional.ofNullable(mRequest.getParameter("firma")).filter(s -> !s.equalsIgnoreCase("null")).orElse(null);
        String appellativo = Optional.ofNullable(mRequest.getParameter("appellativo")).filter(s -> !s.equalsIgnoreCase("null")).orElse(null);
        List<String> applicationsId = Arrays.asList(
                Optional.ofNullable(mRequest.getParameterValues("application")).orElse(new String[0])
        );
        String filtersProvvisorieInviate = mRequest.getParameter("filters-provvisorie_inviate");
        Integer totalepunteggioda = null, totalepunteggioa = null;
        try {
            totalepunteggioda = Optional.ofNullable(mRequest.getParameter("totalepunteggioda"))
                    .filter(s -> s.length() > 0)
                    .map(Integer::valueOf).orElse(null);
            totalepunteggioa = Optional.ofNullable(mRequest.getParameter("totalepunteggioa"))
                    .filter(s -> s.length() > 0)
                    .map(Integer::valueOf).orElse(null);
        } catch (NumberFormatException _ex) {
        }
        Folder call = (Folder) session.getObject(String.valueOf(callId));
        if (!call.getAllowableActions().getAllowableActions().contains(Action.CAN_UPDATE_PROPERTIES))
            throw new ClientMessageException("message.error.call.cannnot.modify");

        // graduatoria privata: il documento allegato va negli allegati del bando come "Graduatoria privata" con
        // data e numero di protocollo, visibile solo agli autorizzati (non come allegato generico)
        final boolean graduatoriaPrivata = Boolean.parseBoolean(mRequest.getParameter("graduatoria_privata"));
        List<String> nodeRefAllegato;
        if (graduatoriaPrivata) {
            final Calendar dataProtocollo = parseDataProtocollo(mRequest.getParameter("protocollo_data"));
            final String numeroProtocollo = Optional.ofNullable(mRequest.getParameter("protocollo_numero"))
                    .map(String::trim).filter(n -> !n.isEmpty() && !n.equalsIgnoreCase("null")).orElse(null);
            if (dataProtocollo == null || numeroProtocollo == null) {
                throw new ClientMessageException("message.error.comunicazioni.graduatoria.privata.protocollo");
            }
            nodeRefAllegato = addClassificationPrivateToCall(session, bindingSession, call, mRequest.getFiles("file"),
                    dataProtocollo, numeroProtocollo);
            if (nodeRefAllegato.isEmpty()) {
                throw new ClientMessageException("message.error.comunicazioni.graduatoria.privata.file");
            }
        } else {
            nodeRefAllegato = addAttachmentToCall(session, bindingSession, call, mRequest.getFiles("file"));
        }

        Criteria criteriaApplications = CriteriaFactory.createCriteria(JCONONFolderType.JCONON_APPLICATION.queryName());
        criteriaApplications.add(Restrictions.inTree(call.getPropertyValue(PropertyIds.OBJECT_ID)));
        if (Optional.ofNullable(filtersProvvisorieInviate).isPresent() && !filtersProvvisorieInviate.equalsIgnoreCase("tutte") &&
                !filtersProvvisorieInviate.equalsIgnoreCase("attive") && !filtersProvvisorieInviate.equalsIgnoreCase("escluse")) {
            criteriaApplications.add(Restrictions.eq(JCONONPropertyIds.APPLICATION_STATO_DOMANDA.value(), filtersProvvisorieInviate));
        }
        if (Optional.ofNullable(filtersProvvisorieInviate).isPresent() && filtersProvvisorieInviate.equalsIgnoreCase("attive")) {
            criteriaApplications.add(Restrictions.eq(JCONONPropertyIds.APPLICATION_STATO_DOMANDA.value(), ApplicationService.StatoDomanda.CONFERMATA.getValue()));
            criteriaApplications.add(Restrictions.isNull(JCONONPropertyIds.APPLICATION_ESCLUSIONE_RINUNCIA.value()));
        }
        if (Optional.ofNullable(filtersProvvisorieInviate).isPresent() && filtersProvvisorieInviate.equalsIgnoreCase("escluse")) {
            criteriaApplications.add(Restrictions.eq(JCONONPropertyIds.APPLICATION_STATO_DOMANDA.value(), ApplicationService.StatoDomanda.CONFERMATA.getValue()));
            criteriaApplications.add(Restrictions.isNotNull(JCONONPropertyIds.APPLICATION_ESCLUSIONE_RINUNCIA.value()));
        }
        if (Optional.ofNullable(totalepunteggioda).isPresent()) {
            criteriaApplications.add(Restrictions.ge(JCONONPropertyIds.APPLICATION_TOTALE_PUNTEGGIO.value(), totalepunteggioda));
        }
        if (Optional.ofNullable(totalepunteggioa).isPresent()) {
            criteriaApplications.add(Restrictions.le(JCONONPropertyIds.APPLICATION_TOTALE_PUNTEGGIO.value(), totalepunteggioa));
        }
        applicationsId.stream().filter(string -> !string.isEmpty()).findAny().map(map -> criteriaApplications.add(Restrictions.in(PropertyIds.OBJECT_ID, applicationsId.toArray())));

        long result = 0;
        ItemIterable<QueryResult> applications = criteriaApplications.executeQuery(session, false, session.getDefaultContext());
        for (QueryResult application : applications.getPage(Integer.MAX_VALUE)) {
            Folder applicationObject = (Folder) session.getObject((String) application.getPropertyById(PropertyIds.OBJECT_ID).getFirstValue());
            final String attachmentId = competitionService.findAttachmentId(session, applicationObject.getId(), JCONONDocumentType.JCONON_ATTACHMENT_COMUNICAZIONE);
            if (attachmentId != null) {
                final CmisObject document = session.getObject(attachmentId);
                if (document.getPropertyValue(JCONON_COMUNICAZIONE_STATO) != null &&
                    document.getPropertyValue(JCONON_COMUNICAZIONE_STATO).equals(StatoComunicazione.GENERATO.name())) {
                    continue;
                }
            }
            StrSubstitutor sub = formatPlaceHolder(applicationObject, applicationObject.getFolderParent());

            byte[] bytes = printService.printComunicazione(session, applicationObject, contextURL, locale, sub.replace(note), firma, appellativo);
            String name = "COMUNICAZIONE_" + applicationObject.getPropertyValue(JCONONPropertyIds.APPLICATION_COGNOME.value()) + " " +
                    applicationObject.getPropertyValue(JCONONPropertyIds.APPLICATION_NOME.value()) +
                    "_" + applicationObject.getPropertyValue(JCONONPropertyIds.APPLICATION_USER.value()) +
                    "_" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")) +
                    ".pdf";
            result++;
            LOGGER.info("Generate comunication n. {} width name {}", result, name);
            Map<String, Object> properties = new HashMap<String, Object>();
            properties.put(PropertyIds.OBJECT_TYPE_ID, JCONONDocumentType.JCONON_ATTACHMENT_COMUNICAZIONE.value());
            properties.put(PropertyIds.NAME, name);
            properties.put(JCONONPropertyIds.ATTACHMENT_USER.value(), applicationObject.getPropertyValue(JCONONPropertyIds.APPLICATION_USER.value()));
            properties.put(JCONON_COMUNICAZIONE_STATO, StatoComunicazione.GENERATO.name());
            properties.put("jconon_comunicazione:email", applicationObject.getPropertyValue(JCONONPropertyIds.APPLICATION_EMAIL_COMUNICAZIONI.value()));
            properties.put("jconon_comunicazione:email_pec", applicationObject.getPropertyValue(JCONONPropertyIds.APPLICATION_EMAIL_PEC_COMUNICAZIONI.value()));
            List<String> aspects = Stream.of(JCONONPolicyType.JCONON_ATTACHMENT_GENERIC_DOCUMENT.value(),
                    JCONONPolicyType.JCONON_ATTACHMENT_FROM_RDP.value()).collect(Collectors.toList());
            if (!nodeRefAllegato.isEmpty()) {
                properties.put(JCONONPropertyIds.ATTACHMENT_RELATED.value(), nodeRefAllegato.stream().collect(Collectors.joining(",")));
                aspects.add(JCONONPolicyType.JCONON_ATTACHMENT_ATTACHED.value());
            }
            properties.put(PropertyIds.SECONDARY_OBJECT_TYPE_IDS, aspects);
            ContentStreamImpl contentStream = new ContentStreamImpl();
            contentStream.setStream(new ByteArrayInputStream(bytes));
            contentStream.setMimeType("application/pdf");
            String documentPresentId = findAttachmentName(session, applicationObject.getId(), name);
            if (documentPresentId == null) {
                Document doc = applicationObject.createDocument(properties, contentStream, VersioningState.MAJOR);
                aclService.setInheritedPermission(bindingSession, doc.getPropertyValue(CoolPropertyIds.ALFCMIS_NODEREF.value()), false);
                Map<String, ACLType> acesGroup = new HashMap<String, ACLType>();
                acesGroup.put(JcononGroups.CONCORSI.group(), ACLType.Coordinator);
                acesGroup.put("GROUP_" + getCallGroupRdPName(call), ACLType.Coordinator);
                aclService.addAcl(bindingSession, doc.getPropertyValue(CoolPropertyIds.ALFCMIS_NODEREF.value()), acesGroup);
            } else {
                Document doc = (Document) session.getObject(documentPresentId);
                doc.updateProperties(properties);
                doc.setContentStream(contentStream, true);
            }
        }
        return result;
    }

    public Long aggiungiAllegati(Session session, HttpServletRequest request, BindingSession bindingSession,
                              String contextURL, Locale locale, String userId) throws IOException {
        MultipartHttpServletRequest mRequest = resolver.resolveMultipart(request);
        return aggiungiAllegati(session, bindingSession,
                mRequest.getParameter("callId"),
                Arrays.asList(Optional.ofNullable(mRequest.getParameterValues("application")).orElse(new String[0])),
                mRequest.getParameter("filters-provvisorie_inviate"),
                Optional.ofNullable(mRequest.getParameter("totalepunteggioda"))
                        .filter(s -> s.length() > 0)
                        .map(Integer::valueOf).orElse(null),
                Optional.ofNullable(mRequest.getParameter("totalepunteggioa"))
                        .filter(s -> s.length() > 0)
                        .map(Integer::valueOf).orElse(null),
                mRequest.getFile("file"));
    }

    /**
     * Aggiunge lo stesso file alle domande del bando selezionate (o a tutte quelle che rispettano i filtri,
     * se nessuna e' indicata); le domande che hanno gia' un allegato con lo stesso nome vengono saltate.
     *
     * @return il numero di allegati aggiunti
     */
    public Long aggiungiAllegati(Session session, BindingSession bindingSession, String callId, List<String> applicationsIdParam,
                                 String filtersProvvisorieInviate, Integer totalepunteggioda, Integer totalepunteggioa,
                                 MultipartFile multipartFile) throws IOException {
        final List<String> applicationsId = Optional.ofNullable(applicationsIdParam).orElse(Collections.emptyList());
        Folder call = (Folder) session.getObject(String.valueOf(callId));
        if (!call.getAllowableActions().getAllowableActions().contains(Action.CAN_UPDATE_PROPERTIES))
            throw new ClientMessageException("message.error.call.cannnot.modify");
        Optional<MultipartFile> file = Optional.ofNullable(multipartFile);
        if (file.map(MultipartFile::isEmpty).orElse(Boolean.TRUE)) {
            throw new ClientMessageException("message.error.attachment.required");
        }

        Criteria criteriaApplications = CriteriaFactory.createCriteria(JCONONFolderType.JCONON_APPLICATION.queryName());
        criteriaApplications.add(Restrictions.inTree(call.getPropertyValue(PropertyIds.OBJECT_ID)));
        if (Optional.ofNullable(filtersProvvisorieInviate).isPresent() && !filtersProvvisorieInviate.equalsIgnoreCase("tutte") &&
                !filtersProvvisorieInviate.equalsIgnoreCase("attive") && !filtersProvvisorieInviate.equalsIgnoreCase("escluse")) {
            criteriaApplications.add(Restrictions.eq(JCONONPropertyIds.APPLICATION_STATO_DOMANDA.value(), filtersProvvisorieInviate));
        }
        if (Optional.ofNullable(filtersProvvisorieInviate).isPresent() && filtersProvvisorieInviate.equalsIgnoreCase("attive")) {
            criteriaApplications.add(Restrictions.eq(JCONONPropertyIds.APPLICATION_STATO_DOMANDA.value(), ApplicationService.StatoDomanda.CONFERMATA.getValue()));
            criteriaApplications.add(Restrictions.isNull(JCONONPropertyIds.APPLICATION_ESCLUSIONE_RINUNCIA.value()));
        }
        if (Optional.ofNullable(filtersProvvisorieInviate).isPresent() && filtersProvvisorieInviate.equalsIgnoreCase("escluse")) {
            criteriaApplications.add(Restrictions.eq(JCONONPropertyIds.APPLICATION_STATO_DOMANDA.value(), ApplicationService.StatoDomanda.CONFERMATA.getValue()));
            criteriaApplications.add(Restrictions.isNotNull(JCONONPropertyIds.APPLICATION_ESCLUSIONE_RINUNCIA.value()));
        }
        if (Optional.ofNullable(totalepunteggioda).isPresent()) {
            criteriaApplications.add(Restrictions.ge(JCONONPropertyIds.APPLICATION_TOTALE_PUNTEGGIO.value(), totalepunteggioda));
        }
        if (Optional.ofNullable(totalepunteggioa).isPresent()) {
            criteriaApplications.add(Restrictions.le(JCONONPropertyIds.APPLICATION_TOTALE_PUNTEGGIO.value(), totalepunteggioa));
        }
        applicationsId.stream().filter(string -> !string.isEmpty()).findAny().map(map -> criteriaApplications.add(Restrictions.in(PropertyIds.OBJECT_ID, applicationsId.toArray())));
        long result = 0;
        ItemIterable<QueryResult> applications = criteriaApplications.executeQuery(session, false, session.getDefaultContext());
        for (QueryResult application : applications.getPage(Integer.MAX_VALUE)) {
            Folder applicationObject = (Folder) session.getObject((String) application.getPropertyById(PropertyIds.OBJECT_ID).getFirstValue());
            if (Optional.ofNullable(findAttachmentName(session, applicationObject.getId(), file.get().getOriginalFilename())).isPresent()) {
                continue;
            }
            ContentStreamImpl contentStream = new ContentStreamImpl();
            contentStream.setStream(file.get().getInputStream());
            contentStream.setMimeType(file.get().getContentType());
            Document document = applicationObject.createDocument(
                    Stream.of(
                            new AbstractMap.SimpleEntry<>(PropertyIds.NAME, file.get().getOriginalFilename()),
                            new AbstractMap.SimpleEntry<>(PropertyIds.SECONDARY_OBJECT_TYPE_IDS,
                                    Arrays.asList(JCONONPolicyType.JCONON_ATTACHMENT_GENERIC_DOCUMENT.value())
                            ),
                            new AbstractMap.SimpleEntry<>(PropertyIds.OBJECT_TYPE_ID, JCONONDocumentType.JCONON_ATTACHMENT_ALLEGATO_GENERICO.value()))
                            .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue)),
                    contentStream, VersioningState.MAJOR);
            aclService.addAcl(
                    bindingSession,
                    document.getPropertyValue(CoolPropertyIds.ALFCMIS_NODEREF.value()),
                    Stream.of(
                            new AbstractMap.SimpleEntry<>(GroupsEnum.CONCORSI.value(), ACLType.Coordinator)
                    ).collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue))
            );
            result++;
        }
        return result;
    }

    public Long eliminaAllegatiGeneratiSullaDomanda(Session session, String query, String userId) throws IOException {
        ItemIterable<QueryResult> applications = session.query(query, false);
        final int maxItemsPerPage = session.getDefaultContext().getMaxItemsPerPage();
        final long totalNumItems = applications.getTotalNumItems();
        long result = 0;
        int skipTo = 0;
        do {
            applications = applications.skipTo(skipTo).getPage(maxItemsPerPage);
            for (QueryResult document : applications) {
                try {
                    String stato = Optional.ofNullable(document.<String>getPropertyValueById(JCONON_COMUNICAZIONE_STATO))
                            .orElse(Optional.ofNullable(document.<String>getPropertyValueById(JCONON_ESCLUSIONE_STATO))
                                    .orElse(Optional.ofNullable(document.<String>getPropertyValueById(JCONON_CONVOCAZIONE_STATO)).orElse(null)));
                    if (Optional.ofNullable(stato).isPresent() &&
                            (stato.equalsIgnoreCase(StatoComunicazione.GENERATO.name()) || stato.equalsIgnoreCase(StatoComunicazione.FIRMATO.name()))) {
                        Optional.ofNullable(document.<String>getPropertyValueById(JCONON_ESCLUSIONE_STATO))
                                .filter(s -> !s.equalsIgnoreCase(StatoComunicazione.GENERATO.name()))
                                .ifPresent(s -> {
                                    Document doc = (Document) session.getObject(document.<String>getPropertyValueById(PropertyIds.OBJECT_ID));
                                    doc.getParents()
                                            .stream()
                                            .findAny()
                                            .filter(folder -> folder.getType().getId().equalsIgnoreCase(JCONONFolderType.JCONON_APPLICATION.value()))
                                            .ifPresent(application -> {
                                                LOGGER.warn("readmission of the application: {} following the deleted of the exclusion", application.getName());
                                                applicationService.readmission(session, application.getId());
                                            });
                                });
                        session.delete(new ObjectIdImpl(document.getPropertyValueById(PropertyIds.OBJECT_ID)));
                        result++;
                        LOGGER.info("Deleted node with id {}, index: {} of total {}", document.<String>getPropertyValueById(PropertyIds.OBJECT_ID), result, totalNumItems);
                    }
                } catch (CmisRuntimeException _ex) {
                    LOGGER.error("Unable to delete document with id: {} by user {}",
                            document.getPropertyValueById(PropertyIds.OBJECT_ID), userId, _ex);
                }
            }
            skipTo = skipTo + maxItemsPerPage;
        } while (applications.getHasMoreItems());
        return result;
    }

    public Long firma(Session session, BindingSession bindingSession, String query, String contexURL, String userId, String userName,
                      String password, String otp, String firma, String property, String description, Boolean firmaAutomatica) throws IOException {
        List<String> nodeRefs = new ArrayList<String>();
        ItemIterable<QueryResult> applications = session.query(query, false);
        long result = 0;
        for (QueryResult queryResult : applications.getPage(Integer.MAX_VALUE)) {
            String stato = Optional.ofNullable(queryResult.<String>getPropertyValueById(property)).orElse(null);
            if (Optional.ofNullable(stato).isPresent() && stato.equalsIgnoreCase(StatoComunicazione.GENERATO.name())) {
                nodeRefs.add(String.valueOf(queryResult.getPropertyById(CoolPropertyIds.ALFCMIS_NODEREF.value()).getFirstValue()));
                result++;
            }
        }
        if (firmaAutomatica ) {
            for(String nodeRef:nodeRefs) {
                Optional.ofNullable(session.getObject(nodeRef))
                        .filter(Document.class::isInstance)
                        .map(Document.class::cast)
                        .ifPresent(document -> {
                            try {
                                PdfSignApparence pdfSignApparence = new PdfSignApparence();
                                pdfSignApparence.setImage(signConfiguration.getImage());
                                pdfSignApparence.setLeftx(signConfiguration.getLeftx());
                                pdfSignApparence.setLefty(signConfiguration.getLefty());
                                pdfSignApparence.setLocation(signConfiguration.getLocation());
                                pdfSignApparence.setPage(signConfiguration.getPage());
                                pdfSignApparence.setReason(description);
                                pdfSignApparence.setRightx(signConfiguration.getRightx());
                                pdfSignApparence.setRighty(signConfiguration.getRighty());

                                byte[] bytes = arubaFirmaAutomaticaSignServiceClient.pdfsignatureV2(userName, otp, password, IOUtils.toByteArray(document.getContentStream().getStream()), pdfSignApparence);
                                ContentStreamImpl contentStream = new ContentStreamImpl();
                                contentStream.setStream(new ByteArrayInputStream(bytes));
                                contentStream.setMimeType(document.getContentStreamMimeType());
                                contentStream.setFileName(document.getContentStreamFileName());
                                document.setContentStream(contentStream, true, true);
                                document = document.getObjectOfLatestVersion(false);
                                document.updateProperties(Collections.singletonMap(property, StatoComunicazione.FIRMATO.name()));
                                aclService.setInheritedPermission(bindingSession, nodeRef, Boolean.TRUE);

                                if (property.equalsIgnoreCase(JCONON_ESCLUSIONE_STATO)) {
                                    Optional.ofNullable(cmisService.createAdminSession().getObject(document))
                                            .filter(Document.class::isInstance)
                                            .map(Document.class::cast)
                                            .ifPresent(document1 -> {
                                                final Optional<Folder> application = document1.getParents()
                                                        .stream()
                                                        .findAny()
                                                        .filter(Folder.class::isInstance)
                                                        .map(Folder.class::cast);
                                                if (application.isPresent()) {
                                                    application.get().updateProperties(
                                                        Collections.singletonMap(JCONONPropertyIds.APPLICATION_ESCLUSIONE_RINUNCIA.value(), "N")
                                                    );
                                                }
                                            });
                                }
                            } catch (IOException e) {
                                throw new RuntimeException(e);
                            }
                        });
            }
        } else {
            if (!firmaAlfresco) {
                try {
                    List<byte[]> bytes = new ArrayList<>();
                    List<Document> documents = nodeRefs
                            .stream()
                            .map(s -> session.getObject(s))
                            .filter(Document.class::isInstance)
                            .map(Document.class::cast)
                            .collect(Collectors.toList());

                    for(Document document : documents) {
                        bytes.add(IOUtils.toByteArray(document.getContentStream().getStream()));
                    }
                    it.cnr.si.firmadigitale.firma.arss.stub.PdfSignApparence pdfSignApparence =
                            new it.cnr.si.firmadigitale.firma.arss.stub.PdfSignApparence();
                    pdfSignApparence.setImageBin(IOUtils.toByteArray(Objects.requireNonNull(this.getClass().getResourceAsStream("/firma-digitale-ArubaSign-icona.png"))));
                    pdfSignApparence.setLeftx(signConfiguration.getLeftx());
                    pdfSignApparence.setLefty(signConfiguration.getLefty());
                    pdfSignApparence.setLocation(signConfiguration.getLocation());
                    pdfSignApparence.setPage(signConfiguration.getPage());
                    pdfSignApparence.setReason(description);
                    pdfSignApparence.setRightx(signConfiguration.getRightx());
                    pdfSignApparence.setRighty(signConfiguration.getRighty());

                    bytes = arubaFirmaDigitaleSignServiceClient.pdfsignatureV2Multiple(userName, password, otp, bytes, pdfSignApparence);

                    for (int i = 0; i < bytes.size(); i++) {
                        Document document = documents.get(i);
                        ContentStreamImpl contentStream = new ContentStreamImpl();
                        contentStream.setStream(new ByteArrayInputStream(bytes.get(i)));
                        contentStream.setMimeType(document.getContentStreamMimeType());
                        contentStream.setFileName(document.getContentStreamFileName());
                        document.setContentStream(contentStream, true, true);
                        document = document.getObjectOfLatestVersion(false);
                        document.updateProperties(Collections.singletonMap(property, StatoComunicazione.FIRMATO.name()));
                        aclService.setInheritedPermission(bindingSession, document.getPropertyValue(CoolPropertyIds.ALFCMIS_NODEREF.value()), Boolean.TRUE);

                        if (property.equalsIgnoreCase(JCONON_ESCLUSIONE_STATO)) {
                            Optional.ofNullable(cmisService.createAdminSession().getObject(document))
                                    .filter(Document.class::isInstance)
                                    .map(Document.class::cast)
                                    .ifPresent(document1 -> {
                                        final Optional<Folder> application = document1.getParents()
                                                .stream()
                                                .findAny()
                                                .filter(Folder.class::isInstance)
                                                .map(Folder.class::cast);
                                        if (application.isPresent()) {
                                            application.get().updateProperties(
                                                    Collections.singletonMap(JCONONPropertyIds.APPLICATION_ESCLUSIONE_RINUNCIA.value(), "N")
                                            );
                                        }
                                    });
                        }
                    }
                } catch (Exception e) {
                    LOGGER.error("Cannot sign documents {}", nodeRefs, e);
                    throw new RuntimeException(e);
                }
            } else {
                String link = cmisService.getBaseURL().concat("service/cnr/firma/convocazioni");
                UrlBuilder url = new UrlBuilder(link);

                JSONObject params = new JSONObject();
                params.put("nodes", nodeRefs);
                params.put("userName", userName);
                params.put("password", password);
                params.put("otp", otp);
                params.put("firma", firma);
                params.put("property", property);
                params.put("description", description);

                Response resp = CmisBindingsHelper.getHttpInvoker(bindingSession).invokePOST(url, MimeTypes.JSON.mimetype(),
                        new Output() {
                            @Override
                            public void write(OutputStream out) throws Exception {
                                out.write(params.toString().getBytes());
                            }
                        }, bindingSession);
                int status = resp.getResponseCode();
                if (status == HttpStatus.SC_NOT_FOUND || status == HttpStatus.SC_BAD_REQUEST || status == HttpStatus.SC_INTERNAL_SERVER_ERROR || status == HttpStatus.SC_CONFLICT) {
                    JSONTokener tokenizer = new JSONTokener(resp.getErrorContent());
                    JSONObject jsonObject = new JSONObject(tokenizer);
                    String jsonMessage = jsonObject.getString("message");
                    throw new ClientMessageException(errorSignMessage(jsonMessage));
                }
            }
        }
        return result;
    }


    public void verifyPEC(VerificaPECTask verificaPECTask) {
        Properties props = new Properties();
        props.put("mail.imap.host", pecConfiguration.getHostImap());
        props.put("mail.imap.auth", pecConfiguration.getAuth());
        props.put("mail.imap.ssl.enable", pecConfiguration.getSslEnable());
        props.put("mail.imap.port", pecConfiguration.getPort());
        props.put("mail.imap.socketFactory.class", pecConfiguration.getSocketFactoryClass());
        props.put("mail.imap.connectiontimeout", pecConfiguration.getConnectiontimeout());
        props.put("mail.imap.timeout", pecConfiguration.getTimeout());
        final javax.mail.Session session = javax.mail.Session.getInstance(props);
        URLName urlName = new URLName(pecConfiguration.getUrl());
        Store store = null;
        javax.mail.Folder folder = null;
        try {
            store = session.getStore(urlName);
            store.connect(verificaPECTask.getUserName(), verificaPECTask.getPassword());
            folder = store.getFolder("INBOX");
            folder.open(javax.mail.Folder.READ_ONLY);
            SearchTerm searchTerm = new SubjectTerm("CONSEGNA: " + verificaPECTask.getOggetto());
            List<Message> messages = Arrays.asList(folder.search(searchTerm))
                    .stream()
                    .sorted(Comparator.comparing(o -> {
                        try {
                            return o.getReceivedDate();
                        } catch (MessagingException e) {
                            return null;
                        }
                    })).collect(Collectors.toList());
            for (Message message : messages) {
                final String subjectMessage = message.getSubject();
                try {
                    Optional<String> cmisObjectId = Optional.of(message.getSubject()).
                            map(subject -> subject.indexOf("$$")).
                            filter(index -> index > -1)
                            .map(index -> subjectMessage.substring(index + 3));
                    if (cmisObjectId.isPresent()) {
                        final Date receivedDate = message.getReceivedDate();
                        LOGGER.info("Trovato messaggio sulla PEC con id: {} data spedizione: {} data ricezione: {}",
                                cmisObjectId.get(), verificaPECTask.getSendDate(), receivedDate);
                        if (Optional.ofNullable(verificaPECTask.getSendDate())
                                .map(date -> date.before(receivedDate))
                                .orElse(Boolean.TRUE)) {
                            CmisObject cmisObject = cmisService.createAdminSession().getObject(cmisObjectId.get());
                            if (Optional.ofNullable(cmisObject.getPropertyValue(verificaPECTask.getPropertyName()))
                                    .filter(x -> x.equals(StatoComunicazione.SPEDITO.name())).isPresent()) {
                                Map<String, Object> properties = new HashMap<String, Object>();
                                properties.put(verificaPECTask.getPropertyName(),
                                        subjectMessage.startsWith("AVVISO DI MANCATA CONSEGNA") ?
                                                StatoComunicazione.NON_CONSEGNATO.name() : StatoComunicazione.CONSEGNATO.name());
                                cmisObject.updateProperties(properties);
                            }
                        }
                    }
                } catch (CmisObjectNotFoundException _ex) {
                    LOGGER.error("ERROR while SCAN PEC MAIL cannot find object with subject {}", subjectMessage, _ex);
                }
            }
        } catch (MessagingException e) {
            LOGGER.error("ERROR while SCAN PEC MAIL", e);
        } finally {
            Optional.ofNullable(folder).ifPresent(x -> {
                try {
                    x.close(true);
                } catch (Exception e) {
                    LOGGER.error("CANNOT CLOSE FOLDER", e);
                }
            });
            Optional.ofNullable(store).ifPresent(x -> {
                try {
                    x.close();
                } catch (Exception e) {
                    LOGGER.error("CANNOT CLOSE FOLDER", e);
                }
            });

        }
    }

    public Long inviaConvocazioni(Session session, BindingSession bindingSession, String query, String contexURL, String userId,
                                  String callId, String userName, String password, AddressType addressFromApplication, Boolean pec) throws IOException {
        Folder call = (Folder) session.getObject(callId);
        ItemIterable<QueryResult> convocazioni = session.query(query, false);
        long index = 0;
        String subject = i18NService.getLabel("subject-info", Locale.ITALIAN) +
                i18NService.getLabel("subject-confirm-convocazione", Locale.ITALIAN,
                        call.getProperty(JCONONPropertyIds.CALL_CODICE.value()).getValueAsString());
        for (QueryResult convocazione : convocazioni.getPage(Integer.MAX_VALUE)) {
            Document convocazioneObject = (Document) session.getObject((String) convocazione.getPropertyById(PropertyIds.OBJECT_ID).getFirstValue());
            aclService.setInheritedPermission(bindingSession,
                    convocazioneObject.getProperty(CoolPropertyIds.ALFCMIS_NODEREF.value()).getValueAsString(),
                    true);
            String contentURL = contexURL + "/rest/application/convocazione?nodeRef=" + convocazioneObject.getId();
            if (!pec) {
                addressFromApplication = AddressType.EMAIL;
            }
            String address = obtainAddress(convocazioneObject,
                    "jconon_convocazione:email_pec",
                    "jconon_convocazione:email",
                    addressFromApplication);
            String user = convocazioneObject.<String>getPropertyValue(JCONONPropertyIds.ATTACHMENT_USER.value());

            List<Document> attachmentRelated =
                    Optional.ofNullable(convocazioneObject.<String>getPropertyValue(JCONONPropertyIds.ATTACHMENT_RELATED.value()))
                        .map(s -> Arrays.asList(s.split(",")))
                        .orElse(Collections.emptyList())
                        .stream()
                        .map(s -> session.getObject(s))
                        .filter(Document.class::isInstance)
                        .map(Document.class::cast)
                        .collect(Collectors.toList());
            String content = "Con riferimento alla Sua domanda di partecipazione al concorso indicato in oggetto, si invia in allegato la relativa convocazione.<br><br>";
            content += "<b>É richiesta conferma di ricezione della presente</b> cliccando sul seguente <a href=\"" + contentURL + "\">link</a>, <br/>qualora non dovesse funzionare copi questo [\"" + contentURL + "\"] nella barra degli indirizzi del browser.<br/><br/>";
            content += "Distinti saluti.<br/><br/><br/><hr/>";
            content += "<b>Questo messaggio e' stato generato da un sistema automatico. Si prega di non rispondere.</b><br/><br/>";

            MultiPartEmail simplePECMail = pec ? new SimplePECMail(userName, password):new MultiPartEmail();
            try {
                simplePECMail.setSubject(subject + " $$ " + convocazioneObject.getId());
                if (pec) {
                    simplePECMail.setHostName(pecConfiguration.getHostSmtp());
                    simplePECMail.setFrom(userName);
                } else {
                    final Optional<String> smtpuser = Optional.ofNullable(env.getProperty("mail.smtp.user")).filter(s -> !s.isEmpty());
                    final Optional<String> smtppassword = Optional.ofNullable(env.getProperty("mail.smtp.password")).filter(s -> !s.isEmpty());
                    if (smtpuser.isPresent() && smtppassword.isPresent()) {
                        simplePECMail.setAuthentication(smtpuser.get(),smtppassword.get());
                    }
                    simplePECMail.setHostName(env.getProperty("mail.smtp.host"));
                    simplePECMail.setFrom(env.getProperty("mail.from.default"));
                }
                simplePECMail.setReplyTo(Collections.singleton(new InternetAddress("undisclosed-recipients")));
                simplePECMail.setTo(Collections.singleton(new InternetAddress(address)));
                simplePECMail.attach(new ByteArrayDataSource(new ByteArrayInputStream(content.getBytes()),
                        "text/html"), "", "", EmailAttachment.INLINE);
                simplePECMail.attach(new ByteArrayDataSource(convocazioneObject.getContentStream().getStream(),
                                convocazioneObject.getContentStreamMimeType()),
                        convocazioneObject.getName(), convocazioneObject.getName());
                if (!attachmentRelated.isEmpty()) {
                    for (Document doc : attachmentRelated) {
                        simplePECMail.attach(new ByteArrayDataSource(doc.getContentStream().getStream(),
                                        doc.getContentStreamMimeType()),
                                doc.getName(), doc.getName());
                        aclService.addAcl(
                                bindingSession,
                                doc.getPropertyValue(CoolPropertyIds.ALFCMIS_NODEREF.value()),
                                Stream.of(
                                        new AbstractMap.SimpleEntry<>(user, ACLType.Consumer)
                                ).collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue))
                        );
                    }
                }
                simplePECMail.send();
                pushNotificationService.notifyConvocation(user, call.getProperty(JCONONPropertyIds.CALL_CODICE.value()).getValueAsString());

                Map<String, Object> properties = new HashMap<String, Object>();
                properties.put(JCONON_CONVOCAZIONE_STATO, StatoComunicazione.SPEDITO.name());
                convocazioneObject.updateProperties(properties);
                index++;
            } catch (EmailException | AddressException e) {
                LOGGER.error("Cannot send email to {}", address, e);
                if (e.getCause() instanceof AuthenticationFailedException) {
                    throw new ClientMessageException("Autenticazione fallita controllare username e password!");
                }
            }
            if (Optional.ofNullable(ioClient).isPresent()) {
                Optional<String> fiscalCode =
                        convocazioneObject
                                .getParents()
                                .stream()
                                .findAny()
                                .flatMap(folder -> Optional.ofNullable(
                                            folder.<String>getPropertyValue(JCONONPropertyIds.APPLICATION_CODICE_FISCALE.value())
                                        )
                                );
                if (fiscalCode.isPresent()) {
                    try {
                        NewMessage newMessage = new NewMessage();
                        newMessage.setTimeToLive(7200);
                        newMessage.setFiscalCode(fiscalCode.get());
                        MessageContent2 messageContent2 = new MessageContent2();
                        messageContent2.setSubject(
                                StringUtils.rightPad(
                                        "Bando ".concat(call.getProperty(JCONONPropertyIds.CALL_CODICE.value()).getValueAsString()),
                                        10
                                )
                        );
                        messageContent2.setMarkdown("# Convocazione\n" +
                                "In riferimento alla Sua domanda di partecipazione al concorso indicato in oggetto, Le inviamo la seguente *Convocazione*, che può essere scaricata attraverso il seguente link:\n" +
                                "\n" +
                                "[Scarica la Convocazione]("+contentURL+")\n" +
                                "\n" +
                                "Distinti saluti.");
                        newMessage.setContent(messageContent2);
                        if (Optional.ofNullable(ioClient.getProfile(fiscalCode.get()))
                                .map(limitedProfile -> Optional.ofNullable(limitedProfile.getSenderAllowed()).orElse(Boolean.TRUE))
                                .orElse(Boolean.FALSE)) {
                            final InlineResponse201 inlineResponse201 = ioClient.submitMessageforUser(fiscalCode.get(), newMessage);
                            LOGGER.info("The IO message was successfully sent to {} with Id: {}", fiscalCode.get(), inlineResponse201.getId());
                        }
                    } catch (Exception e) {
                        LOGGER.error("Cannot send IO message to {}", fiscalCode.get(), e);
                    }
                }
            }
        }
        if (pec) {
            callRepository.removeVerificaPECTask(subject);
            callRepository.verificaPECTask(userName, password, subject, JCONON_CONVOCAZIONE_STATO);
        }
        return index;
    }

    public Long inviaEsclusioni(Session session, BindingSession bindingSession, String query, String contexURL,
                                String userId, String callId, String userName, String password, AddressType addressFromApplication, Boolean pec) throws IOException {
        Folder call = (Folder) session.getObject(callId);
        ItemIterable<QueryResult> esclusioni = session.query(query, false);
        String subject = i18NService.getLabel("subject-info", Locale.ITALIAN) +
                i18NService.getLabel("subject-confirm-esclusione",
                        Locale.ITALIAN,
                        call.getProperty(JCONONPropertyIds.CALL_CODICE.value()).getValueAsString());
        long index = 0;
        for (QueryResult esclusione : esclusioni.getPage(Integer.MAX_VALUE)) {
            Document esclusioneObject = (Document) session.getObject((String) esclusione.getPropertyById(PropertyIds.OBJECT_ID).getFirstValue());
            final Optional<Folder> application = esclusioneObject.getParents().stream().findFirst();
            if (application.isPresent() &&
                    !Optional.ofNullable(
                            application.get().getPropertyValue(JCONONPropertyIds.APPLICATION_ESCLUSIONE_RINUNCIA.value())
                    ).isPresent()) {
                Map<String, Serializable> properties = new HashMap<String, Serializable>();
                properties.put(JCONONPropertyIds.APPLICATION_ESCLUSIONE_RINUNCIA.value(), ApplicationService.StatoDomanda.ESCLUSA.getValue());
                cmisService.createAdminSession().getObject(application.get()).updateProperties(properties);
                Map<String, ACLType> acesToRemove = new HashMap<String, ACLType>();
                List<String> groups = getGroupsCallToApplication(call);
                for (String group : groups) {
                    acesToRemove.put(group, ACLType.Contributor);
                }
                aclService.removeAcl(cmisService.getAdminSession(),
                        application.get().getProperty(CoolPropertyIds.ALFCMIS_NODEREF.value()).getValueAsString(), acesToRemove);
            }
            aclService.setInheritedPermission(bindingSession,
                    esclusioneObject.getProperty(CoolPropertyIds.ALFCMIS_NODEREF.value()).getValueAsString(),
                    true);
            String contentURL = contexURL + "/rest/application/esclusione?nodeRef=" + esclusioneObject.getId();
            String user = esclusioneObject.<String>getPropertyValue(JCONONPropertyIds.ATTACHMENT_USER.value());
            List<Document> attachmentRelated =
                    Optional.ofNullable(esclusioneObject.<String>getPropertyValue(JCONONPropertyIds.ATTACHMENT_RELATED.value()))
                            .map(s -> Arrays.asList(s.split(",")))
                            .orElse(Collections.emptyList())
                            .stream()
                            .map(s -> session.getObject(s))
                            .filter(Document.class::isInstance)
                            .map(Document.class::cast)
                            .collect(Collectors.toList());
            if (!pec) {
                addressFromApplication = AddressType.EMAIL;
            }
            String address = obtainAddress(esclusioneObject,
                    "jconon_esclusione:email_pec",
                    "jconon_esclusione:email",
                    addressFromApplication);
            String content = "Con riferimento alla Sua domanda di partecipazione al concorso indicato in oggetto, si invia in allegato la relativa esclusione.<br>";
            content += "Distinti saluti.<br/><br/><br/><hr/>";
            content += "<b>Questo messaggio e' stato generato da un sistema automatico. Si prega di non rispondere.</b><br/><br/>";

            MultiPartEmail simplePECMail = pec ? new SimplePECMail(userName, password):new MultiPartEmail();
            try {
                simplePECMail.setSubject(subject + " $$ " + esclusioneObject.getId());
                if (pec) {
                    simplePECMail.setHostName(pecConfiguration.getHostSmtp());
                    simplePECMail.setFrom(userName);
                } else {
                    final Optional<String> smtpuser = Optional.ofNullable(env.getProperty("mail.smtp.user")).filter(s -> !s.isEmpty());
                    final Optional<String> smtppassword = Optional.ofNullable(env.getProperty("mail.smtp.password")).filter(s -> !s.isEmpty());
                    if (smtpuser.isPresent() && smtppassword.isPresent()) {
                        simplePECMail.setAuthentication(smtpuser.get(),smtppassword.get());
                    }
                    simplePECMail.setHostName(env.getProperty("mail.smtp.host"));
                    simplePECMail.setFrom(env.getProperty("mail.from.default"));
                }
                simplePECMail.setReplyTo(Collections.singleton(new InternetAddress("undisclosed-recipients")));
                simplePECMail.setTo(Collections.singleton(new InternetAddress(address)));
                simplePECMail.attach(new ByteArrayDataSource(new ByteArrayInputStream(content.getBytes()),
                        "text/html"), "", "", EmailAttachment.INLINE);
                simplePECMail.attach(new ByteArrayDataSource(esclusioneObject.getContentStream().getStream(),
                                esclusioneObject.getContentStreamMimeType()),
                        esclusioneObject.getName(), esclusioneObject.getName());
                if (!attachmentRelated.isEmpty()) {
                    for (Document doc : attachmentRelated) {
                        simplePECMail.attach(new ByteArrayDataSource(doc.getContentStream().getStream(),
                                        doc.getContentStreamMimeType()),
                                doc.getName(), doc.getName());
                        aclService.addAcl(
                                bindingSession,
                                doc.getPropertyValue(CoolPropertyIds.ALFCMIS_NODEREF.value()),
                                Stream.of(
                                        new AbstractMap.SimpleEntry<>(user, ACLType.Consumer)
                                ).collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue))
                        );
                    }
                }
                simplePECMail.send();
                pushNotificationService.notifyCommunication(user, call.getProperty(JCONONPropertyIds.CALL_CODICE.value()).getValueAsString());
                Map<String, Object> properties = new HashMap<String, Object>();
                properties.put(JCONON_ESCLUSIONE_STATO, StatoComunicazione.SPEDITO.name());
                esclusioneObject.updateProperties(properties);
                index++;
            } catch (EmailException | AddressException e) {
                LOGGER.error("Cannot send email to {}", address, e);
            }
            if (Optional.ofNullable(ioClient).isPresent()) {
                Optional<String> fiscalCode =
                        esclusioneObject
                                .getParents()
                                .stream()
                                .findAny()
                                .flatMap(folder -> Optional.ofNullable(
                                        folder.<String>getPropertyValue(JCONONPropertyIds.APPLICATION_CODICE_FISCALE.value())
                                        )
                                );
                if (fiscalCode.isPresent()) {
                    try {
                        NewMessage newMessage = new NewMessage();
                        newMessage.setTimeToLive(7200);
                        newMessage.setFiscalCode(fiscalCode.get());
                        MessageContent2 messageContent2 = new MessageContent2();
                        messageContent2.setSubject(
                                StringUtils.rightPad(
                                        "Bando ".concat(call.getProperty(JCONONPropertyIds.CALL_CODICE.value()).getValueAsString()),
                                        10
                                )
                        );
                        messageContent2.setMarkdown("# Esclusione\n" +
                                "In riferimento alla Sua domanda di partecipazione al concorso indicato in oggetto, Le inviamo la seguente *Esclusione*, che può essere scaricata attraverso il seguente link:\n" +
                                "\n" +
                                "[Scarica l'Esclusione]("+contentURL+")\n" +
                                "\n" +
                                "Distinti saluti.");
                        newMessage.setContent(messageContent2);
                        if (Optional.ofNullable(ioClient.getProfile(fiscalCode.get()))
                                .map(limitedProfile -> Optional.ofNullable(limitedProfile.getSenderAllowed()).orElse(Boolean.TRUE))
                                .orElse(Boolean.FALSE)) {
                            final InlineResponse201 inlineResponse201 = ioClient.submitMessageforUser(fiscalCode.get(), newMessage);
                            LOGGER.info("The IO message was successfully sent to {} with Id: {}", fiscalCode.get(), inlineResponse201.getId());
                        }
                    } catch (Exception e) {
                        LOGGER.error("Cannot send IO message to {}", fiscalCode.get(), e);
                    }
                }
            }
        }
        if (pec) {
            callRepository.removeVerificaPECTask(subject);
            callRepository.verificaPECTask(userName, password, subject, JCONON_ESCLUSIONE_STATO);
        }
        return index;
    }

    public List<String> inviaAllegato(Session session, BindingSession bindingSession, String objectId, String contexURL, String userId, String callId, String userName,
                                      String password) throws IOException {
        List<String> result = new ArrayList<String>();
        Folder call = (Folder) session.getObject(callId);
        Document doc = (Document) session.getObject(objectId);
        Criteria criteriaApplications = CriteriaFactory.createCriteria(JCONONFolderType.JCONON_APPLICATION.queryName());
        criteriaApplications.add(Restrictions.inFolder(call.getPropertyValue(PropertyIds.OBJECT_ID)));
        criteriaApplications.add(Restrictions.eq(JCONONPropertyIds.APPLICATION_STATO_DOMANDA.value(), ApplicationService.StatoDomanda.CONFERMATA.getValue()));
        criteriaApplications.add(Restrictions.isNull(JCONONPropertyIds.APPLICATION_ESCLUSIONE_RINUNCIA.value()));
        ItemIterable<QueryResult> attive = criteriaApplications.executeQuery(session, false, session.getDefaultContext());
        for (QueryResult domanda : attive.getPage(Integer.MAX_VALUE)) {
            Folder domandaObject = (Folder) session.getObject((String) domanda.getPropertyById(PropertyIds.OBJECT_ID).getFirstValue());
            String address = Optional.ofNullable(domandaObject.getProperty(JCONONPropertyIds.APPLICATION_EMAIL_PEC_COMUNICAZIONI.value()).getValueAsString()).
                    orElse(domandaObject.getProperty(JCONONPropertyIds.APPLICATION_EMAIL_COMUNICAZIONI.value()).getValueAsString());
            if (env.acceptsProfiles(Profile.DEVELOPMENT.value())) {
                address = env.getProperty("mail.to.error.message");
            }
            SimplePECMail simplePECMail = new SimplePECMail(userName, password);
            simplePECMail.setHostName(pecConfiguration.getHostSmtp());
            simplePECMail.setSubject(i18NService.getLabel("subject-info", Locale.ITALIAN) + i18NService.getLabel("subject-confirm-comunicazione", Locale.ITALIAN, call.getProperty(JCONONPropertyIds.CALL_CODICE.value()).getValueAsString()));
            String content = "Con riferimento alla Sua domanda di partecipazione al concorso indicato in oggetto, si invia in allegato il provvedimento contenente \"" + doc.getType().getDisplayName() + "\"<br>";
            content += "Distinti saluti.<br/><br/><br/><hr/>";
            content += "<b>Questo messaggio e' stato generato da un sistema automatico. Si prega di non rispondere.</b><br/><br/>";
            try {
                simplePECMail.setFrom(userName);
                simplePECMail.setReplyTo(Collections.singleton(new InternetAddress("undisclosed-recipients")));
                simplePECMail.setTo(Collections.singleton(new InternetAddress(address)));
                simplePECMail.attach(new ByteArrayDataSource(new ByteArrayInputStream(content.getBytes()),
                        "text/html"), "", "", EmailAttachment.INLINE);
                simplePECMail.attach(new ByteArrayDataSource(doc.getContentStream().getStream(),
                                doc.getContentStreamMimeType()),
                        doc.getName(), doc.getName());
                simplePECMail.send();
                result.add(address);
            } catch (EmailException | AddressException e) {
                LOGGER.error("Cannot send email to {}", address, e);
            }
        }
        return result;
    }

    private String obtainAddress(Document document, String propertyEmailPec, String propertyEmail, AddressType fromApplication) {
        String address = Optional.ofNullable(document.getProperty(propertyEmailPec).getValueAsString())
                .orElse(document.getProperty(propertyEmail).getValueAsString());
        if (address == null || !fromApplication.equals(AddressType.DOC)) {
            address = document.getParents()
                    .stream()
                    .filter(folder -> folder.getFolderType().getId().equals(JCONONFolderType.JCONON_APPLICATION.value()))
                    .map(application -> Optional.ofNullable(application.getProperty(
                            fromApplication.equals(AddressType.PEC) ? JCONONPropertyIds.APPLICATION_EMAIL_PEC_COMUNICAZIONI.value() :
                                    JCONONPropertyIds.APPLICATION_EMAIL_COMUNICAZIONI.value()).getValueAsString())
                            .orElseGet(() -> {
                                CMISUser applicationUser;
                                try {
                                    applicationUser = userService.loadUserForConfirm(
                                            application.getPropertyValue(JCONONPropertyIds.APPLICATION_USER.value()));
                                } catch (CoolUserFactoryException e) {
                                    throw new ClientMessageException("User not found of application " + application, e);
                                }
                                return applicationUser.getEmail();
                            })
                    ).findFirst().get();
        }
        if (env.acceptsProfiles(Profile.DEVELOPMENT.value())) {
            address = env.getProperty("mail.to.error.message");
        }
        return address;
    }

    public Long inviaComunicazioni(Session session, BindingSession bindingSession, String query, String contexURL, String userId,
                                   String callId, String userName, String password, AddressType addressFromApplication, Boolean pec) throws IOException {
        Folder call = (Folder) session.getObject(callId);
        String subject = i18NService.getLabel("subject-info", Locale.ITALIAN) +
                i18NService.getLabel("subject-confirm-comunicazione",
                        Locale.ITALIAN,
                        call.getProperty(JCONONPropertyIds.CALL_CODICE.value()).getValueAsString());
        ItemIterable<QueryResult> comunicazioni = session.query(query, false);
        long index = 0;
        for (QueryResult comunicazione : comunicazioni.getPage(Integer.MAX_VALUE)) {
            Document comunicazioneObject = (Document) session.getObject((String) comunicazione.getPropertyById(PropertyIds.OBJECT_ID).getFirstValue());
            aclService.setInheritedPermission(bindingSession,
                    comunicazioneObject.getProperty(CoolPropertyIds.ALFCMIS_NODEREF.value()).getValueAsString(),
                    true);
            if (!pec) {
                addressFromApplication = AddressType.EMAIL;
            }
            String address = obtainAddress(comunicazioneObject,
                    "jconon_comunicazione:email_pec",
                    "jconon_comunicazione:email",
                    addressFromApplication);
            String contentURL = contexURL + "/rest/application/comunicazione?nodeRef=" + comunicazioneObject.getId();
            String user = comunicazioneObject.<String>getPropertyValue(JCONONPropertyIds.ATTACHMENT_USER.value());
            List<Document> attachmentRelated =
                    Optional.ofNullable(comunicazioneObject.<String>getPropertyValue(JCONONPropertyIds.ATTACHMENT_RELATED.value()))
                            .map(s -> Arrays.asList(s.split(",")))
                            .orElse(Collections.emptyList())
                            .stream()
                            .map(s -> session.getObject(s))
                            .filter(Document.class::isInstance)
                            .map(Document.class::cast)
                            .collect(Collectors.toList());
            String content = "Con riferimento alla Sua domanda di partecipazione al concorso indicato in oggetto, si invia in allegato la relativa comunicazione.<br><br>";
            content += "<b>É richiesta conferma di ricezione della presente</b> cliccando sul seguente <a href=\"" + contentURL + "\">link</a>, <br/>qualora non dovesse funzionare copi questo [\"" + contentURL + "\"] nella barra degli indirizzi del browser.<br/><br/>";
            content += "Distinti saluti.<br/><br/><br/><hr/>";
            content += "<b>Questo messaggio e' stato generato da un sistema automatico. Si prega di non rispondere.</b><br/><br/>";

            MultiPartEmail simplePECMail = pec ? new SimplePECMail(userName, password):new MultiPartEmail();
            try {
                simplePECMail.setSubject(subject + " $$ " + comunicazioneObject.getId());
                if (pec) {
                    simplePECMail.setHostName(pecConfiguration.getHostSmtp());
                    simplePECMail.setFrom(userName);
                } else {
                    final Optional<String> smtpuser = Optional.ofNullable(env.getProperty("mail.smtp.user")).filter(s -> !s.isEmpty());
                    final Optional<String> smtppassword = Optional.ofNullable(env.getProperty("mail.smtp.password")).filter(s -> !s.isEmpty());
                    if (smtpuser.isPresent() && smtppassword.isPresent()) {
                        simplePECMail.setAuthentication(smtpuser.get(),smtppassword.get());
                    }
                    simplePECMail.setHostName(env.getProperty("mail.smtp.host"));
                    simplePECMail.setFrom(env.getProperty("mail.from.default"));
                }
                simplePECMail.setReplyTo(Collections.singleton(new InternetAddress("undisclosed-recipients")));
                simplePECMail.setTo(Collections.singleton(new InternetAddress(address)));
                simplePECMail.attach(new ByteArrayDataSource(new ByteArrayInputStream(content.getBytes()),
                        "text/html"), "", "", EmailAttachment.INLINE);
                simplePECMail.attach(new ByteArrayDataSource(comunicazioneObject.getContentStream().getStream(),
                                comunicazioneObject.getContentStreamMimeType()),
                        comunicazioneObject.getName(), comunicazioneObject.getName());
                if (!attachmentRelated.isEmpty()) {
                    for (Document doc : attachmentRelated) {
                        simplePECMail.attach(new ByteArrayDataSource(doc.getContentStream().getStream(),
                                        doc.getContentStreamMimeType()),
                                doc.getName(), doc.getName());
                        aclService.addAcl(
                                bindingSession,
                                doc.getPropertyValue(CoolPropertyIds.ALFCMIS_NODEREF.value()),
                                Stream.of(
                                        new AbstractMap.SimpleEntry<>(user, ACLType.Consumer)
                                ).collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue))
                        );
                    }
                }
                simplePECMail.send();
                pushNotificationService.notifyCommunication(user, call.getProperty(JCONONPropertyIds.CALL_CODICE.value()).getValueAsString());
                Map<String, Object> properties = new HashMap<String, Object>();
                properties.put(JCONON_COMUNICAZIONE_STATO, StatoComunicazione.SPEDITO.name());
                comunicazioneObject.updateProperties(properties);
                index++;
            } catch (EmailException | AddressException e) {
                LOGGER.error("Cannot send email to {}", address, e);
            }
            if (Optional.ofNullable(ioClient).isPresent()) {
                Optional<String> fiscalCode =
                        comunicazioneObject
                                .getParents()
                                .stream()
                                .findAny()
                                .flatMap(folder -> Optional.ofNullable(
                                        folder.<String>getPropertyValue(JCONONPropertyIds.APPLICATION_CODICE_FISCALE.value())
                                        )
                                );
                if (fiscalCode.isPresent()) {
                    try {
                        NewMessage newMessage = new NewMessage();
                        newMessage.setTimeToLive(7200);
                        newMessage.setFiscalCode(fiscalCode.get());
                        MessageContent2 messageContent2 = new MessageContent2();
                        messageContent2.setSubject(
                                StringUtils.rightPad(
                                        "Bando ".concat(call.getProperty(JCONONPropertyIds.CALL_CODICE.value()).getValueAsString()),
                                        10
                                )
                        );                        messageContent2.setSubject(
                                StringUtils.rightPad("Bando ".concat(call.getProperty(JCONONPropertyIds.CALL_CODICE.value()).getValueAsString()), 80)
                        );
                        messageContent2.setMarkdown("# Comunicazione\n" +
                                "In riferimento alla Sua domanda di partecipazione al concorso indicato in oggetto, Le inviamo la seguente *Comunicazione*, che può essere scaricata attraverso il seguente link:\n" +
                                "\n" +
                                "[Scarica la Comunicazione]("+contentURL+")\n" +
                                "\n" +
                                "Distinti saluti.");
                        newMessage.setContent(messageContent2);
                        if (Optional.ofNullable(ioClient.getProfile(fiscalCode.get()))
                                .map(limitedProfile -> Optional.ofNullable(limitedProfile.getSenderAllowed()).orElse(Boolean.TRUE))
                                .orElse(Boolean.FALSE)) {
                            final InlineResponse201 inlineResponse201 = ioClient.submitMessageforUser(fiscalCode.get(), newMessage);
                            LOGGER.info("The IO message was successfully sent to {} with Id: {}", fiscalCode.get(),inlineResponse201.getId());
                        }
                    } catch (Exception e) {
                        LOGGER.error("Cannot send IO message to {}", fiscalCode.get(), e);
                    }
                }
            }
        }
        if (pec) {
            callRepository.removeVerificaPECTask(subject);
            callRepository.verificaPECTask(userName, password, subject, JCONON_COMUNICAZIONE_STATO);
        }
        return index;
    }

    public String errorSignMessage(String messageException) {
        if (messageException.contains("0001"))
            return "Errore generico nel processo di firma";
        else if (messageException.contains("0002"))
            return "Parametri non corretti per il tipo di trasporto indicato";
        else if (messageException.contains("0003"))
            return "Errore in fase di verifica delle credenziali";
        else if (messageException.contains("0004"))
            return "Errore nel PIN";
        else if (messageException.contains("0005"))
            return "Tipo di trasporto non valido";
        else if (messageException.contains("0006"))
            return "Tipo di trasporto non autorizzato";
        else if (messageException.contains("0007"))
            return "Profilo Di firma PDF non valido";
        else if (messageException.contains("0008"))
            return "Impossibile completare l'operazione di marcatura temporale (es irraggiungibilit&agrave; del servizio, marche residue terminate, etc..)";
        else if (messageException.contains("0009"))
            return "Credenziali di delega non valide";
        else if (messageException.contains("0010"))
            return "Lo stato dell'utente non è valido (es. utente sospeso)";
        return messageException;
    }

    public Map<String, Object> extractionApplication(Session session, String query, String type, String queryType, String contextURL, String userId) throws IOException {
        List<String> ids = new ArrayList<>();
        Map<String, Object> result = new HashMap<>();
        ItemIterable<QueryResult> queryResults = session.query(query, false);
        for (QueryResult queryResult : queryResults.getPage(Integer.MAX_VALUE)) {
            if (Optional.ofNullable(queryType).filter(s -> s.equals("call")).isPresent()) {
                if (!queryResult.getAllowableActions().getAllowableActions().contains(Action.CAN_CREATE_DOCUMENT)) {
                    continue;
                }
            }
            ids.add(queryResult.getPropertyValueById(PropertyIds.OBJECT_ID));
        }
        CMISUser user = userService.loadUserForConfirm(userId);
        PrintParameterModel parameter = new PrintParameterModel(contextURL, true);
        parameter.setIds(ids);
        parameter.setType(type);
        parameter.setQueryType(queryType);
        parameter.setIndirizzoEmail(user.getEmail());
        parameter.setUserId(userId);
        if (queryType.equalsIgnoreCase("application")) {
            result.put("objectId", printService.extractionApplication(
                    session,
                    ids,
                    type,
                    queryType,
                    contextURL,
                    userId));
        } else {
            queueService.queueApplicationsXLS().add(parameter);
        }
        return result;
    }

    public void visualizzaSchedeNonAnonime(Session session, String id, Locale locale, String contextURL, CMISUser user) throws IOException {
        PrintParameterModel parameter = new PrintParameterModel(contextURL, true);
        parameter.setIds(Arrays.asList(id));
        parameter.setIndirizzoEmail(user.getEmail());
        parameter.setUserId(user.getUserName());
        queueService.queueApplicationsSchedaNonAnonima().add(parameter);
    }

    public Map<String, Object> extractionApplicationFromConvocazioni(Session session, String query, String contextURL, String userId) throws IOException {
        List<String> ids = new ArrayList<String>();
        ItemIterable<QueryResult> convocazioni = session.query(query, false);
        for (QueryResult convocazione : convocazioni.getPage(Integer.MAX_VALUE)) {
            Document convocazioneDoc = (Document) session.getObject(String.valueOf(convocazione.getPropertyById(PropertyIds.OBJECT_ID).getFirstValue()));
            for (Folder application : convocazioneDoc.getParents()) {
                ids.add(application.getId());
            }
        }
        String objectId = printService.extractionApplication(cmisService.createAdminSession(),
                ids.stream().distinct().collect(Collectors.toList()), null, null,
                contextURL, userId);
        Map<String, Object> model = new HashMap<String, Object>();
        model.put("objectId", objectId);
        return model;

    }

    public Map<String, Object> extractionApplicationForSingleCall(Session session, String query, String contexURL, String userId) throws IOException {
        return printService.extractionApplicationForSingleCall(session, query, contexURL, userId);
    }

    public Map<String, Object> extractionApplicationForPunteggi(Session session, String callId, String contexURL, String userId) throws IOException {
        return printService.extractionApplicationForPunteggi(session, callId, contexURL, userId);
    }

    @Async("threadPoolTaskExecutor")
    public void extractionApplicationForPunteggiAsync(Session session, String callId, String contexURL, String userId) throws IOException {
        Map<String, Object> model = printService.extractionApplicationForPunteggi(session, callId, contexURL, userId);
        CMISUser user = userService.loadUserForConfirm(userId);
        EmailMessage message = new EmailMessage();
        message.setBody("<b>Il processo di estrazione è terminato.</b><br>È possibile scaricare il file dal seguente <a href=\"" + contexURL +
                "/rest/content?deleteAfterDownload=true&nodeRef=" + model.get("objectId") + "\">link</a>");
        message.setHtmlBody(true);
        message.setSubject(i18NService.getLabel("subject-info", Locale.ITALIAN) + "Estrazione");
        message.setRecipients(Arrays.asList(user.getEmail()));
        mailService.send(message);
    }

    public Long importEsclusioniFirmate(Session session, HttpServletRequest req, CMISUser user) throws IOException, ParseException {
        final String userId = user.getId();
        long index = 0;
        MultipartHttpServletRequest mRequest = resolver.resolveMultipart(req);
        String idCall = mRequest.getParameter("callId");
        String tipo = mRequest.getParameter("tipo");
        Calendar calDataProtocollo = Calendar.getInstance();
        Date dataProtocollo = StringUtil.CMIS_DATEFORMAT.parse(
                mRequest.getParameter(JCONONPropertyIds.PROTOCOLLO_DATA.value())
        );
        calDataProtocollo.setTime(dataProtocollo);
        String numeroProtocollo = mRequest.getParameter(JCONONPropertyIds.PROTOCOLLO_NUMERO.value());

        MultipartFile file = mRequest.getFile("file");
        if (!Optional.ofNullable(mRequest.getParameterValues("application")).isPresent())
            throw new ClientMessageException("Bisogna selezionare almeno una domanda!");
        String[] applications = mRequest.getParameterValues("application");
        for (String application : applications) {
            Folder applicationObject = (Folder) session.getObject(application);
            Map<String, Object> properties = new HashMap<String, Object>();
            properties.put(PropertyIds.OBJECT_TYPE_ID, JCONONDocumentType.JCONON_ATTACHMENT_ESCLUSIONE.value());
            properties.put(PropertyIds.NAME, file.getOriginalFilename());
            properties.put(JCONONPropertyIds.ATTACHMENT_USER.value(), applicationObject.getPropertyValue(JCONONPropertyIds.APPLICATION_USER.value()));
            properties.put(JCONON_ESCLUSIONE_STATO, StatoComunicazione.FIRMATO.name());
            properties.put("jconon_esclusione:email", applicationObject.getPropertyValue(JCONONPropertyIds.APPLICATION_EMAIL_COMUNICAZIONI.value()));
            properties.put("jconon_esclusione:email_pec", applicationObject.getPropertyValue(JCONONPropertyIds.APPLICATION_EMAIL_PEC_COMUNICAZIONI.value()));
            properties.put(JCONONPropertyIds.PROTOCOLLO_NUMERO.value(), numeroProtocollo);
            properties.put(JCONONPropertyIds.PROTOCOLLO_DATA.value(), calDataProtocollo);

            properties.put(PropertyIds.SECONDARY_OBJECT_TYPE_IDS,
                    Arrays.asList(JCONONPolicyType.JCONON_ATTACHMENT_GENERIC_DOCUMENT.value(),
                            JCONONPolicyType.JCONON_ATTACHMENT_FROM_RDP.value(),
                            JCONONPolicyType.JCONON_PROTOCOLLO.value()));

            ContentStreamImpl contentStream = new ContentStreamImpl();
            contentStream.setStream(file.getInputStream());
            contentStream.setMimeType("application/pdf");
            applicationObject.createDocument(properties, contentStream, VersioningState.MAJOR);


            Map<String, Serializable> propertiesApplication = new HashMap<String, Serializable>();
            propertiesApplication.put("jconon_application:esclusione_rinuncia", tipo.equalsIgnoreCase("RINUNCIA") ? "R" : "E");
            cmisService.createAdminSession().getObject(applicationObject).updateProperties(propertiesApplication);
            Map<String, ACLType> acesToRemove = new HashMap<String, ACLType>();
            List<String> groups = getGroupsCallToApplication(applicationObject.getFolderParent());
            for (String group : groups) {
                acesToRemove.put(group, ACLType.Contributor);
            }
            aclService.removeAcl(cmisService.getAdminSession(),
                    applicationObject.getProperty(CoolPropertyIds.ALFCMIS_NODEREF.value()).getValueAsString(), acesToRemove);
            index++;
        }
        return index;
    }

    /**
     * La domanda deve trovarsi nel bando indicato o in un suo bando figlio: il ruolo dell'utente è verificato su quel
     * bando e non vale per le domande degli altri.
     *
     * @param adminSession sessione amministrativa, per risalire ai bandi anche se l'utente non può leggerli
     */
    public void checkApplicationOfCall(Session adminSession, Folder call, Folder application) {
        String parentId = application.getPropertyValue(PropertyIds.PARENT_ID);
        while (parentId != null) {
            if (parentId.equals(call.getId())) {
                return;
            }
            parentId = adminSession.getObject(parentId).getPropertyValue(PropertyIds.PARENT_ID);
        }
        LOGGER.error("Application {} does not belong to call {}", application.getId(), call.getId());
        throw new ClientMessageException("Non è possibile aggiornare i punteggi, la domanda non appartiene al bando!");
    }

    /** Graduatoria bloccata sul bando indicato o su quello, eventualmente figlio, in cui si trova la domanda. */
    public boolean isGraduatoriaBloccata(Session adminSession, Folder call, Folder application) {
        return isGraduatoriaBloccata(call) ||
                isGraduatoriaBloccata(adminSession.getObject(application.<String>getPropertyValue(PropertyIds.PARENT_ID)));
    }

    private boolean isGraduatoriaBloccata(CmisObject call) {
        return Boolean.TRUE.equals(call.getPropertyValue(JCONONPropertyIds.CALL_GRADUATORIA.value()));
    }

    public String impostaPunteggio(Folder call, Map<String, PropertyDefinition<?>> propertyDefinitions,
                                   Map<String, Object> properties, BigDecimal punteggio,
                                   String propertyCallPunteggio, String propertyCallPunteggioMin, String propertyCallPunteggioLimite,
                                   String propertyApplicationPunteggio, String propertyApplicationFlPunteggio) {
        if (Optional.ofNullable(punteggio).isPresent()) {
            final String labelPunteggio = Optional.ofNullable(call.<String>getPropertyValue(propertyCallPunteggio))
                    .orElse((String) propertyDefinitions.get(propertyCallPunteggio).getDefaultValue().get(0));
            final BigDecimal punteggioMin = Optional.ofNullable(call.<String>getPropertyValue(propertyCallPunteggioMin))
                    .map(s -> Double.valueOf(s))
                    .map(integer -> BigDecimal.valueOf(integer))
                    .orElseThrow(() -> new ClientMessageException("Il punteggio minimo di ammissione per [" + labelPunteggio + "] non è stato impostato!"));
            final BigDecimal punteggioLimite = Optional.ofNullable(call.<String>getPropertyValue(propertyCallPunteggioLimite))
                    .map(s -> Double.valueOf(s))
                    .map(integer -> BigDecimal.valueOf(integer))
                    .orElseThrow(() -> new ClientMessageException("Il punteggio massimo di ammissione per [" + labelPunteggio + "] non è stato impostato!"));
            if (punteggio.compareTo(punteggioLimite) > 0)
                throw new ClientMessageException("Il punteggio [" + punteggio + "] relativo a [" + labelPunteggio + "] supera il massimo [" + punteggioLimite + "]");

            properties.put(propertyApplicationPunteggio, NumberFormat.getNumberInstance(Locale.ITALIAN).format(punteggio));
            final Boolean nonAmmesso = convertIntToBoolean(punteggioMin.compareTo(punteggio));
            properties.put(propertyApplicationFlPunteggio, nonAmmesso);
            if (nonAmmesso)
                return "<p>Candidato non ammesso a [<b>" + labelPunteggio + "</b>]</p>";
        } else {
            properties.put(propertyApplicationPunteggio, null);
            properties.put(propertyApplicationFlPunteggio, Boolean.FALSE);
        }
        return "";
    }

    private Boolean convertIntToBoolean(int i) {
        return i > 0 ? Boolean.TRUE : Boolean.FALSE;
    }

    public Map<String, Object> importApplicationForPunteggi(Session session, HttpServletRequest req, CMISUser user) throws IOException {
        MultipartHttpServletRequest mRequest = resolver.resolveMultipart(req);
        return importApplicationForPunteggi(session, mRequest.getParameter("objectId"), mRequest.getFile("xls"), user);
    }

    /**
     * Importazione dei punteggi dal file Excel estratto con extractionApplicationForPunteggi
     * (usata anche dalle API /openapi/v1, dove il multipart e' gia' risolto da Spring).
     */
    public Map<String, Object> importApplicationForPunteggi(Session session, String idCall, MultipartFile file, CMISUser user) throws IOException {
        final String userId = user.getId();
        LOGGER.debug("Import application for call: {}", idCall);

        Folder callObject = Optional.ofNullable(session.getObject(idCall))
                .filter(Folder.class::isInstance)
                .map(Folder.class::cast)
                .orElseThrow(() -> new ClientMessageException("Call not found with id:" + idCall));

        if (!isMemberOfRDPGroup(user, callObject) && !user.isAdmin()) {
            LOGGER.error("USER:" + userId + " try to importApplicationForPunteggi for call:" + idCall);
            throw new ClientMessageException("USER:" + userId + " try to importApplicationForPunteggi for call:" + idCall);
        }
        Session adminSession = cmisService.createAdminSession();

        if (file == null || file.isEmpty()) {
            throw new ClientMessageException("message.error.attachment.required");
        }
        HSSFWorkbook workbook = new HSSFWorkbook(file.getInputStream());
        int indexRow = 0;
        try {
            HSSFSheet sheet = workbook.getSheetAt(0);
            for (Iterator<Row> iterator = sheet.iterator(); iterator.hasNext(); ) {
                Row row = iterator.next();
                if (indexRow != 0) {
                    String idDomanda = row.getCell(0).getStringCellValue();
                    Folder domanda = Optional.ofNullable(adminSession.getObject(idDomanda))
                            .filter(Folder.class::isInstance)
                            .map(Folder.class::cast)
                            .orElseThrow(() -> new ClientMessageException("Domanda non trovata alla riga:" + row.getRowNum()));
                    checkApplicationOfCall(adminSession, callObject, domanda);
                    if (isGraduatoriaBloccata(adminSession, callObject, domanda)) {
                        throw new ClientMessageException(GRADUATORIA_BLOCCATA);
                    }
                    final Map<String, PropertyDefinition<?>> propertyDefinitions = session.getTypeDefinition("P:jconon_call:aspect_punteggi").getPropertyDefinitions();
                    Map<String, Object> properties = new HashMap<String, Object>();

                    List<Object> aspects = domanda.getProperty(PropertyIds.SECONDARY_OBJECT_TYPE_IDS).getValues();
                    aspects.add(JCONONPolicyType.JCONON_APPLICATION_PUNTEGGI.value());
                    properties.put(PropertyIds.SECONDARY_OBJECT_TYPE_IDS, aspects);

                    final AtomicInteger startCell = new AtomicInteger(9);

                    BigDecimal punteggioTitoli =
                            Optional.ofNullable(callObject.<String>getPropertyValue(JCONONPropertyIds.CALL_PUNTEGGIO_1.value()))
                                    .filter(s1 -> !s1.equalsIgnoreCase(PrintService.VUOTO)).flatMap(s1 -> Optional.ofNullable(row.getCell(startCell.getAndIncrement()))
                                            .map(this::getCellValue)
                                            .filter(s -> !s.isEmpty())
                                            .map(this::getBigDecimal)).orElse(null);
                    BigDecimal punteggioProvaScritta =
                            Optional.ofNullable(callObject.<String>getPropertyValue(JCONONPropertyIds.CALL_PUNTEGGIO_2.value()))
                                    .filter(s1 -> !s1.equalsIgnoreCase(PrintService.VUOTO)).flatMap(s1 -> Optional.ofNullable(row.getCell(startCell.getAndIncrement()))
                                            .map(this::getCellValue)
                                            .filter(s -> !s.isEmpty())
                                            .map(this::getBigDecimal)).orElse(null);
                    BigDecimal punteggioSecondProvaScritta =
                            Optional.ofNullable(callObject.<String>getPropertyValue(JCONONPropertyIds.CALL_PUNTEGGIO_3.value()))
                                    .filter(s1 -> !s1.equalsIgnoreCase(PrintService.VUOTO)).flatMap(s1 -> Optional.ofNullable(row.getCell(startCell.getAndIncrement()))
                                            .map(this::getCellValue)
                                            .filter(s -> !s.isEmpty())
                                            .map(this::getBigDecimal)).orElse(null);
                    BigDecimal punteggioColloquio =
                            Optional.ofNullable(callObject.<String>getPropertyValue(JCONONPropertyIds.CALL_PUNTEGGIO_4.value()))
                                    .filter(s1 -> !s1.equalsIgnoreCase(PrintService.VUOTO)).flatMap(s1 -> Optional.ofNullable(row.getCell(startCell.getAndIncrement()))
                                            .map(this::getCellValue)
                                            .filter(s -> !s.isEmpty())
                                            .map(this::getBigDecimal)).orElse(null);
                    BigDecimal punteggioProvaPratica =
                            Optional.ofNullable(callObject.<String>getPropertyValue(JCONONPropertyIds.CALL_PUNTEGGIO_5.value()))
                                    .filter(s1 -> !s1.equalsIgnoreCase(PrintService.VUOTO)).flatMap(s1 -> Optional.ofNullable(row.getCell(startCell.getAndIncrement()))
                                            .map(this::getCellValue)
                                            .filter(s -> !s.isEmpty())
                                            .map(this::getBigDecimal)).orElse(null);
                    BigDecimal punteggioProva6 =
                            Optional.ofNullable(callObject.<String>getPropertyValue(JCONONPropertyIds.CALL_PUNTEGGIO_6.value()))
                                    .filter(s1 -> !s1.equalsIgnoreCase(PrintService.VUOTO)).flatMap(s1 -> Optional.ofNullable(row.getCell(startCell.getAndIncrement()))
                                            .map(this::getCellValue)
                                            .filter(s -> !s.isEmpty())
                                            .map(this::getBigDecimal)).orElse(null);
                    BigDecimal punteggioProva7 =
                            Optional.ofNullable(callObject.<String>getPropertyValue(JCONONPropertyIds.CALL_PUNTEGGIO_7.value()))
                                    .filter(s1 -> !s1.equalsIgnoreCase(PrintService.VUOTO)).flatMap(s1 -> Optional.ofNullable(row.getCell(startCell.getAndIncrement()))
                                            .map(this::getCellValue)
                                            .filter(s -> !s.isEmpty())
                                            .map(this::getBigDecimal)).orElse(null);
                    //Salto un collonna pdove c'è il totale punteggio
                    startCell.getAndIncrement();
                    BigInteger
                            graduatoria =
                            Optional.ofNullable(row.getCell(startCell.getAndIncrement()))
                                    .map(this::getCellValue)
                                    .filter(s -> !s.isEmpty())
                                    .map(s -> BigInteger.valueOf(Double.valueOf(s).longValue()))
                                    .orElse(null);

                    Optional.ofNullable(row.getCell(startCell.getAndIncrement()))
                            .map(this::getCellValue)
                            .filter(s -> Arrays.asList("V", "I", "S", "R", "").contains(s))
                            .ifPresent(s -> {
                                properties.put(JCONONPropertyIds.APPLICATION_ESITO_CALL.value(), s);
                            });
                    Optional.ofNullable(row.getCell(startCell.getAndIncrement()))
                            .map(this::getCellValue)
                            .ifPresent(s -> {
                                properties.put("jconon_application:punteggio_note", s);
                            });

                    properties.put("jconon_application:graduatoria", graduatoria);
                    impostaPunteggio(callObject, propertyDefinitions, properties, punteggioTitoli,
                            JCONONPropertyIds.CALL_PUNTEGGIO_1.value(), JCONONPropertyIds.CALL_PUNTEGGIO_1_MIN.value(), JCONONPropertyIds.CALL_PUNTEGGIO_1_LIMITE.value(),
                            "jconon_application:punteggio_titoli", "jconon_application:fl_punteggio_titoli");
                    impostaPunteggio(callObject, propertyDefinitions, properties, punteggioProvaScritta,
                            JCONONPropertyIds.CALL_PUNTEGGIO_2.value(), JCONONPropertyIds.CALL_PUNTEGGIO_2_MIN.value(), JCONONPropertyIds.CALL_PUNTEGGIO_2_LIMITE.value(),
                            "jconon_application:punteggio_scritto", "jconon_application:fl_punteggio_scritto");
                    impostaPunteggio(callObject, propertyDefinitions, properties, punteggioSecondProvaScritta,
                            JCONONPropertyIds.CALL_PUNTEGGIO_3.value(), JCONONPropertyIds.CALL_PUNTEGGIO_3_MIN.value(), JCONONPropertyIds.CALL_PUNTEGGIO_3_LIMITE.value(),
                            "jconon_application:punteggio_secondo_scritto", "jconon_application:fl_punteggio_secondo_scritto");
                    impostaPunteggio(callObject, propertyDefinitions, properties, punteggioColloquio,
                            JCONONPropertyIds.CALL_PUNTEGGIO_4.value(), JCONONPropertyIds.CALL_PUNTEGGIO_4_MIN.value(), JCONONPropertyIds.CALL_PUNTEGGIO_4_LIMITE.value(),
                            "jconon_application:punteggio_colloquio", "jconon_application:fl_punteggio_colloquio");
                    impostaPunteggio(callObject, propertyDefinitions, properties, punteggioProvaPratica,
                            JCONONPropertyIds.CALL_PUNTEGGIO_5.value(), JCONONPropertyIds.CALL_PUNTEGGIO_5_MIN.value(), JCONONPropertyIds.CALL_PUNTEGGIO_5_LIMITE.value(),
                            "jconon_application:punteggio_prova_pratica", "jconon_application:fl_punteggio_prova_pratica");
                    impostaPunteggio(callObject, propertyDefinitions, properties, punteggioProva6,
                            JCONONPropertyIds.CALL_PUNTEGGIO_6.value(), JCONONPropertyIds.CALL_PUNTEGGIO_6_MIN.value(), JCONONPropertyIds.CALL_PUNTEGGIO_6_LIMITE.value(),
                            "jconon_application:punteggio_6", "jconon_application:fl_punteggio_6");
                    impostaPunteggio(callObject, propertyDefinitions, properties, punteggioProva7,
                            JCONONPropertyIds.CALL_PUNTEGGIO_7.value(), JCONONPropertyIds.CALL_PUNTEGGIO_7_MIN.value(), JCONONPropertyIds.CALL_PUNTEGGIO_7_LIMITE.value(),
                            "jconon_application:punteggio_7", "jconon_application:fl_punteggio_7");

                    final BigDecimal totalePunteggio = Arrays.asList(
                            Optional.ofNullable(punteggioTitoli).orElse(BigDecimal.ZERO),
                            Optional.ofNullable(punteggioProvaScritta).orElse(BigDecimal.ZERO),
                            Optional.ofNullable(punteggioSecondProvaScritta).orElse(BigDecimal.ZERO),
                            Optional.ofNullable(punteggioColloquio).orElse(BigDecimal.ZERO),
                            Optional.ofNullable(punteggioProvaPratica).orElse(BigDecimal.ZERO),
                            Optional.ofNullable(punteggioProva6).orElse(BigDecimal.ZERO),
                            Optional.ofNullable(punteggioProva7).orElse(BigDecimal.ZERO)
                    ).stream().reduce(BigDecimal.ZERO, BigDecimal::add);
                    properties.put("jconon_application:totale_punteggio", totalePunteggio);

                    domanda.updateProperties(properties);
                    LOGGER.info("Numero riga: {}, aggiornato punteggio sulla domanda {}", indexRow, domanda.getName());
                }
                indexRow++;
            }
        } catch (Exception _ex) {
            LOGGER.error("error call {} user {}", idCall, userId, _ex);
            throw new ClientMessageException(_ex.getMessage());
        } finally {
            workbook.close();
        }
        return Collections.singletonMap("righe", indexRow - 1);
    }

    private BigDecimal getBigDecimal(String s) {
        try {
            return BigDecimal.valueOf(NumberFormat.getNumberInstance(Locale.ITALIAN).parse(s.replace('.', ',')).doubleValue());
        } catch (ParseException e) {
            throw new ClientMessageException("Numero non valido [" + s + "]");
        }
    }

    private String getCellValue(Cell cell) {
        return cell.getCellType() == Cell.CELL_TYPE_NUMERIC ? String.valueOf(cell.getNumericCellValue()) : cell.getStringCellValue();
    }

    private Boolean convertFromString(String s) {
        if (s.equalsIgnoreCase("S") || s.equalsIgnoreCase("Y"))
            return Boolean.TRUE;
        return null;
    }

    public void checkCallHelpdesk(Session session) {
        Criteria criteria = CriteriaFactory.createCriteria(JCONONFolderType.JCONON_CALL.queryName());
        criteria.add(Restrictions.eq(JCONONPropertyIds.CALL_PUBBLICATO.value(), Boolean.TRUE));
        criteria.add(
                Restrictions.le(
                        JCONONPropertyIds.CALL_DATA_INIZIO_INVIO_DOMANDE.value(),
                        ISO8601DATEFORMAT.format(Date.from(LocalDateTime.now().atZone(ZoneId.systemDefault()).toInstant()))
                )
        );
        criteria.add(
                Restrictions.ge(
                        JCONONPropertyIds.CALL_DATA_FINE_INVIO_DOMANDE.value(),
                        ISO8601DATEFORMAT.format(Date.from(LocalDateTime.now().atZone(ZoneId.systemDefault()).toInstant()))
                )
        );
        ItemIterable<QueryResult> bandiAttivi = criteria.executeQuery(session, false, session.getDefaultContext());
        for (QueryResult queryResult : bandiAttivi.getPage(Integer.MAX_VALUE)) {
            Folder call = (Folder) session.getObject((String) queryResult.getPropertyValueById(PropertyIds.OBJECT_ID));
            final Optional<List<User>> usersHelpDeskTecnico = Optional.ofNullable(call.<BigInteger>getPropertyValue(JCONONPropertyIds.CALL_ID_CATEGORIA_TECNICO_HELPDESK.value()))
                    .map(integer -> helpdeskService.getEsperti(integer.intValue()));
            final Optional<List<User>> usersHelpDeskAmministrativo = Optional.ofNullable(call.<BigInteger>getPropertyValue(JCONONPropertyIds.CALL_ID_CATEGORIA_NORMATIVA_HELPDESK.value()))
                    .map(integer -> helpdeskService.getEsperti(integer.intValue()));
            final boolean helpDeskTecnico = usersHelpDeskTecnico.isPresent() && usersHelpDeskTecnico.get().isEmpty();
            final boolean helpDeskAmministrativo = usersHelpDeskAmministrativo.isPresent() && usersHelpDeskAmministrativo.get().isEmpty();
            if (helpDeskTecnico || helpDeskAmministrativo) {
                EmailMessage message = new EmailMessage();
                CMISUser user = userService.loadUserForConfirm(call.getPropertyValue(PropertyIds.CREATED_BY));
                message.setRecipients(Collections.singletonList(user.getEmail()));
                message.setSubject(i18NService.getLabel("subject-info", Locale.ITALY) + i18NService.getLabel("subject-reminder-helpdesk-list", Locale.ITALY,
                        queryResult.getPropertyById(JCONONPropertyIds.CALL_CODICE.value()).getFirstValue(),
                        removeHtmlFromString((String) queryResult.getPropertyById(JCONONPropertyIds.CALL_DESCRIZIONE.value()).getFirstValue())));
                String body = "Attenzione, per il bando in oggetto non risultano valorizzati gli esperti <b>HelpDesk</b>";
                if (helpDeskTecnico) {
                    body += ", nella categoria Tecnica";
                }
                if (helpDeskAmministrativo) {
                    body += ", nella categoria Amministrativa";
                }
                body += ".<br/><br/><b>Si ricorda che non è necessario il salvataggio del bando dopo avere indicato gli esperti.</b>";
                body += ".<br/><br/>Si prega di procedere quanto prima alla loro valorizzazione.";
                message.setBody(body);
                mailService.send(message);
                LOGGER.info("Spedita mail a {} per il bando {} con testo {}", user.getEmail(), message.getSubject(), body);
            }
        }
    }

    public void protocolApplication(Session session) {
        Criteria criteria = CriteriaFactory.createCriteria(JCONONFolderType.JCONON_CALL.queryName());
        criteria.add(
                Restrictions.le(
                    JCONONPropertyIds.CALL_DATA_FINE_INVIO_DOMANDE.value(),
                    ISO8601DATEFORMAT.format(Date.from(LocalDateTime.now().atZone(ZoneId.systemDefault()).toInstant()))
                )
        );
        criteria.add(
                Restrictions.ge(
                    JCONONPropertyIds.CALL_DATA_FINE_INVIO_DOMANDE.value(),
                    ISO8601DATEFORMAT.format(Date.from(LocalDateTime.now().minusDays(1).atZone(ZoneId.systemDefault()).toInstant()))
                )
        );
        ItemIterable<QueryResult> bandi = criteria.executeQuery(session, false, session.getDefaultContext());
        for (QueryResult queryResult : bandi.getPage(Integer.MAX_VALUE)) {
            Folder call = (Folder) session.getObject((String) queryResult.getPropertyValueById(PropertyIds.OBJECT_ID));
            protocolApplication(session, call);
        }
    }

    public void deleteApplicationInitial(Session session) {
        Calendar midNight = Calendar.getInstance();
        midNight.set(Calendar.HOUR, 0);
        midNight.set(Calendar.MINUTE, 0);
        midNight.set(Calendar.SECOND, 0);
        Criteria criteria = CriteriaFactory.createCriteria(JCONONFolderType.JCONON_CALL.queryName());
        criteria.add(Restrictions.le(JCONONPropertyIds.CALL_DATA_FINE_INVIO_DOMANDE.value(), ISO8601DATEFORMAT.format(Calendar.getInstance().getTime())));
        criteria.add(Restrictions.ge(JCONONPropertyIds.CALL_DATA_FINE_INVIO_DOMANDE.value(), ISO8601DATEFORMAT.format(midNight.getTime())));
        ItemIterable<QueryResult> bandi = criteria.executeQuery(session, false, session.getDefaultContext());
        for (QueryResult queryResult : bandi.getPage(Integer.MAX_VALUE)) {
            Folder call = (Folder) session.getObject((String) queryResult.getPropertyValueById(PropertyIds.OBJECT_ID));
            Criteria criteriaDomande = CriteriaFactory.createCriteria(JCONONFolderType.JCONON_APPLICATION.queryName());
            criteriaDomande.add(Restrictions.inFolder(call.getId()));
            criteriaDomande.add(Restrictions.eq(JCONONPropertyIds.APPLICATION_STATO_DOMANDA.value(), ApplicationService.StatoDomanda.INIZIALE.getValue()));
            ItemIterable<QueryResult> domande = criteriaDomande.executeQuery(session, false, session.getDefaultContext());
            if (domande.getTotalNumItems() != 0) {
                for (QueryResult queryResultDomande : domande.getPage(Integer.MAX_VALUE)) {
                    Folder domanda = (Folder) session.getObject((String) queryResultDomande.getPropertyValueById(PropertyIds.OBJECT_ID));
                    LOGGER.info("Delete application initial: {}", domanda.getName());
                    domanda.delete();
                }
            }
        }
    }

    public void protocolApplication(Session session, String statement, String userId) {
        CMISUser user = userService.loadUserForConfirm(userId);
        if (!user.isAdmin())
            return;
        ItemIterable<QueryResult> calls = session.query(statement, false);
        for (QueryResult queryResult : calls) {
            Folder call = (Folder) session.getObject((String) queryResult.getPropertyValueById(PropertyIds.OBJECT_ID));
            protocolApplication(session, call);
        }
    }

    public Long getTotalApplicationSend(Folder call) {
        Iterator<CmisObject> iterator = call.getChildren().iterator();
        int characteristics = Spliterator.DISTINCT | Spliterator.SORTED | Spliterator.ORDERED;
        Spliterator<CmisObject> spliterator = Spliterators.spliteratorUnknownSize(iterator, characteristics);
        boolean parallel = false;
        Stream<CmisObject> children = StreamSupport.stream(spliterator, parallel);
        return children
                .filter(cmisObject -> cmisObject.getType().getId().equals(JCONONFolderType.JCONON_APPLICATION.value()))
                .filter(cmisObject -> cmisObject.getPropertyValue(
                        JCONONPropertyIds.APPLICATION_STATO_DOMANDA.value()).equals(ApplicationService.StatoDomanda.CONFERMATA.getValue()))
                .count();
    }

    public ItemIterable<QueryResult> getApplicationConfirmed(Session session, Folder call) {
        Criteria criteriaDomande = CriteriaFactory.createCriteria(JCONONFolderType.JCONON_APPLICATION.queryName());
        criteriaDomande.add(Restrictions.inTree(call.getId()));
        criteriaDomande.add(Restrictions.eq(JCONONPropertyIds.APPLICATION_STATO_DOMANDA.value(), ApplicationService.StatoDomanda.CONFERMATA.getValue()));
        criteriaDomande.addOrder(Order.asc(JCONONPropertyIds.APPLICATION_COGNOME.value()));
        return criteriaDomande.executeQuery(session, false, session.getDefaultContext());
    }

    public boolean isMacroCall(Folder call) {
        return call.getSecondaryTypes()
                .stream()
                .map(SecondaryType::getId)
                .filter(s -> s.equalsIgnoreCase(JCONONPolicyType.JCONON_MACRO_CALL.value()))
                .findAny().isPresent();
    }

    public void protocolApplication(Session session, Folder call) {
        LOGGER.info("Start protocol application for call {}", call.getName());
        Calendar dataFineDomande = (Calendar) call.getProperty(JCONONPropertyIds.CALL_DATA_FINE_INVIO_DOMANDE.value()).getFirstValue();
        SecondaryType objectTypeProtocollo = (SecondaryType) session.getTypeDefinition("P:jconon_protocollo:common");
        ItemIterable<QueryResult> domande = getApplicationConfirmed(session, call);
        final Long totalNumItems = domande.getTotalNumItems();
        final Long totalApplicationSend = getTotalApplicationSend(call);
        if (!totalNumItems.equals(totalApplicationSend) && !isMacroCall(call)) {
            mailService.sendErrorMessage(
                    "protocol",
                    "ERROR SOLR",
                    "For call " + call.getName() + " IN_TREE: " + totalNumItems + " - TOTAL CHILDREN: " + totalApplicationSend);
        }
        if (totalNumItems != 0) {
            long numProtocollo = protocolRepository.getNumProtocollo(ProtocolRepository.ProtocolRegistry.DOM.name(), String.valueOf(dataFineDomande.get(Calendar.YEAR)));
            try {
                List<Folder> applications = StreamSupport.stream(call.getChildren().spliterator(), false)
                        .filter(cmisObject -> cmisObject.getType().getId().equals(JCONONFolderType.JCONON_APPLICATION.value()))
                        .filter(cmisObject -> cmisObject.getPropertyValue(
                                JCONONPropertyIds.APPLICATION_STATO_DOMANDA.value()).equals(ApplicationService.StatoDomanda.CONFERMATA.getValue()))
                        .filter(Folder.class::isInstance)
                        .map(Folder.class::cast)
                        .collect(Collectors.toList());
                for (Folder domanda : applications) {
                    List<SecondaryType> secondaryTypes = domanda.getSecondaryTypes();
                    if (secondaryTypes.contains(objectTypeProtocollo))
                        continue;
                    numProtocollo++;
                    LOGGER.info("Start protocol application {} with protocol: {}", domanda.getName(), numProtocollo);
                    try {
                        printService.addProtocolToApplication(
                                (Document) session.getObject(competitionService.findAttachmentId(session, domanda.getId(), JCONONDocumentType.JCONON_ATTACHMENT_APPLICATION)),
                                numProtocollo,
                                dataFineDomande.getTime());
                        Map<String, Object> properties = new HashMap<String, Object>();
                        List<String> secondaryTypesId = new ArrayList<String>();
                        for (SecondaryType secondaryType : secondaryTypes) {
                            secondaryTypesId.add(secondaryType.getId());
                        }
                        secondaryTypesId.add(objectTypeProtocollo.getId());
                        properties.put(PropertyIds.SECONDARY_OBJECT_TYPE_IDS, secondaryTypesId);
                        properties.put(JCONONPropertyIds.PROTOCOLLO_NUMERO.value(), String.format("%7s", numProtocollo).replace(' ', '0'));
                        properties.put(JCONONPropertyIds.PROTOCOLLO_DATA.value(), dataFineDomande);
                        domanda.updateProperties(properties);
                    } catch (IOException e) {
                        numProtocollo--;
                        LOGGER.error("Cannot add protocol to application", e);
                    }
                }
            } catch (Exception _ex) {
                LOGGER.error("Cannot add protocol to application", _ex);
            } finally {
                protocolRepository.putNumProtocollo(ProtocolRepository.ProtocolRegistry.DOM.name(), String.valueOf(dataFineDomande.get(Calendar.YEAR)), numProtocollo);
            }
        }
    }

    public Map<String, String> aggiornaProtocolloDomande(Session currentCMISSession, String idCall, Locale locale, String contextURL, CMISUser user) {
        final String userId = user.getId();
        Folder call = (Folder) currentCMISSession.getObject(idCall);
        if (!isMemberOfRDPGroup(user, (Folder) currentCMISSession.getObject(idCall)) && !user.isAdmin() && !isMemberOfConcorsiGroup(user)) {
            LOGGER.error("USER:" + userId + " try to aggiornaProtocolloDomande for call:" + idCall);
            throw new ClientMessageException("USER:" + userId + " try to genera graduatoria for call:" + idCall);
        }
        final Optional<Document> docGraduatoria = Optional.ofNullable(competitionService.findAttachmentId(
                currentCMISSession,
                idCall,
                JCONONDocumentType.JCONON_ATTACHMENT_CALL_CLASSIFICATION))
                .map(s -> currentCMISSession.getObject(s))
                .filter(Document.class::isInstance)
                .map(Document.class::cast);
        final Optional<Document> docScorrimento = Optional.ofNullable(competitionService.findAttachmentId(
                currentCMISSession,
                idCall,
                JCONONDocumentType.JCONON_ATTACHMENT_CALL_RECRUITMENT_PROVISION))
                .map(s -> currentCMISSession.getObject(s))
                .filter(Document.class::isInstance)
                .map(Document.class::cast);

        if (docGraduatoria.isPresent()) {
            aggiornaProtocolloGraduatoria(
                    call,
                    docGraduatoria.get().getPropertyValue(JCONONPropertyIds.PROTOCOLLO_NUMERO.value()),
                    docGraduatoria.get().getPropertyValue(JCONONPropertyIds.PROTOCOLLO_DATA.value())
            );
        } else {
            throw new ClientMessageException(
                    i18NService.getLabel(
                            "message.jconon_call_message_graduatoria_not_found",
                            locale,
                            call.<String>getPropertyValue(JCONONPropertyIds.CALL_CODICE.value())
                    )
            );
        }
        if (docScorrimento.isPresent()) {
            aggiornaProtocolloScorrimento(
                    call,
                    docScorrimento.get().getPropertyValue(JCONONPropertyIds.PROTOCOLLO_NUMERO.value()),
                    docScorrimento.get().getPropertyValue(JCONONPropertyIds.PROTOCOLLO_DATA.value())
            );
        }
        return Stream.of(new String[][]{
                {JCONONPropertyIds.PROTOCOLLO_NUMERO.value(), docGraduatoria.get().getPropertyValue(JCONONPropertyIds.PROTOCOLLO_NUMERO.value())},
                {JCONONPropertyIds.PROTOCOLLO_DATA.value(),
                        docGraduatoria.get().<GregorianCalendar>getPropertyValue(JCONONPropertyIds.PROTOCOLLO_DATA.value())
                                .toZonedDateTime()
                                .format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))
                },
        }).collect(Collectors.toMap(data -> data[0], data -> data[1]));
    }

    public void graduatoria(Session currentCMISSession, String idCall, Locale locale, String contextURL, CMISUser user) {
        final String userId = user.getId();
        Folder call = (Folder) currentCMISSession.getObject(idCall);
        if (!isMemberOfRDPGroup(user, (Folder) currentCMISSession.getObject(idCall)) && !user.isAdmin()) {
            LOGGER.error("USER:" + userId + " try to generaSchedeValutazione for call:" + idCall);
            throw new ClientMessageException("USER:" + userId + " try to genera graduatoria for call:" + idCall);
        }
        OperationContext context = currentCMISSession.getDefaultContext();
        context.setMaxItemsPerPage(Integer.MAX_VALUE);

        Criteria criteriaDomande = CriteriaFactory.createCriteria(JCONONFolderType.JCONON_APPLICATION.queryName());
        criteriaDomande.add(Restrictions.inTree(idCall));
        criteriaDomande.add(Restrictions.eq(JCONONPropertyIds.APPLICATION_STATO_DOMANDA.value(), ApplicationService.StatoDomanda.CONFERMATA.getValue()));
        criteriaDomande.add(Restrictions.isNull(JCONONPropertyIds.APPLICATION_ESCLUSIONE_RINUNCIA.value()));
        ItemIterable<QueryResult> domande = criteriaDomande.executeQuery(currentCMISSession, false, context);
        final Session adminSession = cmisService.createAdminSession();
        Map<String, BigDecimal> result = new HashMap<String, BigDecimal>();
        for (QueryResult item : domande) {
            Folder domanda = (Folder) currentCMISSession.getObject(item.<String>getPropertyValueById(PropertyIds.OBJECT_ID));
            if (Optional.ofNullable(domanda.<Boolean>getPropertyValue(JCONONPropertyIds.APPLICATION_RITIRO.value()))
                    .orElse(Boolean.FALSE)) {
                continue;
            }
            if (isGraduatoriaBloccata(adminSession, call, domanda)) {
                throw new ClientMessageException(GRADUATORIA_BLOCCATA);
            }
            result.put(
                    domanda.getId(),
                    Arrays.asList(
                            printService.formatPunteggio(domanda.getPropertyValue("jconon_application:punteggio_titoli")),
                            printService.formatPunteggio(domanda.getPropertyValue("jconon_application:punteggio_scritto")),
                            printService.formatPunteggio(domanda.getPropertyValue("jconon_application:punteggio_secondo_scritto")),
                            printService.formatPunteggio(domanda.getPropertyValue("jconon_application:punteggio_colloquio")),
                            printService.formatPunteggio(domanda.getPropertyValue("jconon_application:punteggio_prova_pratica")),
                            printService.formatPunteggio(domanda.getPropertyValue("jconon_application:punteggio_6")),
                            printService.formatPunteggio(domanda.getPropertyValue("jconon_application:punteggio_7"))
                    ).stream().reduce(BigDecimal.ZERO, BigDecimal::add)
            );
        }
        int[] idx = {0};
        result.entrySet().stream()
                .sorted(Comparator.comparing(stringBigDecimalEntry -> stringBigDecimalEntry.getValue(), Comparator.reverseOrder()))
                .forEach(stringBigDecimalEntry -> {
                    Map<String, Object> properties = new HashMap<String, Object>();
                    properties.put("jconon_application:graduatoria", ++idx[0]);
                    LOGGER.info("Domanda di {} graduatoria {}", cmisService.createAdminSession().getObject(stringBigDecimalEntry.getKey()).getName(), idx);
                    cmisService.createAdminSession().getObject(stringBigDecimalEntry.getKey()).updateProperties(properties);
                });
    }

    public void printCurriculumStrutturato(Session currentCMISSession, String idCall, Locale locale, String contextURL) {
        OperationContext context = currentCMISSession.getDefaultContext();
        context.setMaxItemsPerPage(Integer.MAX_VALUE);

        Criteria criteriaDomande = CriteriaFactory.createCriteria(JCONONFolderType.JCONON_APPLICATION.queryName());
        criteriaDomande.addColumn(PropertyIds.OBJECT_ID);

        criteriaDomande.add(Restrictions.inTree(idCall));
        criteriaDomande.add(Restrictions.eq(JCONONPropertyIds.APPLICATION_STATO_DOMANDA.value(), ApplicationService.StatoDomanda.CONFERMATA.getValue()));
        criteriaDomande.add(Restrictions.isNull(JCONONPropertyIds.APPLICATION_ESCLUSIONE_RINUNCIA.value()));
        criteriaDomande.add(Restrictions.or(
                Restrictions.isNull(JCONONPropertyIds.APPLICATION_RITIRO.value()),
                Restrictions.eq(JCONONPropertyIds.APPLICATION_RITIRO.value(), Boolean.FALSE)
        ));
        ItemIterable<QueryResult> domande = criteriaDomande.executeQuery(currentCMISSession, false, context);
        for (QueryResult item : domande.getPage(Integer.MAX_VALUE)) {
            String applicationId = item.<String>getPropertyValueById(PropertyIds.OBJECT_ID);
            if (!Optional.ofNullable(competitionService.findAttachmentId(currentCMISSession, applicationId, JCONONDocumentType.JCONON_ATTACHMENT_CURRICULUM_VITAE_STRUTTURATO)).isPresent()) {
                printService.printCurriculumStrutturato(currentCMISSession, applicationId, contextURL, locale);
            }
        }
    }

    public void aggiornaProtocolloGraduatoria(Folder call, String numeroProtocollo, GregorianCalendar dataProtocollo) {
        if (!call.getAllowableActions().getAllowableActions().contains(Action.CAN_UPDATE_PROPERTIES))
            throw new ClientMessageException("message.error.call.cannnot.modify");
        Session session = cmisService.createAdminSession();
        Criteria criteriaApplications = CriteriaFactory.createCriteria(JCONONFolderType.JCONON_APPLICATION.queryName());
        criteriaApplications.add(Restrictions.inFolder(call.getPropertyValue(PropertyIds.OBJECT_ID)));
        criteriaApplications.add(Restrictions.eq(JCONONPropertyIds.APPLICATION_STATO_DOMANDA.value(), ApplicationService.StatoDomanda.CONFERMATA.getValue()));
        criteriaApplications.add(Restrictions.isNull(JCONONPropertyIds.APPLICATION_ESCLUSIONE_RINUNCIA.value()));
        criteriaApplications.add(Restrictions.in(JCONONPropertyIds.APPLICATION_ESITO_CALL.value(), "V", "I", "S"));
        ItemIterable<QueryResult> domande = criteriaApplications.executeQuery(session, false, session.getDefaultContext());
        for (QueryResult item : domande.getPage(Integer.MAX_VALUE)) {
            Folder domanda = (Folder) session.getObject(item.<String>getPropertyValueById(PropertyIds.OBJECT_ID));
            domanda.updateProperties(
                    Stream.of(
                            new AbstractMap.SimpleEntry<>("jconon_application:protocollo_numero_graduatoria", numeroProtocollo),
                            new AbstractMap.SimpleEntry<>("jconon_application:protocollo_data_graduatoria", dataProtocollo))
                            .collect(
                                    HashMap::new,
                                    (m, e) -> m.put(e.getKey(), e.getValue()),
                                    HashMap::putAll
                            )
            );
        }
    }

    public void aggiornaProtocolloScorrimento(Folder call, String numeroProtocollo, GregorianCalendar dataProtocollo) {
        if (!call.getAllowableActions().getAllowableActions().contains(Action.CAN_UPDATE_PROPERTIES))
            throw new ClientMessageException("message.error.call.cannnot.modify");
        Session session = cmisService.createAdminSession();
        Criteria criteriaApplications = CriteriaFactory.createCriteria(JCONONFolderType.JCONON_APPLICATION.queryName());
        criteriaApplications.add(Restrictions.inFolder(call.getPropertyValue(PropertyIds.OBJECT_ID)));
        criteriaApplications.add(Restrictions.eq(JCONONPropertyIds.APPLICATION_STATO_DOMANDA.value(), ApplicationService.StatoDomanda.CONFERMATA.getValue()));
        criteriaApplications.add(Restrictions.isNull(JCONONPropertyIds.APPLICATION_ESCLUSIONE_RINUNCIA.value()));
        criteriaApplications.add(Restrictions.eq(JCONONPropertyIds.APPLICATION_ESITO_CALL.value(), "S"));
        ItemIterable<QueryResult> domande = criteriaApplications.executeQuery(session, false, session.getDefaultContext());
        for (QueryResult item : domande.getPage(Integer.MAX_VALUE)) {
            Folder domanda = (Folder) session.getObject(item.<String>getPropertyValueById(PropertyIds.OBJECT_ID));
            domanda.updateProperties(
                    Stream.of(
                            new AbstractMap.SimpleEntry<>("jconon_application:protocollo_numero_assunzione_idoneo", numeroProtocollo),
                            new AbstractMap.SimpleEntry<>("jconon_application:protocollo_data_assunzione_idoneo", dataProtocollo))
                            .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue))
            );
        }
    }

    public Map<String, List<?>> estraiGraduatorie(Session session, String codice) {
        if (!Optional.ofNullable(codice).isPresent())
            throw new ClientMessageException("Valorizzare il codice del Bando");
        Criteria criteriaCalls = CriteriaFactory.createCriteria(JCONONFolderType.JCONON_CALL.queryName());
        criteriaCalls.addColumn(PropertyIds.OBJECT_ID);
        criteriaCalls.addColumn(JCONONPropertyIds.CALL_CODICE.value());
        criteriaCalls.add(Restrictions.like(JCONONPropertyIds.CALL_CODICE.value(), "%".concat(codice.trim()).concat("%")));
        ItemIterable<QueryResult> calls = criteriaCalls.executeQuery(session, false, session.getDefaultContext());
        Map<String, List<?>> result = new HashMap<String, List<?>>();
        for (QueryResult call : calls.getPage(Integer.MAX_VALUE)) {
            List<Object> apps = new ArrayList<>();
            result.put(call.getPropertyValueById(JCONONPropertyIds.CALL_CODICE.value()), apps);
            Criteria criteriaApplications = CriteriaFactory.createCriteria(JCONONFolderType.JCONON_APPLICATION.queryName());

            criteriaApplications.addColumn(JCONONPropertyIds.APPLICATION_USER.value());
            criteriaApplications.addColumn(JCONONPropertyIds.APPLICATION_NOME.value());
            criteriaApplications.addColumn(JCONONPropertyIds.APPLICATION_COGNOME.value());
            criteriaApplications.addColumn(JCONONPropertyIds.APPLICATION_CODICE_FISCALE.value());
            criteriaApplications.addColumn(JCONONPropertyIds.APPLICATION_TOTALE_PUNTEGGIO.value());
            criteriaApplications.addColumn(JCONONPropertyIds.APPLICATION_GRADUATORIA.value());
            criteriaApplications.addColumn(JCONONPropertyIds.APPLICATION_ESITO_CALL.value());

            criteriaApplications.add(Restrictions.inTree(call.getPropertyValueById(PropertyIds.OBJECT_ID)));
            criteriaApplications.add(Restrictions.eq(JCONONPropertyIds.APPLICATION_STATO_DOMANDA.value(), ApplicationService.StatoDomanda.CONFERMATA.getValue()));
            criteriaApplications.add(Restrictions.isNull(JCONONPropertyIds.APPLICATION_ESCLUSIONE_RINUNCIA.value()));
            criteriaApplications.addOrder(Order.asc(JCONONPropertyIds.APPLICATION_GRADUATORIA.value()));

            ItemIterable<QueryResult> applications = criteriaApplications.executeQuery(session, false, session.getDefaultContext());
            for (QueryResult application : applications.getPage(Integer.MAX_VALUE)) {
                apps.add(application.getProperties()
                        .stream()
                        .collect(Collectors.toMap(
                                PropertyData::getId,
                                PropertyData::getFirstValue,
                                (oldValue, newValue) -> oldValue,
                                Hashtable::new
                        )));
            }
        }
        return result;
    }

    public Integer printWithoutPersonalData(Session session, String callId, String contextURL, Boolean overwrite) throws IOException {
        Criteria criteriaApplications = CriteriaFactory.createCriteria(JCONONFolderType.JCONON_APPLICATION.queryName());
        criteriaApplications.addColumn(PropertyIds.OBJECT_ID);
        criteriaApplications.add(Restrictions.inTree(callId));
        criteriaApplications.add(Restrictions.eq(JCONONPropertyIds.APPLICATION_STATO_DOMANDA.value(), ApplicationService.StatoDomanda.CONFERMATA.getValue()));
        criteriaApplications.add(Restrictions.isNull(JCONONPropertyIds.APPLICATION_ESCLUSIONE_RINUNCIA.value()));
        ItemIterable<QueryResult> applications = criteriaApplications.executeQuery(session, false, session.getDefaultContext());
        int index = 0;
        final BindingSession adminSession = cmisService.getAdminSession();
        for (QueryResult queryResult : applications.getPage(Integer.MAX_VALUE)) {
            final Folder application = (Folder) session.getObject(queryResult.<String>getPropertyValueById(PropertyIds.OBJECT_ID));
            LOGGER.info("Stampa domanda senza dati personali di: {} n. {}", application.getPropertyValue(JCONONPropertyIds.APPLICATION_USER.value()), index);
            printApplicationWithoutPersonalData(adminSession, session, application, contextURL, overwrite);
            index++;
        }
        return index;
    }

    public void printApplicationWithoutPersonalData(BindingSession adminSession, Session session, Folder application, String contextURL, Boolean overwrite) throws IOException {
        final String name = printService.getNameRicevutaReportModel(session, application, Locale.ITALY, "sezioni-valutabili");
        if (!overwrite) {
            if (competitionService.existsDocumentByName(session, application.getId(), name)) {
                return;
            }
        }
        final byte[] bytes = printService.getRicevutaReportModelWithoutPersonalData(
                session,
                application,
                contextURL
        );
        InputStream is = new ByteArrayInputStream(bytes);
        Map<String, Object> properties = new HashMap<String, Object>();
        properties.put(PropertyIds.OBJECT_TYPE_ID, JCONONDocumentType.JCONON_ATTACHMENT_INTEGRATION.value());
        properties.put(PropertyIds.SECONDARY_OBJECT_TYPE_IDS, Stream.of(JCONONPolicyType.JCONON_ATTACHMENT_GENERIC_DOCUMENT.value(),
                JCONONPolicyType.JCONON_ATTACHMENT_FROM_RDP.value()).collect(Collectors.toList()));
        properties.put(PropertyIds.NAME, name);
        ContentStream contentStream = new ContentStreamImpl(name, BigInteger.valueOf(is.available()), "application/pdf", is);
        try {
            final Document document = application.createDocument(properties, contentStream, VersioningState.MAJOR);
            aclService.setInheritedPermission(adminSession, document.getPropertyValue(CoolPropertyIds.ALFCMIS_NODEREF.value()), false);
            Map<String, ACLType> acesGroup = new HashMap<String, ACLType>();
            acesGroup.put(JcononGroups.CONCORSI.group(), ACLType.Consumer);
            aclService.addAcl(adminSession, document.getPropertyValue(CoolPropertyIds.ALFCMIS_NODEREF.value()), acesGroup);
        } catch (CmisContentAlreadyExistsException _ex) {
            StreamSupport.stream(application.getChildren().spliterator(), false)
                    .filter(cmisObject -> cmisObject.getName().equals(name))
                    .filter(Document.class::isInstance)
                    .map(Document.class::cast)
                    .findFirst()
                    .ifPresent(document -> {
                        try {
                            InputStream isUpdate = new ByteArrayInputStream(bytes);
                            ContentStream contentStreamUpdate = new ContentStreamImpl(name, BigInteger.valueOf(isUpdate.available()), "application/pdf", isUpdate);
                            document.setContentStream(contentStreamUpdate, true, true);
                        } catch (IOException e) {
                            throw new RuntimeException(e);
                        }
                    });
        }
    }


    public Map<String, Object> findCalls(Session session, CallParamsDTO params) {
        Map<String, Object> model = new HashMap<String, Object>();
        OperationContext defaultContext = OperationContextUtils.copyOperationContext(session.getDefaultContext());
        Optional.ofNullable(params.getOffset()).ifPresent(defaultContext::setMaxItemsPerPage);
        Criteria criteriaCalls = criteriaCalls(params);
        orderCalls(criteriaCalls, params);
        List<Map<String, Object>> items = new ArrayList<>();
        ItemIterable<QueryResult> calls = criteriaCalls.executeQuery(session, false, defaultContext)
                .skipTo(Optional.ofNullable(params.getPage()).orElse(0) * defaultContext.getMaxItemsPerPage()).getPage(defaultContext.getMaxItemsPerPage());
        final long totalNumItems = calls.getTotalNumItems();
        for (QueryResult result : calls) {
            Map<String, Object> call = CMISUtil.convertToProperties(session.getObject(
                    result.<String>getPropertyValueById(PropertyIds.OBJECT_ID),
                    defaultContext
            ));
            if (Optional.ofNullable(params.getDetailRdP()).orElse(Boolean.FALSE)) {
                List<UserDTO> users;
                try {
                    users = groupService.children(
                            result.getPropertyValueById(JCONONPropertyIds.CALL_RDP.value()),
                            cmisService.getAdminSession()
                    )
                            .stream()
                            .filter(cmisAuthority -> cmisAuthority.getAuthorityType().equalsIgnoreCase("USER"))
                            .map(cmisAuthority -> userService.loadUserForConfirm(cmisAuthority.getShortName()))
                            .map(cmisUser -> UserDTO.builder().build()
                                    .setUserName(cmisUser.getUserName())
                                    .setFirstName(cmisUser.getFirstName())
                                    .setLastName(cmisUser.getLastName())
                                    .setEmail(cmisUser.getEmail())
                                    .setMatricola(cmisUser.getMatricola())
                                    .setEmailesterno(cmisUser.getEmailesterno())
                                    .setEmailcertificatoperpuk(cmisUser.getEmailcertificatoperpuk())
                                    .setCodicefiscale(cmisUser.getCodicefiscale())
                            ).collect(Collectors.toList());
                } catch (CoolUserFactoryException _ex) {
                    users = Collections.emptyList();
                }
                call.put("rdps", users);
            }
            if (Optional.ofNullable(params.getDetailCommission()).orElse(Boolean.FALSE)) {
                List<QueryResult> commissioners = getCommission(session, result.<String>getPropertyValueById(PropertyIds.OBJECT_ID));
                call.put("commissioners", commissioners
                        .stream()
                        .map(queryResult -> UserDTO.builder().build()
                                .setRuolo(
                                        Optional.ofNullable(queryResult.<String>getPropertyValueById(JCONONPropertyIds.COMMISSIONE_RUOLO.value()))
                                                .map(s -> i18NService.getLabel("label.jconon_commissione.ruolo_".concat(s), Locale.ITALY ))
                                                .map(String::toUpperCase)
                                                .orElse(null)
                                )
                                .setUserName(queryResult.getPropertyValueById(JCONONPropertyIds.COMMISSIONE_USERNAME.value()))
                                .setFirstName(queryResult.getPropertyValueById(JCONONPropertyIds.COMMISSIONE_NOME.value()))
                                .setLastName(queryResult.getPropertyValueById(JCONONPropertyIds.COMMISSIONE_COGNOME.value()))
                                .setEmail(queryResult.getPropertyValueById(JCONONPropertyIds.COMMISSIONE_EMAIL.value()))
                        )
                        .collect(Collectors.toList()));
            }
            items.add(call);
        }
        model.put("count", totalNumItems);
        model.put("page", params.getPage());
        model.put("offset", defaultContext.getMaxItemsPerPage());
        model.put("items", items);
        model.put("hasMoreItems", calls.getHasMoreItems());
        return model;
    }


    /** Proprietà ammesse per l'ordinamento dei bandi (chiave usata dal frontend -> proprietà CMIS). */
    private static final Map<String, String> CALL_ORDER_FIELDS = new HashMap<String, String>() {{
        put("scadenza", JCONONPropertyIds.CALL_DATA_FINE_INVIO_DOMANDE.value());
        put("inizio", JCONONPropertyIds.CALL_DATA_INIZIO_INVIO_DOMANDE.value());
        put("codice", JCONONPropertyIds.CALL_CODICE.value());
        put("creazione", PropertyIds.CREATION_DATE);
        put("gazzetta", "jconon_call:data_gu_index");
    }};

    /**
     * Criteri di ricerca dei bandi a partire dai filtri: usati dall'elenco (findCalls)
     * e dalle estrazioni Excel dei bandi filtrati, così da applicare sempre gli stessi filtri.
     */
    public Criteria criteriaCalls(CallParamsDTO params) {
        Criteria criteriaCalls = CriteriaFactory.createCriteria(Optional.ofNullable(params.getType()).orElse(JCONONFolderType.JCONON_CALL.queryName()), "root");
        criteriaCalls.addColumn(PropertyIds.OBJECT_ID);
        Optional.ofNullable(params.getDetailRdP()).filter(aBoolean -> aBoolean).ifPresent(a -> criteriaCalls.addColumn(JCONONPropertyIds.CALL_RDP.value()));
        criteriaCalls.add(Restrictions.inTree(competitionService.getCompetitionFolder().getString("id")));
        if (Optional.ofNullable(params.getFilterType()).isPresent()) {
            if (params.getFilterType().equals(FilterType.active)) {
                criteriaCalls.add(Restrictions.le(JCONONPropertyIds.CALL_DATA_INIZIO_INVIO_DOMANDE.value(),
                        LocalDateTime.now().atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)));
                criteriaCalls.add(
                    Restrictions.or(
                        Restrictions.ge(JCONONPropertyIds.CALL_DATA_FINE_INVIO_DOMANDE.value(),
                                LocalDateTime.now().atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)),
                        Restrictions.isNull(JCONONPropertyIds.CALL_DATA_FINE_INVIO_DOMANDE.value())
                    )
                );
            } else if (params.getFilterType().equals(FilterType.expire)){
                criteriaCalls.add(Restrictions.le(JCONONPropertyIds.CALL_DATA_FINE_INVIO_DOMANDE.value(),
                        LocalDateTime.now().atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)));
            }
        }
        if (Optional.ofNullable(params.getCallCode()).filter(s -> !s.isEmpty()).isPresent()) {
            criteriaCalls.add(Restrictions.contains(JCONONPropertyIds.CALL_CODICE.value(),
                    Optional.of(params.getCallCode())
                        .map(s -> "\'*".concat(s).concat("*\''"))
                        .orElse("")
            ));
        }
        if (Optional.ofNullable(params.getInizioScadenza()).isPresent()) {
            criteriaCalls.add(Restrictions.ge(JCONONPropertyIds.CALL_DATA_FINE_INVIO_DOMANDE.value(),
                    params.getInizioScadenza().atStartOfDay().format(DateTimeFormatter.ISO_DATE_TIME)
            ));
        }
        if (Optional.ofNullable(params.getFineScadenza()).isPresent()) {
            criteriaCalls.add(Restrictions.le(JCONONPropertyIds.CALL_DATA_FINE_INVIO_DOMANDE.value(),
                    params.getFineScadenza().atTime(23,59,59).format(DateTimeFormatter.ISO_DATE_TIME)
            ));
        }
        if (Optional.ofNullable(params.getProfile()).filter(s -> s.length() > 0).isPresent()) {
            Criteria criteriaProfile = criteriaCalls.createCriteria(
                    JCONONPolicyType.JCONON_CALL_ASPECT_INQUADRAMENTO.queryName(),
                    JCONONPolicyType.JCONON_CALL_ASPECT_INQUADRAMENTO.queryName()
            );
            criteriaProfile.addJoinCriterion(Restrictions.eqProperty(
                    criteriaCalls.prefix(PropertyIds.OBJECT_ID),
                    criteriaProfile.prefix(PropertyIds.OBJECT_ID)));

            criteriaProfile.add(Restrictions.eq(
                    JCONONPolicyType.JCONON_CALL_ASPECT_INQUADRAMENTO.queryName().concat(".").concat(JCONONPropertyIds.CALL_PROFILO.value()),
                    params.getProfile())
            );
        }
        if (Optional.ofNullable(params.getGazzetteNumber()).filter(s -> !s.isEmpty()).isPresent() ||
                Optional.ofNullable(params.getGazzetteDate()).isPresent()) {
            Criteria criteriaGU = criteriaCalls.createCriteria(
                    JCONONPolicyType.JCONON_CALL_ASPECT_GU.queryName(),
                    JCONONPolicyType.JCONON_CALL_ASPECT_GU.queryName()
            );
            criteriaGU.addJoinCriterion(Restrictions.eqProperty(
                    criteriaCalls.prefix(PropertyIds.OBJECT_ID),
                    criteriaGU.prefix(PropertyIds.OBJECT_ID)));
            if (Optional.ofNullable(params.getGazzetteNumber()).filter(s -> !s.isEmpty()).isPresent()){
                criteriaGU.add(Restrictions.eq(
                        JCONONPolicyType.JCONON_CALL_ASPECT_GU.queryName().concat(".").concat(JCONONPropertyIds.CALL_NUMERO_GU.value()),
                        params.getGazzetteNumber())
                );
            }
            if (Optional.ofNullable(params.getGazzetteDate()).isPresent()){
                criteriaGU.add(Restrictions.between(
                        JCONONPolicyType.JCONON_CALL_ASPECT_GU.queryName().concat(".").concat(JCONONPropertyIds.CALL_DATA_GU.value()),
                        params.getGazzetteDate().atStartOfDay().format(DateTimeFormatter.ISO_DATE_TIME),
                        params.getGazzetteDate().atTime(23,59,59).format(DateTimeFormatter.ISO_DATE_TIME))
                );
            }
        }
        // filtri aggiuntivi delle installazioni (bulkinfo "all-filters", es. disciplina dei bandi Lincei)
        Optional.ofNullable(params.getExtraFilters()).orElse(Collections.emptyList()).forEach(filter -> {
            final java.util.regex.Matcher matcher = java.util.regex.Pattern
                    .compile("^([a-z][a-z0-9_]*:[a-z][a-z0-9_]*)([=~])(.+)$").matcher(filter.trim());
            if (matcher.matches()) {
                final String value = matcher.group(3);
                criteriaCalls.add("~".equals(matcher.group(2))
                        ? Restrictions.like(matcher.group(1), "%" + value + "%")
                        : Restrictions.eq(matcher.group(1), value));
            }
        });
        if (Optional.ofNullable(params.getNumeroPosti()).isPresent()) {
            criteriaCalls.add(Restrictions.ge(JCONONPropertyIds.CALL_NUMERO_POSTI.value(), params.getNumeroPosti()));
        }
        // nuova Gazzetta Ufficiale (rettifica), come i filtri filter_new_numero_gu / filter_new_data_gu del legacy
        if (Optional.ofNullable(params.getNewGazzetteNumber()).filter(s -> !s.isEmpty()).isPresent() ||
                Optional.ofNullable(params.getNewGazzetteDate()).isPresent()) {
            Criteria criteriaNewGU = criteriaCalls.createCriteria(
                    JCONONPolicyType.JCONON_CALL_ASPECT_GU.queryName(),
                    "newgu"
            );
            criteriaNewGU.addJoinCriterion(Restrictions.eqProperty(
                    criteriaCalls.prefix(PropertyIds.OBJECT_ID),
                    criteriaNewGU.prefix(PropertyIds.OBJECT_ID)));
            if (Optional.ofNullable(params.getNewGazzetteNumber()).filter(s -> !s.isEmpty()).isPresent()) {
                criteriaNewGU.add(Restrictions.eq("newgu.".concat(JCONONPropertyIds.CALL_NEW_NUMERO_GU.value()),
                        params.getNewGazzetteNumber()));
            }
            if (Optional.ofNullable(params.getNewGazzetteDate()).isPresent()) {
                criteriaNewGU.add(Restrictions.between("newgu.".concat(JCONONPropertyIds.CALL_NEW_DATA_GU.value()),
                        params.getNewGazzetteDate().atStartOfDay().format(DateTimeFormatter.ISO_DATE_TIME),
                        params.getNewGazzetteDate().atTime(23, 59, 59).format(DateTimeFormatter.ISO_DATE_TIME)));
            }
        }
        if (Optional.ofNullable(params.getRequirements()).filter(s -> !s.isEmpty()).isPresent()) {
            criteriaCalls.add(Restrictions.contains(JCONONPropertyIds.CALL_REQUISITI.value(),
                    Optional.of(params.getRequirements())
                            .map(s -> "\'*".concat(s).concat("*\''"))
                            .orElse("")
            ));
        }
        if (Optional.ofNullable(params.getStruttura()).filter(s -> !s.isEmpty()).isPresent()) {
            criteriaCalls.add(Restrictions.contains(JCONONPropertyIds.CALL_SEDE.value(),
                    Optional.of(params.getStruttura())
                            .map(s -> "\'*".concat(s).concat("*\''"))
                            .orElse("")
            ));
        }
        if (Optional.ofNullable(params.getSede()).filter(s -> !s.isEmpty()).isPresent()) {
            criteriaCalls.add(Restrictions.contains(JCONONPropertyIds.CALL_STRUTTURA_DESTINATARIA.value(),
                    Optional.of(params.getSede())
                            .map(s -> "\'*".concat(s).concat("*\''"))
                            .orElse("")
            ));
        }
        if (Optional.ofNullable(params.getDallaDataInPA()).isPresent() || Optional.ofNullable(params.getAllaDataInPA()).isPresent()) {
            Criteria criteriaInPA = criteriaCalls.createCriteria(
                    JCONONPolicyType.JCONON_CALL_ASPECT_INPA.queryName(),
                    JCONONPolicyType.JCONON_CALL_ASPECT_INPA.queryName()
            );
            criteriaInPA.addJoinCriterion(Restrictions.eqProperty(
                    criteriaCalls.prefix(PropertyIds.OBJECT_ID),
                    criteriaInPA.prefix(PropertyIds.OBJECT_ID)));
            if (Optional.ofNullable(params.getDallaDataInPA()).isPresent()){
                criteriaInPA.add(Restrictions.ge(
                        JCONONPolicyType.JCONON_CALL_ASPECT_INPA.queryName().concat(".").concat(JCONONPropertyIds.CALL_DATA_INPA.value()),
                        params.getDallaDataInPA().atStartOfDay().format(DateTimeFormatter.ISO_DATE_TIME))
                );
            }
            if (Optional.ofNullable(params.getAllaDataInPA()).isPresent()){
                criteriaInPA.add(Restrictions.le(
                        JCONONPolicyType.JCONON_CALL_ASPECT_INPA.queryName().concat(".").concat(JCONONPropertyIds.CALL_DATA_INPA.value()),
                        params.getAllaDataInPA().atTime(23,59,59).format(DateTimeFormatter.ISO_DATE_TIME))
                );
            }
        }
        if (Optional.ofNullable(params.getDallaDataGraduatoria()).isPresent()) {
            criteriaCalls.add(Restrictions.ge(JCONONPropertyIds.CALL_GRADUATORIA_DATA.value(),
                    params.getDallaDataGraduatoria().atStartOfDay().format(DateTimeFormatter.ISO_DATE_TIME)
            ));
        }
        if (Optional.ofNullable(params.getAllaDataGraduatoria()).isPresent()) {
            criteriaCalls.add(Restrictions.le(JCONONPropertyIds.CALL_GRADUATORIA_DATA.value(),
                    params.getAllaDataGraduatoria().atTime(23,59,59).format(DateTimeFormatter.ISO_DATE_TIME)
            ));
        }

        return criteriaCalls;
    }

    private void orderCalls(Criteria criteriaCalls, CallParamsDTO params) {
        final String field = CALL_ORDER_FIELDS.getOrDefault(
                Optional.ofNullable(params.getOrderBy()).orElse("scadenza"),
                CALL_ORDER_FIELDS.get("scadenza"));
        if (Optional.ofNullable(params.getOrderDirection()).filter(d -> d.equalsIgnoreCase("asc")).isPresent()) {
            criteriaCalls.addOrder(Order.asc(field));
        } else {
            criteriaCalls.addOrder(Order.desc(field));
        }
    }

    /**
     * Estrazione Excel dei bandi filtrati (bandi, commissioni, domande, punteggi, istruttoria):
     * come nel frontend legacy vengono considerati i bandi su cui l'utente può creare documenti,
     * l'elaborazione è asincrona e il link al file viene inviato per email.
     */
    public void extractionFilteredCalls(Session session, CallParamsDTO params, String type, String contextURL, String userId, String frontendURL) {
        final Criteria criteria = criteriaCalls(params);
        final List<String> ids = new ArrayList<>();
        final OperationContext context = OperationContextUtils.copyOperationContext(session.getDefaultContext());
        context.setIncludeAllowableActions(true);
        context.setMaxItemsPerPage(1000);
        for (QueryResult queryResult : criteria.executeQuery(session, false, context).getPage(Integer.MAX_VALUE)) {
            if (Optional.ofNullable(queryResult.getAllowableActions())
                    .map(a -> a.getAllowableActions().contains(Action.CAN_CREATE_DOCUMENT)).orElse(false)) {
                ids.add(queryResult.getPropertyValueById(PropertyIds.OBJECT_ID));
            }
        }
        final CMISUser user = userService.loadUserForConfirm(userId);
        final PrintParameterModel parameter = new PrintParameterModel(contextURL, true);
        parameter.setIds(ids);
        parameter.setType(type);
        parameter.setQueryType("call");
        parameter.setFrontendURL(frontendURL);
        parameter.setIndirizzoEmail(user.getEmail());
        parameter.setUserId(userId);
        queueService.queueApplicationsXLS().add(parameter);
    }

    public long generatePrintAndSave(Session session, String callId, final String contextURL, final Locale locale) {
        final ItemIterable<QueryResult> applicationConfirmed = getApplicationConfirmed(
                session,
                Optional.ofNullable(session.getObject(callId))
                        .filter(Folder.class::isInstance)
                        .map(Folder.class::cast)
                        .orElseThrow(() -> new ClientMessageException("Call not found"))
        );
        for (QueryResult application : applicationConfirmed.getPage(Integer.MAX_VALUE)) {
            printService.printApplicationImmediateAndSave(
                    session,
                    application.getPropertyValueById(PropertyIds.OBJECT_ID),
                    contextURL,
                    locale
            );
        }
        return applicationConfirmed.getTotalNumItems();
    }

    public Integer linkToCallChild(Session session, String callId, String id) {
        int index = 0;
        final Document document = Optional.ofNullable(session.getObject(id))
                .filter(Document.class::isInstance)
                .map(Document.class::cast)
                .orElseThrow(() -> new ClientMessageException("Document not found!"));

        Criteria criteriaCalls = CriteriaFactory.createCriteria(JCONONFolderType.JCONON_CALL.queryName());
        criteriaCalls.addColumn(PropertyIds.OBJECT_ID);
        criteriaCalls.add(Restrictions.inFolder(callId));
        ItemIterable<QueryResult> calls = criteriaCalls.executeQuery(session, false, session.getDefaultContext());
        for (QueryResult queryResult : calls.getPage(Integer.MAX_VALUE)) {
            final String idChild = queryResult.<String>getPropertyValueById(PropertyIds.OBJECT_ID);
            try {
                document.addToFolder(session.getObject(idChild), true);
                index++;
            } catch (CmisRuntimeException _ex) {
                LOGGER.error("Cannot link file with id {} to folder width id {}", id, idChild);
            }
        }
        return index;
    }

    public Integer copyToCallChild(Session session, String callId, String id) {
        int index = 0;
        final Document document = Optional.ofNullable(session.getObject(id))
                .filter(Document.class::isInstance)
                .map(Document.class::cast)
                .orElseThrow(() -> new ClientMessageException("Document not found!"));

        Criteria criteriaCalls = CriteriaFactory.createCriteria(JCONONFolderType.JCONON_CALL.queryName());
        criteriaCalls.addColumn(PropertyIds.OBJECT_ID);
        criteriaCalls.add(Restrictions.inFolder(callId));
        ItemIterable<QueryResult> calls = criteriaCalls.executeQuery(session, false, session.getDefaultContext());
        for (QueryResult queryResult : calls.getPage(Integer.MAX_VALUE)) {
            final String idChild = queryResult.<String>getPropertyValueById(PropertyIds.OBJECT_ID);
            try {
                final Folder folder = Optional.ofNullable(session.getObject(idChild))
                        .filter(Folder.class::isInstance)
                        .map(Folder.class::cast).orElseThrow(() -> new ClientMessageException("Cannot access to child folder!"));
                final Document documentFromSource = folder.createDocumentFromSource(document, Collections.emptyMap(), VersioningState.MAJOR);
                nodeMetadataService.prorogation(documentFromSource);
                index++;
            } catch (CmisRuntimeException|CmisContentAlreadyExistsException _ex) {
                LOGGER.error("Cannot copy file with id {} to folder width id {}", id, idChild, _ex);
            }
        }
        return index;
    }

    public List<QueryResult> getCommission(Session session, String callId) {
        Criteria criteriaCommissions = CriteriaFactory.createCriteria(JCONONDocumentType.JCONON_COMMISSIONE_METADATA.queryName());
        criteriaCommissions.add(Restrictions.inFolder(callId));
        return StreamSupport.stream(criteriaCommissions.executeQuery(session, false, session.getDefaultContext())
                    .getPage(Integer.MAX_VALUE).spliterator(), false)
                    .collect(Collectors.toList());
    }
}
