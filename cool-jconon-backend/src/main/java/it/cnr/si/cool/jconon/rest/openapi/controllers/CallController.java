package it.cnr.si.cool.jconon.rest.openapi.controllers;

import com.fasterxml.jackson.databind.SequenceWriter;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.dataformat.csv.CsvMapper;
import com.fasterxml.jackson.dataformat.csv.CsvSchema;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import it.cnr.cool.cmis.service.CMISService;
import it.cnr.cool.security.service.impl.alfresco.CMISUser;
import it.cnr.cool.cmis.service.NodeMetadataService;
import it.cnr.cool.util.CMISUtil;
import it.cnr.si.cool.jconon.cmis.model.JCONONPropertyIds;
import it.cnr.si.cool.jconon.dto.ExamMoodleSessionDTO;
import it.cnr.si.cool.jconon.dto.ExamSessionDTO;
import it.cnr.si.cool.jconon.repository.CommonRepository;
import it.cnr.si.cool.jconon.rest.openapi.utils.ApiRoutes;
import it.cnr.si.cool.jconon.territori.Territori;
import it.cnr.si.cool.jconon.territori.TerritoriService;
import it.cnr.si.cool.jconon.rest.openapi.model.CallParamsDTO;
import it.cnr.si.cool.jconon.service.call.CallService;
import org.apache.chemistry.opencmis.client.api.Folder;
import org.apache.chemistry.opencmis.client.api.Session;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.validation.Valid;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.Serializable;
import java.text.ParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@RestController
@RequestMapping(ApiRoutes.V1_CALL)
@Tag(name = "Call", description = "Gestione dei bandi di concorso")
@SecurityRequirements({
        @SecurityRequirement(name = "basicAuth"),
        @SecurityRequirement(name = "oidcAuth"),
        @SecurityRequirement(name = "cookieAuth")
})
@Validated
public class CallController {
    private static final Logger LOGGER = LoggerFactory.getLogger(CallController.class);
    /** Bandi restituiti dall'autocompletamento quando non viene indicato offset. */
    private static final int SELECT2_DEFAULT_ITEMS = 20;
    /** Indirizzo per i link delle mail: il frontend della richiesta solo se verificato (vedi FrontendUrlResolver). */
    @Autowired
    private it.cnr.si.cool.jconon.rest.openapi.utils.FrontendUrlResolver frontendUrlResolver;
    @Autowired
    private CMISService cmisService;
    @Autowired
    private CallService callService;
    @Autowired
    private TerritoriService territoriService;
    @Autowired
    private NodeMetadataService nodeMetadataService;
    @Autowired
    private CommonRepository commonRepository;

