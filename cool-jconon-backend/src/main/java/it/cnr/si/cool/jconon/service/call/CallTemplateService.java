/*
 * Copyright (C) 2026  Consiglio Nazionale delle Ricerche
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

package it.cnr.si.cool.jconon.service.call;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import it.cnr.cool.cmis.model.ACLType;
import it.cnr.cool.cmis.model.CoolPropertyIds;
import it.cnr.cool.cmis.service.ACLService;
import it.cnr.cool.cmis.service.CMISService;
import it.cnr.cool.web.scripts.exception.ClientMessageException;
import it.cnr.si.cool.jconon.cmis.model.JCONONFolderType;
import it.cnr.si.cool.jconon.cmis.model.JCONONPropertyIds;
import it.cnr.si.cool.jconon.util.JcononGroups;
import it.cnr.si.opencmis.criteria.Criteria;
import it.cnr.si.opencmis.criteria.CriteriaFactory;
import it.cnr.si.opencmis.criteria.restrictions.Restrictions;
import org.apache.chemistry.opencmis.client.api.CmisObject;
import org.apache.chemistry.opencmis.client.api.Folder;
import org.apache.chemistry.opencmis.client.api.ItemIterable;
import org.apache.chemistry.opencmis.client.api.ObjectType;
import org.apache.chemistry.opencmis.client.api.QueryResult;
import org.apache.chemistry.opencmis.client.api.Session;
import org.apache.chemistry.opencmis.client.bindings.spi.BindingSession;
import org.apache.chemistry.opencmis.commons.PropertyIds;
import org.apache.chemistry.opencmis.commons.enums.BaseTypeId;
import org.apache.chemistry.opencmis.commons.enums.UnfileObject;
import org.apache.chemistry.opencmis.commons.exceptions.CmisObjectNotFoundException;
import org.apache.chemistry.opencmis.commons.exceptions.CmisContentAlreadyExistsException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Modelli di bando: bandi "finti" tenuti nella cartella {@code call-templates} del Data Dictionary, fuori dalla
 * cartella dei concorsi, quindi esclusi da ricerche, pubblicazione e domande. La cartella non eredita i permessi:
 * la gestiscono gli amministratori e il gruppo CONCORSI, e ogni modello è visibile ai gruppi che hanno Consumer
 * diretto sul suo nodo. Il nuovo bando si crea copiando le impostazioni del modello e il suo file delle etichette.
 */
@Service
public class CallTemplateService {
    private static final Logger LOGGER = LoggerFactory.getLogger(CallTemplateService.class);
    public static final String TEMPLATES_FOLDER = "call-templates";
    private static final String TITLED = "P:cm:titled";
    private static final String TITLE = "cm:title";
    private static final String DESCRIPTION = "cm:description";
    private static final String GROUP_PREFIX = "GROUP_";
    /** Prefisso del codice provvisorio dei modelli creati da zero (modificabile poi con "Modifica il bando"). */
    private static final String NEW_TEMPLATE_CODE = "MODELLO ";
    private static final DateTimeFormatter CODE_FORMAT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    @Autowired
    private CMISService cmisService;
    @Autowired
    private ACLService aclService;
    @Value("${dataDictionary.path}")
    private String dataDictionaryPath;

    private volatile String templatesFolderId;

    /** Id della cartella dei modelli, creata alla prima richiesta senza ereditare i permessi. */
    public String templatesFolderId() {
        if (templatesFolderId == null) {
            synchronized (this) {
                if (templatesFolderId == null) {
                    final Session session = cmisService.createAdminSession();
                    Folder folder;
                    try {
                        folder = (Folder) session.getObjectByPath(dataDictionaryPath + "/" + TEMPLATES_FOLDER);
                    } catch (CmisObjectNotFoundException _ex) {
                        final Map<String, Object> properties = new HashMap<>();
                        properties.put(PropertyIds.OBJECT_TYPE_ID, BaseTypeId.CMIS_FOLDER.value());
                        properties.put(PropertyIds.NAME, TEMPLATES_FOLDER);
                        final Folder dataDictionary = (Folder) session.getObjectByPath(dataDictionaryPath);
                        folder = (Folder) session.getObject(session.createFolder(properties, dataDictionary));
                        final String nodeRef = folder.getProperty(CoolPropertyIds.ALFCMIS_NODEREF.value()).getValueAsString();
                        aclService.setInheritedPermission(cmisService.getAdminSession(), nodeRef, Boolean.FALSE);
                        aclService.addAcl(cmisService.getAdminSession(), nodeRef,
                                Collections.singletonMap(JcononGroups.CONCORSI.group(), ACLType.Coordinator));
                        LOGGER.info("Creata la cartella dei modelli di bando {}", folder.getPath());
                    }
                    templatesFolderId = folder.getId();
                }
            }
        }
        return templatesFolderId;
    }

