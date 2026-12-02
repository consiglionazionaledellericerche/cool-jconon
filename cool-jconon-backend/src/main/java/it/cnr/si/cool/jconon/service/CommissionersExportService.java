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

package it.cnr.si.cool.jconon.service;

import it.cnr.cool.mail.MailService;
import it.cnr.cool.mail.model.EmailMessage;
import it.cnr.cool.security.service.UserService;
import it.cnr.cool.security.service.impl.alfresco.CMISUser;
import it.cnr.cool.service.I18nService;
import it.cnr.si.cool.jconon.cmis.model.JCONONDocumentType;
import it.cnr.si.cool.jconon.cmis.model.JCONONFolderType;
import it.cnr.si.cool.jconon.cmis.model.JCONONPropertyIds;
import it.cnr.si.cool.jconon.repository.CacheRepository;
import it.cnr.si.opencmis.criteria.Criteria;
import it.cnr.si.opencmis.criteria.CriteriaFactory;
import it.cnr.si.opencmis.criteria.restrictions.Restrictions;
import org.apache.chemistry.opencmis.client.api.Document;
import org.apache.chemistry.opencmis.client.api.Folder;
import org.apache.chemistry.opencmis.client.api.ItemIterable;
import org.apache.chemistry.opencmis.client.api.OperationContext;
import org.apache.chemistry.opencmis.client.api.QueryResult;
import org.apache.chemistry.opencmis.client.api.Session;
import org.apache.chemistry.opencmis.commons.PropertyIds;
import org.apache.chemistry.opencmis.commons.data.ObjectParentData;
import org.apache.chemistry.opencmis.commons.data.PropertyData;
import org.apache.chemistry.opencmis.commons.enums.BaseTypeId;
import org.apache.chemistry.opencmis.commons.enums.IncludeRelationships;
import org.apache.chemistry.opencmis.commons.enums.VersioningState;
import org.apache.chemistry.opencmis.commons.impl.dataobjects.ContentStreamImpl;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.CreationHelper;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.streaming.SXSSFSheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * Estrazioni Excel dei commissari e dei responsabili del procedimento (pagina Commissari e RdP), in background: il file va nella home dell'utente e il link
 * arriva per email, come l'estrazione delle domande. Due fogli: "Commissari", una riga per persona con il numero di
 * incarichi (dal più alto), e "Incarichi", una riga per incarico con il bando.
 */
@Service
public class CommissionersExportService {
    private static final Logger LOGGER = LoggerFactory.getLogger(CommissionersExportService.class);
    private static final int PAGE = 1000;
    /** Ogni quanti punti percentuali si scrive l'avanzamento nel log. */
    private static final int PROGRESS_STEP = 5;

    /** Thread per leggere in parallelo il bando di ogni incarico (una chiamata CMIS per incarico). */
    @org.springframework.beans.factory.annotation.Value("${commissioners.export.threads:8}")
    private int threads;
    private static final Map<String, String> RUOLI = new HashMap<>();
    private static final List<String> HEAD_PEOPLE = Arrays.asList(
            "Cognome", "Nome", "Nome utente", "Qualifica", "Email", "Numero incarichi");
    private static final List<String> HEAD_RDP = Arrays.asList(
            "Cognome", "Nome", "Nome utente", "Matricola", "Email", "Tipo utenza", "Stato utenza", "Numero bandi");
    private static final List<String> HEAD_RDP_CALLS = Arrays.asList(
            "Cognome", "Nome", "Nome utente", "Codice bando", "Profilo / descrizione", "Struttura", "Sede", "Scadenza");
    private static final String GROUP_PREFIX = "GROUP_";
    private static final List<String> HEAD_ASSIGNMENTS = Arrays.asList(
            "Cognome", "Nome", "Nome utente", "Appellativo", "Qualifica", "Email", "Ruolo",
            "Codice bando", "Profilo / descrizione", "Struttura", "Sede", "Scadenza");

    static {
        RUOLI.put("A_PRE", "Presidente");
        RUOLI.put("B_COM", "Componente");
        RUOLI.put("C_SEG", "Segretario");
        RUOLI.put("D_SUP", "Supplente");
        RUOLI.put("E_DIM", "Dimissionario");
    }

    @Autowired
    private CacheRepository cacheRepository;
    @Autowired
    private UserService userService;
    @Autowired
    private MailService mailService;
    @Autowired
    private I18nService i18NService;