    @Operation(summary = "Lista dei bandi", description = "Restituisce un elenco paginato dei bandi filtrabili per vari criteri")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Lista dei bandi restituita con successo")
    })
    @GetMapping
    public ResponseEntity<Map<String, Object>> list(HttpServletRequest req, @Valid @ModelAttribute CallParamsDTO params) {
        return ResponseEntity.ok().body(callService.findCalls(cmisService.getCurrentCMISSession(req), params));
    }

    @Operation(summary = "Select2 per bandi", description = "Restituisce una lista filtrata per il componente select2")
    @ApiResponse(responseCode = "200", description = "Select2 data")
    @GetMapping(ApiRoutes.SELECT2)
    public ResponseEntity<Map<String, Object>> select2(HttpServletRequest req,
                                                       @Parameter(description = "Filtro testo") @RequestParam(value = "filter", required = false) String filter,
                                                       @Parameter(description = "Tipo di bando (facoltativo)") @RequestParam(value = "type", required = false) String type,
                                                       @Parameter(description = "Numero massimo di bandi restituiti (default 20, massimo 100)")
                                                       @RequestParam(value = "offset", required = false) Integer offset) {
        final int maxItems = Math.max(1, Math.min(Optional.ofNullable(offset).orElse(SELECT2_DEFAULT_ITEMS), 100));
        return ResponseEntity.ok().body(callService.findCalls(cmisService.getCurrentCMISSession(req),
                CallParamsDTO.builder().build().setCallCode(filter).setType(type).setPage(0).setOffset(maxItems)));
    }

    @Operation(summary = "Elenco comuni", description = "Restituisce un elenco dei comuni filtrati")
    @ApiResponse(responseCode = "200", description = "Comuni restituiti")
    @GetMapping(ApiRoutes.COMUNI)
    public ResponseEntity<Map<String, List<Territori.Comune>>> comuni(HttpServletRequest req,
                                         @Parameter(description = "Filtro da applicare", required = true) @RequestParam("filter") String filter) {
        // archivio ANPR interno (anche comuni soppressi): stesso formato del servizio esterno {comuni: [{id, nomeComune, provincia}]}
        return ResponseEntity.ok(Collections.singletonMap("comuni", territoriService.comuni(filter, null, false, 50)));
    }

    @Operation(summary = "Dettagli del bando", description = "Restituisce i dettagli del bando dato un ID")
    @ApiResponse(responseCode = "200", description = "Bando trovato")
    @GetMapping(ApiRoutes.SHOW)
    public ResponseEntity<Map<String, Object>> show(HttpServletRequest req, @Parameter(description = "ID del bando", required = true) @PathVariable("id") String callId) {
        return ResponseEntity.ok().body(
                CMISUtil.convertToProperties(cmisService.getCurrentCMISSession(req).getObject(callId))
        );
    }

    @Operation(summary = "Aggiorna o crea un bando", description = "Salva un nuovo bando o aggiorna uno esistente")
    @ApiResponse(responseCode = "200", description = "Bando salvato")
    @PutMapping(ApiRoutes.UPDATE)
    public ResponseEntity<Map<String, ?>> saveCall(
            HttpServletRequest req,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    description = "Mappa delle proprietà del bando",
                    required = true
            )
            @RequestBody Map<String, ?> prop
    ) throws ParseException {
        Session session = cmisService.getCurrentCMISSession(req);

        Map<String, Object> properties = nodeMetadataService
                .populateMetadataType(session, prop, req);
        final Map<String, Object> aspectFromRequest =
                nodeMetadataService.populateMetadataAspectFromRequest(session, prop, req);
        return ResponseEntity.ok(
                CMISUtil.convertToProperties(
                        callService.save(
                                session,
                                cmisService.getCurrentBindingSession(req),
                                frontendUrlResolver.resolve(req),
                                req.getLocale(),
                                cmisService.getCMISUserFromSession(req).getId(),
                                properties,
                                aspectFromRequest
                        )
                )
        );
    }

    @Operation(summary = "Elenco dei bandi per i quali si è commissari", description = "Restituisce l'elenco dei bandi per i quali si ricopre il ruolo di commissario")
    @GetMapping(ApiRoutes.COMMISSIONS)
    public ResponseEntity<List<Map<String, Serializable>>> commissions(HttpServletRequest req) {
        Session cmisSession = cmisService.getCurrentCMISSession(req);
        final CMISUser cmisUser = cmisService.getCMISUserFromSession(req);
        String userName = cmisUser.getUserName();
        // gruppi dell'utente senza il prefisso GROUP_, per riconoscere i bandi in cui è abilitato come commissario
        final Set<String> groups = Optional.ofNullable(cmisUser.getGroupsArray())
                .map(list -> list.stream()
                        .filter(Objects::nonNull)
                        .map(group -> group.startsWith("GROUP_") ? group.substring("GROUP_".length()) : group)
                        .collect(Collectors.toSet()))
                .orElseGet(Collections::emptySet);
        List<Map<String, Serializable>> commissionCalls = commonRepository.getCommissionCalls(
                userName,
                cmisSession,
                false
        );
        commissionCalls.forEach(call -> {
            final Serializable group = call.remove("commissione");
            final String name = group == null ? null : group.toString();
            call.put("abilitato", name != null &&
                    groups.contains(name.startsWith("GROUP_") ? name.substring("GROUP_".length()) : name));
        });
        return ResponseEntity.ok().body(
                commissionCalls
        );
    }

    @Operation(summary = "Dettagli delle sessioni di esame", description = "Restituisce i dettagli delle sessioni di esame del bando dato un ID")
    @ApiResponse(responseCode = "200", description = "Bando trovato, e sessioni presenti")
    @GetMapping(ApiRoutes.EXAM_SESSIONS)
    public ResponseEntity<Map<String, List<ExamSessionDTO>>> examSessions(HttpServletRequest req, @Parameter(description = "ID del bando", required = true) @PathVariable("id") String callId) {
        return ResponseEntity.ok().body(
                callService.examSessions(cmisService.getCurrentCMISSession(req), callId)
        );
    }

    @Operation(summary = "Lista dei candidati della sessione d'esame", description = "Restituisce i dettagli della sessione di esame del bando in csv")
    @ApiResponse(responseCode = "200", description = "Bando trovato, e candidati presenti")
    @PostMapping(value = ApiRoutes.EXAM_SESSIONS, produces = "text/csv")
    public void examSessionsCSV(HttpServletRequest req,
                                HttpServletResponse resp,
                                @Parameter(description = "ID del bando", required = true) @PathVariable("id") String callId,
                                @Parameter(description = "Descrizione della sessione d'esame", required = true) @RequestParam("session") String session) {
        resp.setContentType("text/csv;charset=UTF-8");
        resp.setHeader("Content-Disposition", String.format("attachment; filename=%s.csv", session));
        List<ExamSessionDTO> examSessionDTOS = callService.examSessions(cmisService.getCurrentCMISSession(req), callId).get(session);
        final CsvMapper csvMapper = new CsvMapper();
        csvMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        csvMapper.registerModule(new JavaTimeModule());

        CsvSchema csvSchema = csvMapper.schemaFor(ExamSessionDTO.class).withHeader();
        try (PrintWriter strW = resp.getWriter()) {
            SequenceWriter seqW = csvMapper.writer(csvSchema).writeValues(strW);
            examSessionDTOS.forEach(result -> {
                try {
                    seqW.write(result);
                    LOGGER.trace("Writing result{}", result);
                } catch (IOException e) {
                    LOGGER.warn("Unable to export to CSV Result {}", result, e);
                }
            });
        } catch (IOException e) {
            throw new RuntimeException(e);
        }

    }

    @Operation(summary = "Lista dei candidati e dei commissari della sessione d'esame", description = "Restituisce i dettagli della sessione di esame del bando in csv")
    @ApiResponse(responseCode = "200", description = "Bando trovato, e candidati presenti")
    @PostMapping(value = ApiRoutes.EXAM_MOODLE_SESSIONS, produces = "text/csv")
    public void examMoodleSessionsCSV(HttpServletRequest req,
                                HttpServletResponse resp,
                                @Parameter(description = "ID del bando", required = true) @PathVariable("id") String callId,
                                @Parameter(description = "Descrizione della sessione d'esame", required = true) @RequestParam("session") String session) {
        Session cmisSession = cmisService.getCurrentCMISSession(req);
        List<ExamMoodleSessionDTO> examMoodleSessionDTOS = new ArrayList<>();
        Folder call = Optional.ofNullable(cmisSession.getObject(callId))
                .filter(Folder.class::isInstance)
                .map(Folder.class::cast).orElseThrow(() -> new RuntimeException("Bando non trovato!"));
        String course2 = String.format("Bando%s",
                Optional.ofNullable(call.<String>getPropertyValue(JCONONPropertyIds.CALL_CODICE.value()))
                        .map(s -> s.substring(0, Math.min(7, s.length())))
                        .orElse("")
        );
        callService.getCommission(cmisSession, callId)
                .forEach(queryResult -> {
                    examMoodleSessionDTOS.add(
                            ExamMoodleSessionDTO.builder()
                                    .firstname(queryResult.getPropertyValueById(JCONONPropertyIds.COMMISSIONE_NOME.value()))
                                    .lastname(queryResult.getPropertyValueById(JCONONPropertyIds.COMMISSIONE_COGNOME.value()))
                                    .role1("valutatore")
                                    .role2("valutatore")
                                    .email(queryResult.getPropertyValueById(JCONONPropertyIds.COMMISSIONE_EMAIL.value()))
                                    .build()
                    );
                });
        callService.examSessions(cmisSession, callId)
            .get(session)
            .forEach(examSessionDTO -> {
                examMoodleSessionDTOS.add(
                        ExamMoodleSessionDTO.builder()
                                .firstname(examSessionDTO.getFirstName())
                                .lastname(examSessionDTO.getLastName())
                                .role1("candidato")
                                .role2("candidato")
                                .email(examSessionDTO.getEmail())
                                .build()
                );
        });
        examMoodleSessionDTOS
                .forEach(t -> {
                    t.setUsername(String.format(
                            "%s.%s",
                                Optional.ofNullable(t.getFirstname())
                                    .map(s -> s.replaceAll("\\s+", ""))
                                    .map(String::toLowerCase)
                                    .orElse(""),
                                Optional.ofNullable(t.getLastname())
                                    .map(s -> s.replaceAll("\\s+", ""))
                                    .map(String::toLowerCase)
                                    .orElse("")
                            )
                    );
                    t.setPassword("esercitazione");
                    t.setCourse1("esercitazione");
                    t.setCourse2(course2);
                    t.setEnrolstatus2("1");
                });

        resp.setContentType("text/csv;charset=UTF-8");
        resp.setHeader("Content-Disposition", String.format("attachment; filename=%s.csv", session));

        final CsvMapper csvMapper = new CsvMapper();
        csvMapper.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        csvMapper.registerModule(new JavaTimeModule());

        CsvSchema csvSchema = csvMapper.schemaFor(ExamMoodleSessionDTO.class).withHeader();
        try (PrintWriter strW = resp.getWriter()) {
            SequenceWriter seqW = csvMapper.writer(csvSchema).writeValues(strW);
            examMoodleSessionDTOS.forEach(result -> {
                try {
                    seqW.write(result);
                    LOGGER.trace("Writing result{}", result);
                } catch (IOException e) {
                    LOGGER.warn("Unable to export to CSV Result {}", result, e);
                }
            });
        } catch (IOException e) {
            throw new RuntimeException(e);
        }

    }
}