    /** Modelli visibili all'utente della sessione, eventualmente di una sola tipologia. */
    public List<Map<String, Object>> list(Session session, String type) {
        final Criteria criteria = CriteriaFactory.createCriteria(JCONONFolderType.JCONON_CALL.queryName());
        criteria.add(Restrictions.inFolder(templatesFolderId()));
        final ItemIterable<QueryResult> results = criteria.executeQuery(session, false, session.getDefaultContext());
        final List<Map<String, Object>> templates = new ArrayList<>();
        for (QueryResult result : results) {
            final Folder template = (Folder) session.getObject(result.<String>getPropertyValueById(PropertyIds.OBJECT_ID));
            if (type == null || type.equals(template.getType().getId())) {
                templates.add(summary(template));
            }
        }
        templates.sort(Comparator.comparing(t -> String.valueOf(t.get("title")).toLowerCase()));
        return templates;
    }

    /** Dati del modello con i gruppi che lo vedono (solo per chi gestisce i modelli). */
    public Map<String, Object> detail(String id) {
        final Folder template = template(cmisService.createAdminSession(), id);
        final Map<String, Object> result = summary(template);
        result.put("groups", groups(template));
        return result;
    }

    /** Sposta tra i modelli il bando con il codice indicato, non pubblicato, con titolo, descrizione e gruppi. */
    public Map<String, Object> fromCall(String codice, String title, String description, List<String> groups) {
        final Session session = cmisService.createAdminSession();
        final Criteria criteria = CriteriaFactory.createCriteria(JCONONFolderType.JCONON_CALL.queryName());
        criteria.add(Restrictions.eq(JCONONPropertyIds.CALL_CODICE.value(), codice));
        final List<String> ids = new ArrayList<>();
        for (QueryResult result : criteria.executeQuery(session, false, session.getDefaultContext())) {
            ids.add(result.<String>getPropertyValueById(PropertyIds.OBJECT_ID));
        }
        if (ids.isEmpty()) {
            throw new ClientMessageException("Nessun bando con codice " + codice);
        }
        if (ids.size() > 1) {
            throw new ClientMessageException("Più bandi con codice " + codice + ": rendere il codice univoco prima di spostarlo tra i modelli");
        }
        final String callId = ids.get(0);
        final Folder call = (Folder) session.getObject(callId);
        if (templatesFolderId().equals(call.getParentId())) {
            throw new ClientMessageException("Il bando è già tra i modelli");
        }
        final Folder folder = (Folder) session.getObject(templatesFolderId());
        call.move(call.getFolderParent(), folder);
        final Folder moved = (Folder) session.getObject(callId);
        final Map<String, Object> properties = new HashMap<>();
        properties.put(JCONONPropertyIds.CALL_PUBBLICATO.value(), Boolean.FALSE);
        moved.updateProperties(properties);
        return update(callId, title, description, groups);
    }

    /**
     * Crea da zero un modello vuoto della tipologia indicata, direttamente nella cartella dei modelli e non pubblicato.
     * Il codice è provvisorio: impostazioni ed etichette si completano poi dalla gestione del bando.
     */
    public Map<String, Object> create(String type, String title, String description, List<String> groups) {
        final Session session = cmisService.createAdminSession();
        final String typeId = callType(session, type);
        final String codice = NEW_TEMPLATE_CODE + LocalDateTime.now().format(CODE_FORMAT);
        final Map<String, Object> properties = new HashMap<>();
        properties.put(PropertyIds.OBJECT_TYPE_ID, typeId);
        properties.put(PropertyIds.NAME, codice);
        properties.put(JCONONPropertyIds.CALL_CODICE.value(), codice);
        properties.put(JCONONPropertyIds.CALL_PUBBLICATO.value(), Boolean.FALSE);
        final Folder template;
        try {
            template = (Folder) session.getObject(session.createFolder(properties, session.getObject(templatesFolderId())));
        } catch (CmisContentAlreadyExistsException _ex) {
            throw new ClientMessageException("Esiste già un modello con codice " + codice + ": riprovare");
        }
        LOGGER.info("Creato il modello di bando {} di tipo {}", template.getId(), typeId);
        return update(template.getId(), title, description, groups);
    }