    /**
     * Estrae e invia l'email con il link. Va chiamato attraverso il proxy di Spring perché @Async abbia effetto.
     *
     * @param frontendURL indirizzo del frontend per il link (pagina /download); se assente, il contenuto del backend
     */
    @Async("threadPoolTaskExecutor")
    public void exportAsync(Session session, String userId, String contextURL, String frontendURL) {
        final long start = System.currentTimeMillis();
        CMISUser user = null;
        try {
            user = userService.loadUserForConfirm(userId);
            LOGGER.info("Commissioners export for {}: started", userId);
            final Document document = export(session, user);
            final String link = Optional.ofNullable(frontendURL).filter(url -> !url.isEmpty())
                    .map(url -> url + "/download?deleteAfterDownload=true&nodeRef=" + document.getId() +
                            "&name=" + encode(document.getName()))
                    .orElse(contextURL + "/rest/content?deleteAfterDownload=true&nodeRef=" + document.getId());
            send(user, "Estrazione commissari", body(link));
            LOGGER.info("Commissioners export for {}: completed in {}, mail sent to {}", userId,
                    elapsed(start), user.getEmail());
        } catch (Exception e) {
            LOGGER.error("Commissioners export for {} failed", userId, e);
            if (user != null) {
                send(user, "Estrazione commissari non riuscita",
                        "<p>Gentile utente,</p><p>l'estrazione Excel dei commissari che hai richiesto da Selezioni online " +
                                "non &egrave; andata a buon fine. Riprova pi&ugrave; tardi o contatta l'assistenza.</p>");
            }
        }
    }

    /**
     * Estrazione Excel dei responsabili del procedimento, in background, con l'email del link al termine.
     * Fogli "RdP" (una riga per persona con i dati dell'utenza e il numero di bandi, dal più alto) e "Bandi"
     * (una riga per RdP e bando).
     */
    @Async("threadPoolTaskExecutor")
    public void exportRdpAsync(Session session, org.apache.chemistry.opencmis.client.bindings.spi.BindingSession bindingSession,
                               String userId, String contextURL, String frontendURL) {
        final long start = System.currentTimeMillis();
        CMISUser user = null;
        try {
            user = userService.loadUserForConfirm(userId);
            LOGGER.info("RdP export for {}: started", userId);
            final Document document = exportRdp(session, bindingSession, user);
            final String link = Optional.ofNullable(frontendURL).filter(url -> !url.isEmpty())
                    .map(url -> url + "/download?deleteAfterDownload=true&nodeRef=" + document.getId() +
                            "&name=" + encode(document.getName()))
                    .orElse(contextURL + "/rest/content?deleteAfterDownload=true&nodeRef=" + document.getId());
            send(user, "Estrazione responsabili del procedimento", body(link, "dei responsabili del procedimento",
                    "un foglio con gli RdP, i dati dell'utenza e il numero di bandi e un foglio con tutti i bandi di ogni RdP"));
            LOGGER.info("RdP export for {}: completed in {}, mail sent to {}", userId, elapsed(start), user.getEmail());
        } catch (Exception e) {
            LOGGER.error("RdP export for {} failed", userId, e);
            if (user != null) {
                send(user, "Estrazione responsabili del procedimento non riuscita",
                        "<p>Gentile utente,</p><p>l'estrazione Excel dei responsabili del procedimento che hai richiesto da " +
                                "Selezioni online non &egrave; andata a buon fine. Riprova pi&ugrave; tardi o contatta l'assistenza.</p>");
            }
        }
    }

    private Document exportRdp(Session session, org.apache.chemistry.opencmis.client.bindings.spi.BindingSession bindingSession,
                               CMISUser user) throws Exception {
        final long start = System.currentTimeMillis();
        // 1) tutti i bandi con un gruppo RdP, solo con la query a pagine: gruppo -> bandi
        final OperationContext context = session.createOperationContext();
        context.setMaxItemsPerPage(PAGE);
        context.setCacheEnabled(false);
        final Criteria criteria = CriteriaFactory.createCriteria(JCONONFolderType.JCONON_CALL.queryName());
        criteria.addColumn(PropertyIds.OBJECT_ID);
        criteria.addColumn(JCONONPropertyIds.CALL_RDP.value());
        criteria.addColumn(JCONONPropertyIds.CALL_CODICE.value());
        // jconon_call:profilo è dell'aspect jconon_call:aspect_inquadramento, non del tipo: si legge a parte (profiles)
        criteria.addColumn(JCONONPropertyIds.CALL_DESCRIZIONE.value());
        criteria.addColumn(JCONONPropertyIds.CALL_STRUTTURA_DESTINATARIA.value());
        criteria.addColumn(JCONONPropertyIds.CALL_SEDE.value());
        criteria.addColumn(JCONONPropertyIds.CALL_DATA_FINE_INVIO_DOMANDE.value());
        criteria.add(Restrictions.isNotNull(JCONONPropertyIds.CALL_RDP.value()));
        criteria.add(Restrictions.inTree(cacheRepository.getCompetitionFolder().getId()));
        final Map<String, String> profiles = profiles(session, context, user);
        final Map<String, List<Map<String, String>>> callsByGroup = new HashMap<>();
        final ItemIterable<QueryResult> results = criteria.executeQuery(session, false, context);
        long position = 0;
        long totalCalls = -1;
        while (true) {
            final ItemIterable<QueryResult> page = results.skipTo(position).getPage(PAGE);
            if (totalCalls < 0) {
                totalCalls = page.getTotalNumItems();
                LOGGER.info("RdP export for {}: {} calls to read", user.getId(), totalCalls >= 0 ? totalCalls : "unknown number of");
            }
            int read = 0;
            for (QueryResult result : page) {
                read++;
                final String group = value(result, JCONONPropertyIds.CALL_RDP.value());
                if (group == null) {
                    continue;
                }
                final Map<String, String> call = new HashMap<>();
                call.put("codice", value(result, JCONONPropertyIds.CALL_CODICE.value()));
                call.put("profilo", Optional.ofNullable(profiles.get(value(result, PropertyIds.OBJECT_ID)))
                        .orElse(stripHtml(value(result, JCONONPropertyIds.CALL_DESCRIZIONE.value()))));
                call.put("struttura", stripHtml(value(result, JCONONPropertyIds.CALL_STRUTTURA_DESTINATARIA.value())));
                call.put("sede", stripHtml(value(result, JCONONPropertyIds.CALL_SEDE.value())));
                Optional.ofNullable(result.getPropertyValueById(JCONONPropertyIds.CALL_DATA_FINE_INVIO_DOMANDE.value()))
                        .filter(GregorianCalendar.class::isInstance)
                        .map(GregorianCalendar.class::cast)
                        .ifPresent(date -> call.put("dataFine", date.toZonedDateTime().toLocalDate().format(DateTimeFormatter.ISO_LOCAL_DATE)));
                callsByGroup.computeIfAbsent(group.startsWith(GROUP_PREFIX) ? group.substring(GROUP_PREFIX.length()) : group,
                        k -> new ArrayList<>()).add(call);
            }
            position += read;
            LOGGER.info("RdP export for {}: reading calls {}/{} ({} elapsed)", user.getId(), position,
                    totalCalls >= 0 ? totalCalls : "?", elapsed(start));
            if (read < PAGE || !page.getHasMoreItems()) {
                break;
            }
        }

        // 2) gli RdP (utenti dei gruppi figli di GROUP_RDP_CONCORSO) e, in parallelo, utenza e gruppi di ognuno
        final List<String> members = userService.findMembers(it.cnr.si.cool.jconon.util.JcononGroups.RDP_CONCORSO.group(), bindingSession)
                .stream()
                .filter(Objects::nonNull)
                .filter(member -> !member.startsWith(GROUP_PREFIX))
                .distinct()
                .collect(Collectors.toList());
        final int size = members.size();
        LOGGER.info("RdP export for {}: {} calls with RdP, reading {} RdP accounts with {} threads", user.getId(),
                callsByGroup.values().stream().mapToInt(List::size).sum(), size, threads);
        final Map<String, Map<String, String>> people = new ConcurrentHashMap<>();
        final Map<String, List<Map<String, String>>> rdpCalls = new ConcurrentHashMap<>();
        final AtomicInteger done = new AtomicInteger();
        final AtomicInteger lastPercent = new AtomicInteger(-PROGRESS_STEP);
        final long accountsStart = System.currentTimeMillis();
        final ExecutorService executor = Executors.newFixedThreadPool(Math.max(1, threads), runnable -> {
            final Thread thread = new Thread(runnable, "rdp-export-" + user.getId());
            thread.setDaemon(true);
            return thread;
        });
        try {
            final List<Future<?>> futures = new ArrayList<>(size);
            for (String member : members) {
                futures.add(executor.submit(() -> {
                    final Map<String, String> person = new HashMap<>();
                    person.put("username", member);
                    final List<Map<String, String>> calls = new ArrayList<>();
                    try {
                        final CMISUser rdp = userService.loadUser(member, bindingSession);
                        person.put("cognome", rdp.getLastName());
                        person.put("nome", rdp.getFirstName());
                        person.put("matricola", Optional.ofNullable(rdp.getMatricola()).map(String::valueOf).orElse(null));
                        person.put("email", rdp.getEmail());
                        person.put("tipo", Boolean.TRUE.equals(rdp.getLdapuser()) ? "Utenza CNR" : "Utenza esterna");
                        person.put("stato", Boolean.TRUE.equals(rdp.getDisableAccount()) || Boolean.FALSE.equals(rdp.getEnabled())
                                ? "Disabilitata" : "Attiva");
                        Optional.ofNullable(rdp.getGroups()).orElse(Collections.emptyList()).stream()
                                .map(group -> group.getGroup_name())
                                .filter(Objects::nonNull)
                                .map(name -> name.startsWith(GROUP_PREFIX) ? name.substring(GROUP_PREFIX.length()) : name)
                                .distinct()
                                .map(callsByGroup::get)
                                .filter(Objects::nonNull)
                                .forEach(calls::addAll);
                    } catch (Exception e) {
                        LOGGER.warn("RdP export: user {} not found", member);
                        person.put("stato", "Inesistente");
                    }
                    people.put(member, person);
                    rdpCalls.put(member, calls);
                    progress("RdP export", user, done.incrementAndGet(), size, lastPercent, -1, accountsStart);
                }));
            }
            for (Future<?> future : futures) {
                future.get();
            }
        } finally {
            executor.shutdownNow();
        }
        LOGGER.info("RdP export for {}: 100% read, {} RdP in {}; writing the Excel file", user.getId(), size, elapsed(start));

        final List<String> keys = people.keySet().stream()
                .sorted(Comparator.comparing((String key) -> rdpCalls.get(key).size()).reversed()
                        .thenComparing(key -> normalize(people.get(key).get("cognome")))
                        .thenComparing(key -> normalize(people.get(key).get("nome")))
                        .thenComparing(key -> key))
                .collect(Collectors.toList());
        try (SXSSFWorkbook workbook = new SXSSFWorkbook(200)) {
            final CellStyle head = headStyle(workbook);
            final CellStyle dateStyle = workbook.createCellStyle();
            dateStyle.setDataFormat(workbook.getCreationHelper().createDataFormat().getFormat("dd/mm/yyyy"));
            final Sheet rdpSheet = sheet(workbook, "Responsabili del Procedimento", HEAD_RDP, head);
            final Sheet callsSheet = sheet(workbook, "Bandi", HEAD_RDP_CALLS, head);
            int rdpIndex = 1;
            int callIndex = 1;
            for (String key : keys) {
                final Map<String, String> person = people.get(key);
                final List<Map<String, String>> calls = rdpCalls.get(key);
                final Row row = rdpSheet.createRow(rdpIndex++);
                cells(row, person.get("cognome"), person.get("nome"), person.get("username"), person.get("matricola"),
                        person.get("email"), person.get("tipo"), person.get("stato"));
                row.createCell(7).setCellValue(calls.size());
                calls.sort(Comparator.comparing((Map<String, String> call) -> Optional.ofNullable(call.get("dataFine")).orElse(""))
                        .reversed());
                for (Map<String, String> call : calls) {
                    final Row callRow = callsSheet.createRow(callIndex++);
                    cells(callRow, person.get("cognome"), person.get("nome"), person.get("username"), call.get("codice"),
                            call.get("profilo"), call.get("struttura"), call.get("sede"));
                    Optional.ofNullable(call.get("dataFine")).ifPresent(date -> {
                        final org.apache.poi.ss.usermodel.Cell cell = callRow.createCell(7);
                        cell.setCellValue(java.sql.Date.valueOf(LocalDate.parse(date)));
                        cell.setCellStyle(dateStyle);
                    });
                }
            }
            final ByteArrayOutputStream stream = new ByteArrayOutputStream();
            workbook.write(stream);
            workbook.dispose();
            LOGGER.info("RdP export for {}: Excel file written ({} RdP, {} calls rows, {} KB), saving", user.getId(),
                    keys.size(), callIndex - 1, stream.size() / 1024);
            return save(session, user, stream.toByteArray(), "Responsabili_del_Procedimento");
        }
    }