    /** Verifica che la tipologia sia un bando (jconon_call:folder o un suo sottotipo) e ne restituisce l'id CMIS. */
    private String callType(Session session, String type) {
        final String typeId = Optional.ofNullable(type).map(String::trim).filter(s -> !s.isEmpty())
                .orElseThrow(() -> new ClientMessageException("Indicare la tipologia del modello"));
        ObjectType objectType;
        try {
            objectType = session.getTypeDefinition(typeId);
        } catch (CmisObjectNotFoundException _ex) {
            throw new ClientMessageException("Tipologia di bando non valida: " + typeId);
        }
        for (ObjectType current = objectType; current != null; current = current.getParentType()) {
            if (JCONONFolderType.JCONON_CALL.value().equals(current.getId())) {
                return objectType.getId();
            }
        }
        throw new ClientMessageException("Tipologia di bando non valida: " + typeId);
    }

    public Map<String, Object> update(String id, String title, String description, List<String> groups) {
        final Session session = cmisService.createAdminSession();
        final Folder template = template(session, id);
        final String name = Optional.ofNullable(title).map(String::trim).filter(s -> !s.isEmpty())
                .orElseThrow(() -> new ClientMessageException("Il nome del modello è obbligatorio"));
        final List<Object> aspects = new ArrayList<>(Optional.ofNullable(template.getSecondaryTypes())
                .orElse(Collections.emptyList()).stream().map(t -> (Object) t.getId()).collect(Collectors.toList()));
        if (!aspects.contains(TITLED)) {
            aspects.add(TITLED);
        }
        final Map<String, Object> properties = new HashMap<>();
        properties.put(PropertyIds.SECONDARY_OBJECT_TYPE_IDS, aspects);
        template.updateProperties(properties);
        properties.clear();
        properties.put(TITLE, name);
        properties.put(DESCRIPTION, Optional.ofNullable(description).map(String::trim).orElse(""));
        template.updateProperties(properties);
        setGroups(template, Optional.ofNullable(groups).orElse(Collections.emptyList()));
        return detail(id);
    }

    public void delete(String id) {
        template(cmisService.createAdminSession(), id).deleteTree(true, UnfileObject.DELETE, true);
    }

    private Folder template(Session session, String id) {
        final CmisObject object = session.getObject(id);
        if (!(object instanceof Folder) || !templatesFolderId().equals(((Folder) object).getParentId())) {
            throw new ClientMessageException("Il nodo indicato non è un modello di bando");
        }
        return (Folder) object;
    }

    private Map<String, Object> summary(Folder template) {
        final Map<String, Object> result = new LinkedHashMap<>();
        result.put("id", template.getId());
        result.put("type", template.getType().getId());
        result.put("title", Optional.ofNullable(template.<String>getPropertyValue(TITLE)).filter(s -> !s.isEmpty()).orElse(template.getName()));
        result.put("description", template.<String>getPropertyValue(DESCRIPTION));
        result.put("lastModificationDate", Optional.ofNullable(template.getLastModificationDate()).map(Calendar::getTime).orElse(null));
        return result;
    }

    /** Gruppi con Consumer diretto sul modello. */
    private List<String> groups(Folder template) {
        final JsonObject acl = aclService.getPermission(cmisService.getAdminSession(), nodeRef(template));
        final List<String> groups = new ArrayList<>();
        if (acl.has("direct") && acl.get("direct").isJsonArray()) {
            for (JsonElement element : acl.getAsJsonArray("direct")) {
                final JsonObject perm = element.getAsJsonObject();
                final String authority = perm.getAsJsonObject("authority").get("name").getAsString();
                if (authority.startsWith(GROUP_PREFIX) && ACLType.Consumer.name().equals(perm.get("role").getAsString())) {
                    groups.add(authority);
                }
            }
        }
        return groups;
    }

    private void setGroups(Folder template, List<String> groups) {
        final Set<String> wanted = groups.stream().filter(Objects::nonNull).map(String::trim)
                .filter(g -> g.startsWith(GROUP_PREFIX)).collect(Collectors.toCollection(LinkedHashSet::new));
        final List<String> current = groups(template);
        final BindingSession admin = cmisService.getAdminSession();
        final String nodeRef = nodeRef(template);
        final Map<String, ACLType> remove = current.stream().filter(g -> !wanted.contains(g))
                .collect(Collectors.toMap(g -> g, g -> ACLType.Consumer));
        final Map<String, ACLType> add = wanted.stream().filter(g -> !current.contains(g))
                .collect(Collectors.toMap(g -> g, g -> ACLType.Consumer));
        if (!remove.isEmpty()) {
            aclService.removeAcl(admin, nodeRef, remove);
        }
        if (!add.isEmpty()) {
            aclService.addAcl(admin, nodeRef, add);
        }
    }

    private String nodeRef(Folder folder) {
        return folder.getProperty(CoolPropertyIds.ALFCMIS_NODEREF.value()).getValueAsString();
    }
}