    /**
     * Profilo dei bandi (id del bando -> profilo), dall'aspect jconon_call:aspect_inquadramento con una query a pagine.
     * Se la query non riesce si usa la descrizione del bando: l'estrazione non si interrompe.
     */
    private Map<String, String> profiles(Session session, OperationContext context, CMISUser user) {
        final Map<String, String> profiles = new HashMap<>();
        try {
            final Criteria criteria = CriteriaFactory.createCriteria("jconon_call:aspect_inquadramento");
            criteria.addColumn(PropertyIds.OBJECT_ID);
            criteria.addColumn(JCONONPropertyIds.CALL_PROFILO.value());
            criteria.add(Restrictions.inTree(cacheRepository.getCompetitionFolder().getId()));
            final ItemIterable<QueryResult> results = criteria.executeQuery(session, false, context);
            long position = 0;
            while (true) {
                final ItemIterable<QueryResult> page = results.skipTo(position).getPage(PAGE);
                int read = 0;
                for (QueryResult result : page) {
                    read++;
                    final String id = value(result, PropertyIds.OBJECT_ID);
                    final String profilo = stripHtml(value(result, JCONONPropertyIds.CALL_PROFILO.value()));
                    if (id != null && profilo != null) {
                        profiles.put(id, profilo);
                    }
                }
                position += read;
                if (read < PAGE || !page.getHasMoreItems()) {
                    break;
                }
            }
            LOGGER.info("RdP export for {}: {} call profiles read", user.getId(), profiles.size());
        } catch (RuntimeException e) {
            LOGGER.warn("RdP export for {}: unable to read the call profiles, the description is used instead: {}",
                    user.getId(), e.getMessage());
        }
        return profiles;
    }

    private Document export(Session session, CMISUser user) throws Exception {
        final OperationContext context = session.createOperationContext();
        context.setMaxItemsPerPage(PAGE);
        context.setCacheEnabled(false);
        final Criteria criteria = CriteriaFactory.createCriteria(JCONONDocumentType.JCONON_COMMISSIONE_METADATA.queryName());
        criteria.addColumn(PropertyIds.OBJECT_ID);
        criteria.addColumn(JCONONPropertyIds.COMMISSIONE_USERNAME.value());
        criteria.addColumn(JCONONPropertyIds.COMMISSIONE_APPELLATIVO.value());
        criteria.addColumn(JCONONPropertyIds.COMMISSIONE_COGNOME.value());
        criteria.addColumn(JCONONPropertyIds.COMMISSIONE_NOME.value());
        criteria.addColumn(JCONONPropertyIds.COMMISSIONE_QUALIFICA.value());
        criteria.addColumn(JCONONPropertyIds.COMMISSIONE_EMAIL.value());
        criteria.addColumn(JCONONPropertyIds.COMMISSIONE_RUOLO.value());
        criteria.add(Restrictions.inTree(cacheRepository.getCompetitionFolder().getId()));

        // 1) tutti gli incarichi, solo con la query a pagine (nessuna chiamata per singolo documento)
        final List<Map<String, String>> assignments = new ArrayList<>();
        final ItemIterable<QueryResult> results = criteria.executeQuery(session, false, context);
        final long start = System.currentTimeMillis();
        long position = 0;
        long total = -1;
        while (true) {
            final ItemIterable<QueryResult> page = results.skipTo(position).getPage(PAGE);
            if (total < 0) {
                total = page.getTotalNumItems();
                LOGGER.info("Commissioners export for {}: {} assignments to read", user.getId(), total >= 0 ? total : "unknown number of");
            }
            int read = 0;
            for (QueryResult result : page) {
                read++;
                final Map<String, String> row = new HashMap<>();
                row.put("id", value(result, PropertyIds.OBJECT_ID));
                row.put("username", value(result, JCONONPropertyIds.COMMISSIONE_USERNAME.value()));
                row.put("appellativo", value(result, JCONONPropertyIds.COMMISSIONE_APPELLATIVO.value()));
                row.put("cognome", value(result, JCONONPropertyIds.COMMISSIONE_COGNOME.value()));
                row.put("nome", value(result, JCONONPropertyIds.COMMISSIONE_NOME.value()));
                row.put("qualifica", value(result, JCONONPropertyIds.COMMISSIONE_QUALIFICA.value()));
                row.put("email", value(result, JCONONPropertyIds.COMMISSIONE_EMAIL.value()));
                row.put("ruolo", Optional.ofNullable(value(result, JCONONPropertyIds.COMMISSIONE_RUOLO.value()))
                        .map(ruolo -> RUOLI.getOrDefault(ruolo, ruolo)).orElse(null));
                if (row.get("username") == null && row.get("cognome") == null && row.get("nome") == null) {
                    continue;
                }
                assignments.add(row);
            }
            position += read;
            LOGGER.info("Commissioners export for {}: reading assignments {}/{} ({} elapsed)", user.getId(), position,
                    total >= 0 ? total : "?", elapsed(start));
            if (read < PAGE || !page.getHasMoreItems()) {
                break;
            }
        }

        // 2) il bando di ogni incarico, in parallelo: una chiamata per documento, i dati del bando letti una volta
        final Map<String, Map<String, String>> calls = new ConcurrentHashMap<>();
        final int size = assignments.size();
        final AtomicInteger done = new AtomicInteger();
        final AtomicInteger lastPercent = new AtomicInteger(-PROGRESS_STEP);
        final long parentsStart = System.currentTimeMillis();
        final ExecutorService executor = Executors.newFixedThreadPool(Math.max(1, threads), runnable -> {
            final Thread thread = new Thread(runnable, "commissioners-export-" + user.getId());
            thread.setDaemon(true);
            return thread;
        });
        LOGGER.info("Commissioners export for {}: reading the call of {} assignments with {} threads", user.getId(), size, threads);
        try {
            final List<Future<?>> futures = new ArrayList<>(size);
            for (Map<String, String> row : assignments) {
                futures.add(executor.submit(() -> {
                    final Map<String, String> call = call(session, row.get("id"), calls);
                    synchronized (row) {
                        row.putAll(call);
                    }
                    progress("Commissioners export", user, done.incrementAndGet(), size, lastPercent, calls.size(), parentsStart);
                }));
            }
            for (Future<?> future : futures) {
                future.get();
            }
        } finally {
            executor.shutdownNow();
        }
        LOGGER.info("Commissioners export for {}: 100% read, {} assignments in {} calls in {}; writing the Excel file",
                user.getId(), assignments.size(), calls.size(), elapsed(start));

        // persone: username se presente, altrimenti cognome e nome; dal numero di incarichi più alto
        final Map<String, Map<String, String>> people = new LinkedHashMap<>();
        final Map<String, Integer> counts = new HashMap<>();
        assignments.forEach(row -> {
            final String key = Optional.ofNullable(row.get("username")).map(u -> u.toLowerCase(Locale.ROOT))
                    .orElse("~" + normalize(row.get("cognome")) + "|" + normalize(row.get("nome")));
            people.putIfAbsent(key, row);
            counts.merge(key, 1, Integer::sum);
        });
        final List<String> keys = people.keySet().stream()
                .sorted(Comparator.comparing((String key) -> counts.get(key)).reversed()
                        .thenComparing(key -> normalize(people.get(key).get("cognome")))
                        .thenComparing(key -> normalize(people.get(key).get("nome"))))
                .collect(Collectors.toList());
        assignments.sort(Comparator.comparing((Map<String, String> row) -> normalize(row.get("cognome")))
                .thenComparing(row -> normalize(row.get("nome")))
                .thenComparing(row -> Optional.ofNullable(row.get("dataFine")).orElse(""), Comparator.reverseOrder()));

        try (SXSSFWorkbook workbook = new SXSSFWorkbook(200)) {
            final CellStyle head = headStyle(workbook);
            final Sheet peopleSheet = sheet(workbook, "Commissari", HEAD_PEOPLE, head);
            int index = 1;
            for (String key : keys) {
                final Map<String, String> person = people.get(key);
                final Row row = peopleSheet.createRow(index++);
                cells(row, person.get("cognome"), person.get("nome"), person.get("username"), person.get("qualifica"),
                        person.get("email"));
                row.createCell(5).setCellValue(counts.get(key));
            }
            final Sheet assignmentsSheet = sheet(workbook, "Incarichi", HEAD_ASSIGNMENTS, head);
            final CreationHelper helper = workbook.getCreationHelper();
            final CellStyle dateStyle = workbook.createCellStyle();
            dateStyle.setDataFormat(helper.createDataFormat().getFormat("dd/mm/yyyy"));
            index = 1;
            for (Map<String, String> assignment : assignments) {
                final Row row = assignmentsSheet.createRow(index++);
                cells(row, assignment.get("cognome"), assignment.get("nome"), assignment.get("username"),
                        assignment.get("appellativo"), assignment.get("qualifica"), assignment.get("email"),
                        assignment.get("ruolo"), assignment.get("codice"), assignment.get("profilo"),
                        assignment.get("struttura"), assignment.get("sede"));
                Optional.ofNullable(assignment.get("dataFine")).ifPresent(date -> {
                    final org.apache.poi.ss.usermodel.Cell cell = row.createCell(11);
                    cell.setCellValue(java.sql.Date.valueOf(LocalDate.parse(date)));
                    cell.setCellStyle(dateStyle);
                });
            }
            final ByteArrayOutputStream stream = new ByteArrayOutputStream();
            workbook.write(stream);
            workbook.dispose();
            LOGGER.info("Commissioners export for {}: Excel file written ({} people, {} assignments, {} KB), saving", user.getId(),
                    keys.size(), assignments.size(), stream.size() / 1024);
            return save(session, user, stream.toByteArray(), "Commissari");
        }
    }

    /** Bando del documento del commissario: una sola chiamata per documento, i dati del bando restano in memoria. */
    private Map<String, String> call(Session session, String documentId, Map<String, Map<String, String>> calls) {
        if (documentId == null) {
            return Collections.emptyMap();
        }
        try {
            final String filter = String.join(",", PropertyIds.OBJECT_ID, JCONONPropertyIds.CALL_CODICE.value(),
                    JCONONPropertyIds.CALL_PROFILO.value(), JCONONPropertyIds.CALL_DESCRIZIONE.value(),
                    JCONONPropertyIds.CALL_STRUTTURA_DESTINATARIA.value(), JCONONPropertyIds.CALL_SEDE.value(),
                    JCONONPropertyIds.CALL_DATA_FINE_INVIO_DOMANDE.value());
            final List<ObjectParentData> parents = session.getBinding().getNavigationService().getObjectParents(
                    session.getRepositoryInfo().getId(), documentId, filter, false, IncludeRelationships.NONE,
                    "cmis:none", false, null);
            if (parents == null || parents.isEmpty() || parents.get(0).getObject() == null) {
                return Collections.emptyMap();
            }
            final Map<String, PropertyData<?>> properties = parents.get(0).getObject().getProperties().getProperties();
            final String callId = first(properties.get(PropertyIds.OBJECT_ID));
            if (callId == null) {
                return Collections.emptyMap();
            }
            return calls.computeIfAbsent(callId, id -> {
                final Map<String, String> call = new HashMap<>();
                call.put("codice", first(properties.get(JCONONPropertyIds.CALL_CODICE.value())));
                call.put("profilo", Optional.ofNullable(first(properties.get(JCONONPropertyIds.CALL_PROFILO.value())))
                        .orElse(stripHtml(first(properties.get(JCONONPropertyIds.CALL_DESCRIZIONE.value())))));
                call.put("struttura", stripHtml(first(properties.get(JCONONPropertyIds.CALL_STRUTTURA_DESTINATARIA.value()))));
                call.put("sede", stripHtml(first(properties.get(JCONONPropertyIds.CALL_SEDE.value()))));
                Optional.ofNullable(properties.get(JCONONPropertyIds.CALL_DATA_FINE_INVIO_DOMANDE.value()))
                        .map(PropertyData::getFirstValue)
                        .filter(GregorianCalendar.class::isInstance)
                        .map(GregorianCalendar.class::cast)
                        .ifPresent(date -> call.put("dataFine", date.toZonedDateTime().toLocalDate().format(DateTimeFormatter.ISO_LOCAL_DATE)));
                return call;
            });
        } catch (RuntimeException e) {
            LOGGER.warn("Unable to read the call of commission member {}", documentId, e);
            return Collections.emptyMap();
        }
    }

    /**
     * Salva il file nella home dell'utente con un nome parlante e la data e l'ora dell'estrazione
     * (es. Responsabili_del_Procedimento_01-12-2026_14.35.xlsx). Lo stesso nome va nel contenuto, da cui il download
     * prende il nome del file; se esiste già (due estrazioni nello stesso minuto) si aggiungono i secondi.
     */
    private Document save(Session session, CMISUser user, byte[] content, String prefix) {
        final java.time.LocalDateTime now = java.time.LocalDateTime.now();
        final String minute = prefix + "_" + now.format(DateTimeFormatter.ofPattern("dd-MM-yyyy_HH.mm"));
        final Folder home = (Folder) session.getObject(user.getHomeFolder());
        final List<String> names = Arrays.asList(minute + ".xlsx",
                minute + "." + now.format(DateTimeFormatter.ofPattern("ss")) + ".xlsx",
                minute + "_" + UUID.randomUUID().toString().substring(0, 8) + ".xlsx");
        for (int i = 0; ; i++) {
            final String name = names.get(i);
            final ContentStreamImpl contentStream = new ContentStreamImpl();
            contentStream.setFileName(name);
            contentStream.setMimeType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
            contentStream.setStream(new ByteArrayInputStream(content));
            contentStream.setLength(java.math.BigInteger.valueOf(content.length));
            final Map<String, Object> properties = new HashMap<>();
            properties.put(PropertyIds.NAME, name);
            properties.put(PropertyIds.OBJECT_TYPE_ID, BaseTypeId.CMIS_DOCUMENT.value());
            try {
                return home.createDocument(properties, contentStream, VersioningState.MAJOR);
            } catch (org.apache.chemistry.opencmis.commons.exceptions.CmisContentAlreadyExistsException e) {
                if (i == names.size() - 1) {
                    throw e;
                }
            }
        }
    }

    private static String encode(String value) {
        try {
            return java.net.URLEncoder.encode(Optional.ofNullable(value).orElse(""), "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            return "";
        }
    }

    private void send(CMISUser user, String subject, String body) {
        if (user.getEmail() == null || user.getEmail().isEmpty()) {
            LOGGER.warn("User {} has no email: commissioners export mail not sent", user.getId());
            return;
        }
        try {
            final EmailMessage message = new EmailMessage();
            message.setRecipients(Collections.singletonList(user.getEmail()));
            message.setSubject(i18NService.getLabel("subject-info", Locale.ITALIAN) + subject);
            message.setBody(body);
            message.setHtmlBody(true);
            mailService.send(message);
        } catch (Exception e) {
            LOGGER.error("Unable to send the commissioners export mail to {}", user.getId(), e);
        }
    }

    /** Avanzamento ogni PROGRESS_STEP punti percentuali (una sola riga per scaglione anche con più thread). */
    private static void progress(String what, CMISUser user, int done, int total, AtomicInteger lastPercent, int calls, long start) {
        if (total <= 0) {
            return;
        }
        final int percent = (int) ((long) done * 100 / total);
        final int step = percent - percent % PROGRESS_STEP;
        final int previous = lastPercent.get();
        if (step > previous && step < 100 && lastPercent.compareAndSet(previous, step)) {
            LOGGER.info("{} for {}: {}% ({}/{}{}, {} elapsed{})", what, user.getId(), step, done, total,
                    calls >= 0 ? ", " + calls + " calls" : "", elapsed(start), remaining(start, done, total));
        }
    }

    /** Tempo trascorso in forma leggibile (es. 2m 05s). */
    private static String elapsed(long start) {
        final long seconds = (System.currentTimeMillis() - start) / 1000;
        return seconds >= 60 ? String.format("%dm %02ds", seconds / 60, seconds % 60) : seconds + "s";
    }

    /** Stima del tempo che resta, in proporzione agli incarichi già letti. */
    private static String remaining(long start, long done, long total) {
        // stima solo dopo almeno l'1% del lavoro: prima sarebbe inattendibile
        if (done <= 0 || done >= total || done * 100 < total) {
            return "";
        }
        final long millis = (System.currentTimeMillis() - start) * (total - done) / done;
        final long seconds = millis / 1000;
        return ", about " + (seconds >= 60 ? String.format("%dm %02ds", seconds / 60, seconds % 60) : seconds + "s") + " left";
    }

    private static String body(String link) {
        return body(link, "dei commissari",
                "un foglio con i commissari e il numero di incarichi e un foglio con tutti gli incarichi");
    }

    private static String body(String link, String what, String content) {
        return "<div style=\"font-family:Arial,Helvetica,sans-serif;font-size:14px;color:#17324d;line-height:1.5\">" +
                "<p>Gentile utente,</p>" +
                "<p>l'estrazione Excel <b>" + what + "</b> che hai richiesto da Selezioni online &egrave; stata completata. " +
                "Il file contiene " + content + ".</p>" +
                "<p style=\"margin:24px 0\"><a href=\"" + link + "\" style=\"background:#0066cc;color:#ffffff;padding:10px 18px;" +
                "border-radius:4px;text-decoration:none;font-weight:bold\">Scarica il file</a></p>" +
                "<p>Per scaricarlo occorre aver effettuato l'accesso a Selezioni online con la stessa utenza che ha richiesto l'estrazione. " +
                "Il file pu&ograve; essere scaricato <b>una sola volta</b>: dopo il download viene eliminato.</p>" +
                "<p style=\"font-size:12px;color:#5d7083\">Se il pulsante non funziona copia questo indirizzo nel browser:<br>" + link + "</p>" +
                "<p style=\"font-size:12px;color:#5d7083\">Questo messaggio &egrave; stato generato automaticamente, non rispondere.</p>" +
                "</div>";
    }

    private static Sheet sheet(SXSSFWorkbook workbook, String name, List<String> head, CellStyle style) {
        final SXSSFSheet sheet = workbook.createSheet(name);
        final Row row = sheet.createRow(0);
        for (int i = 0; i < head.size(); i++) {
            row.createCell(i).setCellValue(head.get(i));
            row.getCell(i).setCellStyle(style);
            sheet.setColumnWidth(i, Math.min(60, Math.max(14, head.get(i).length() + 4)) * 256);
        }
        sheet.createFreezePane(0, 1);
        sheet.setAutoFilter(new org.apache.poi.ss.util.CellRangeAddress(0, 0, 0, head.size() - 1));
        return sheet;
    }

    private static CellStyle headStyle(SXSSFWorkbook workbook) {
        final CellStyle style = workbook.createCellStyle();
        final Font font = workbook.createFont();
        font.setBold(true);
        style.setFont(font);
        return style;
    }

    private static void cells(Row row, String... values) {
        for (int i = 0; i < values.length; i++) {
            if (values[i] != null) {
                row.createCell(i).setCellValue(values[i]);
            }
        }
    }

    private static String value(QueryResult result, String property) {
        final Object value = result.getPropertyValueById(property);
        if (value == null) {
            return null;
        }
        final String s = String.valueOf(value).trim();
        return s.isEmpty() ? null : s;
    }

    private static String first(PropertyData<?> property) {
        if (property == null || property.getFirstValue() == null) {
            return null;
        }
        final String s = String.valueOf(property.getFirstValue()).trim();
        return s.isEmpty() ? null : s;
    }

    /** Profilo, descrizione, struttura e sede possono contenere HTML: nel foglio solo il testo. */
    private static String stripHtml(String value) {
        if (value == null) {
            return null;
        }
        final String text = org.apache.commons.lang3.StringEscapeUtils.unescapeHtml4(value.replaceAll("<[^>]*>", " "))
                .replace('\u00a0', ' ').replaceAll("\\s+", " ").trim();
        return text.isEmpty() ? null : text;
    }

    private static String normalize(String value) {
        return value == null ? "" : Normalizer.normalize(value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
    }
}
