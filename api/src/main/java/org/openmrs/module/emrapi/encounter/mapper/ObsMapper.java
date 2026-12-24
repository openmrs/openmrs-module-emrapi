/*
 * This Source Code Form is subject to the terms of the Mozilla Public License,
 * v. 2.0. If a copy of the MPL was not distributed with this file, You can
 * obtain one at http://mozilla.org/MPL/2.0/. OpenMRS is also distributed under
 * the terms of the Healthcare Disclaimer located at http://openmrs.org/license.
 *
 * Copyright (C) OpenMRS Inc. OpenMRS is a registered trademark and the OpenMRS
 * graphic logo is a trademark of OpenMRS Inc.
 */
package org.openmrs.module.emrapi.encounter.mapper;

import org.apache.commons.lang.StringUtils;
import org.openmrs.Concept;
import org.openmrs.obs.ComplexData;
import org.openmrs.ConceptDatatype;
import org.openmrs.Drug;
import org.openmrs.Encounter;
import org.openmrs.Obs;
import org.openmrs.Order;
import org.openmrs.api.ConceptService;
import org.openmrs.api.ObsService;
import org.openmrs.api.OrderService;
import org.openmrs.module.emrapi.EmrApiProperties;
import org.openmrs.module.emrapi.encounter.domain.EncounterTransaction;
import org.openmrs.module.emrapi.encounter.exception.ConceptNotFoundException;

import java.awt.image.RenderedImage;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.util.Base64;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static org.openmrs.module.emrapi.utils.GeneralUtils.getCurrentDateIfNull;

public class ObsMapper {
	
	private ConceptService conceptService;
	
	private EmrApiProperties emrApiProperties;
	
	private ObsService obsService;
	
	private OrderService orderService;
	
	public ObsMapper(ConceptService conceptService, EmrApiProperties emrApiProperties, ObsService obsService,
	    OrderService orderService) {
		this.conceptService = conceptService;
		this.emrApiProperties = emrApiProperties;
		this.obsService = obsService;
		this.orderService = orderService;
	}
	
	public Obs transformEtObs(Encounter encounter, Obs observation, EncounterTransaction.Observation observationData) {
		if (observation == null) {
			observation = newObservation(encounter, observationData);
		}
		
		mapObservationProperties(observationData, observation);
		
		for (EncounterTransaction.Observation member : observationData.getGroupMembers()) {
			Obs nextLevelObs = getMatchingObservation(observation.getGroupMembers(), member.getUuid());
			observation.addGroupMember(transformEtObs(encounter, nextLevelObs, member));
		}
		return observation;
	}
	
	protected Obs newObservation(Encounter encounter, EncounterTransaction.Observation observationData) {
		Obs observation = new Obs();
		if (!StringUtils.isBlank(observationData.getUuid())) {
			observation.setUuid(observationData.getUuid());
		}
		Date observationDateTime = getCurrentDateIfNull(observationData.getObservationDateTime());
		Concept concept = conceptService.getConceptByUuid(observationData.getConceptUuid());
		if (concept == null) {
			throw new ConceptNotFoundException("Observation concept does not exist" + observationData.getConceptUuid());
		}
		observation.setConcept(concept);
		observation.setPerson(encounter.getPatient());
		observation.setObsDatetime(observationDateTime);
		setVoidedObs(observationData, observation);
		observation.setFormField(observationData.getFormNamespace(), observationData.getFormFieldPath());
		setInterpretationAndStatus(observation, observationData);
		return observation;
	}
	
	private boolean setVoidedObs(EncounterTransaction.Observation observationData, Obs observation) {
		if (observationData.getVoided()) {
			observation.setVoided(true);
			observation.setVoidReason(observationData.getVoidReason());
		}
		return observationData.getVoided();
	}
	
	protected void mapObservationProperties(EncounterTransaction.Observation observationData, Obs observation) {
		if (setVoidedObs(observationData, observation))
			return;
		observation.setComment(observationData.getComment());
		if (observationData.getValue() != null) {
			if (observation.getConcept().getDatatype().isCoded()) {
				String uuid = getUuidOfCodedObservationValue(observationData.getValue());
				Concept conceptByUuid = conceptService.getConceptByUuid(uuid);
				if (conceptByUuid == null) {
					Drug drug = conceptService.getDrugByUuid(uuid);
					observation.setValueDrug(drug);
					observation.setValueCoded(drug.getConcept());
				} else {
					observation.setValueCoded(conceptByUuid);
				}
			} else if (observation.getConcept().isComplex() || (observation.getConcept().getDatatype() != null
			        && observation.getConcept().getDatatype().isComplex())) {
				observation.setComplexData(buildComplexData(observationData, observation));
			} else if (!observation.getConcept().getDatatype().getUuid().equals(ConceptDatatype.N_A_UUID)) {
				try {
					observation.setValueAsString(observationData.getValue().toString());
				}
				catch (ParseException pe) {
					throw new IllegalArgumentException(
					        "Obs value for the concept uuid [" + observationData.getConceptUuid() + "] cannot be parsed");
				}
			}
		}
		if (observationData.getOrderUuid() != null && !observationData.getOrderUuid().isEmpty()) {
			observation.setOrder(getOrderByUuid(observationData.getOrderUuid()));
		}
		observation.setObsDatetime(getCurrentDateIfNull(observationData.getObservationDateTime()));
		setInterpretationAndStatus(observation, observationData);
	}
	
	private static final Map<String, String> MIME_TYPE_EXTENSIONS;
	
	static {
		Map<String, String> extensions = new HashMap<String, String>();
		extensions.put("text/plain", "txt");
		extensions.put("text/html", "html");
		extensions.put("text/csv", "csv");
		extensions.put("application/json", "json");
		extensions.put("application/pdf", "pdf");
		extensions.put("application/octet-stream", "bin");
		extensions.put("image/png", "png");
		extensions.put("image/jpeg", "jpg");
		extensions.put("image/jpg", "jpg");
		extensions.put("image/gif", "gif");
		extensions.put("image/webp", "webp");
		extensions.put("image/bmp", "bmp");
		extensions.put("image/tiff", "tiff");
		extensions.put("audio/mpeg", "mp3");
		extensions.put("audio/wav", "wav");
		extensions.put("video/mp4", "mp4");
		MIME_TYPE_EXTENSIONS = Collections.unmodifiableMap(extensions);
	}
	
	/**
	 * Converts an encounter transaction observation value into {@link ComplexData} so that storage and
	 * {@code valueComplex} are handled by {@code ObsService} and the configured
	 * {@code ComplexObsHandler}.
	 */
	private ComplexData buildComplexData(EncounterTransaction.Observation observationData, Obs observation) {
		Object value = observationData.getValue();
		return toComplexData(value, null, null, observationData.getConceptUuid(), observation);
	}
	
	private ComplexData toComplexData(Object value, String explicitTitle, String explicitMimeType, String conceptUuid,
	        Obs observation) {
		if (value instanceof ComplexData) {
			return (ComplexData) value;
		}
		if (value instanceof Map) {
			return buildComplexDataFromMap((Map<?, ?>) value, conceptUuid, observation);
		}
		if (value instanceof String) {
			String stringValue = (String) value;
			if (stringValue.startsWith("data:") && stringValue.indexOf(',') > 4) {
				return buildComplexDataFromDataUri(stringValue, explicitTitle, explicitMimeType, conceptUuid, observation);
			}
			byte[] bytes = stringValue.getBytes(StandardCharsets.UTF_8);
			String mimeType = StringUtils.isNotBlank(explicitMimeType) ? explicitMimeType : "text/plain";
			String title = resolveComplexTitle(explicitTitle, mimeType, "txt", observation);
			ComplexData complexData = new ComplexData(title, new ByteArrayInputStream(bytes));
			complexData.setMimeType(mimeType);
			complexData.setLength((long) bytes.length);
			return complexData;
		}
		if (value instanceof byte[]) {
			byte[] bytes = (byte[]) value;
			String title = resolveComplexTitle(explicitTitle, explicitMimeType, "bin", observation);
			ComplexData complexData = new ComplexData(title, new ByteArrayInputStream(bytes));
			if (StringUtils.isNotBlank(explicitMimeType)) {
				complexData.setMimeType(explicitMimeType);
			}
			complexData.setLength((long) bytes.length);
			return complexData;
		}
		if (value instanceof InputStream) {
			String title = resolveComplexTitle(explicitTitle, explicitMimeType, "bin", observation);
			ComplexData complexData = new ComplexData(title, value);
			if (StringUtils.isNotBlank(explicitMimeType)) {
				complexData.setMimeType(explicitMimeType);
			}
			return complexData;
		}
		if (value instanceof Reader || value instanceof char[]) {
			String mimeType = StringUtils.isNotBlank(explicitMimeType) ? explicitMimeType : "text/plain";
			String title = resolveComplexTitle(explicitTitle, mimeType, "txt", observation);
			ComplexData complexData = new ComplexData(title, value);
			complexData.setMimeType(mimeType);
			return complexData;
		}
		if (value instanceof RenderedImage) {
			String mimeType = StringUtils.isNotBlank(explicitMimeType) ? explicitMimeType : "image/png";
			String title = resolveComplexTitle(explicitTitle, mimeType, "png", observation);
			ComplexData complexData = new ComplexData(title, value);
			complexData.setMimeType(mimeType);
			return complexData;
		}
		byte[] fallbackBytes = value.toString().getBytes(StandardCharsets.UTF_8);
		String mimeType = StringUtils.isNotBlank(explicitMimeType) ? explicitMimeType : "text/plain";
		String title = resolveComplexTitle(explicitTitle, mimeType, "txt", observation);
		ComplexData complexData = new ComplexData(title, new ByteArrayInputStream(fallbackBytes));
		complexData.setMimeType(mimeType);
		complexData.setLength((long) fallbackBytes.length);
		return complexData;
	}
	
	private ComplexData buildComplexDataFromMap(Map<?, ?> valueMap, String conceptUuid, Obs observation) {
		String title = firstNonBlankString(valueMap, "title", "filename", "fileName", "name");
		String mimeType = firstNonBlankString(valueMap, "mimeType", "contentType");
		Object base64Value = valueMap.get("base64");
		if (base64Value != null) {
			if (!(base64Value instanceof String)) {
				throw new IllegalArgumentException(
				        "Complex obs value for the concept uuid [" + conceptUuid + "] has invalid base64 field");
			}
			byte[] decoded = decodeBase64((String) base64Value, conceptUuid);
			String resolvedMime = StringUtils.isNotBlank(mimeType) ? mimeType : "application/octet-stream";
			String resolvedTitle = resolveComplexTitle(title, resolvedMime, "bin", observation);
			ComplexData complexData = new ComplexData(resolvedTitle, new ByteArrayInputStream(decoded));
			complexData.setMimeType(resolvedMime);
			complexData.setLength((long) decoded.length);
			return complexData;
		}
		Object payload = valueMap.containsKey("data") ? valueMap.get("data")
		        : (valueMap.containsKey("value") ? valueMap.get("value") : valueMap.get("content"));
		if (payload == null) {
			throw new IllegalArgumentException(
			        "Complex obs value for the concept uuid [" + conceptUuid + "] must include complex data");
		}
		return toComplexData(payload, title, mimeType, conceptUuid, observation);
	}
	
	private ComplexData buildComplexDataFromDataUri(String dataUri, String explicitTitle, String explicitMimeType,
	        String conceptUuid, Obs observation) {
		int commaIndex = dataUri.indexOf(',');
		String metadata = dataUri.substring("data:".length(), commaIndex);
		String payload = dataUri.substring(commaIndex + 1);
		String[] parts = metadata.split(";");
		boolean isBase64 = false;
		String uriMimeType = null;
		for (int i = 0; i < parts.length; i++) {
			String part = parts[i].trim();
			if ("base64".equalsIgnoreCase(part)) {
				isBase64 = true;
			} else if (i == 0 && StringUtils.isNotBlank(part)) {
				uriMimeType = part;
			}
		}
		String mimeType = StringUtils.isNotBlank(explicitMimeType) ? explicitMimeType
		        : (StringUtils.isNotBlank(uriMimeType) ? uriMimeType : "application/octet-stream");
		byte[] bytes = isBase64 ? decodeBase64(payload, conceptUuid) : payload.getBytes(StandardCharsets.UTF_8);
		String defaultExt = extensionForMimeType(mimeType, isBase64 ? "bin" : "txt");
		String title = resolveComplexTitle(explicitTitle, mimeType, defaultExt, observation);
		ComplexData complexData = new ComplexData(title, new ByteArrayInputStream(bytes));
		complexData.setMimeType(mimeType);
		complexData.setLength((long) bytes.length);
		return complexData;
	}
	
	private byte[] decodeBase64(String encoded, String conceptUuid) {
		try {
			return Base64.getDecoder().decode(encoded.replaceAll("\\s+", ""));
		}
		catch (IllegalArgumentException e) {
			throw new IllegalArgumentException(
			        "Complex obs value for the concept uuid [" + conceptUuid + "] has invalid base64 content", e);
		}
	}
	
	private String firstNonBlankString(Map<?, ?> map, String... keys) {
		for (String key : keys) {
			Object val = map.get(key);
			if (val instanceof String && StringUtils.isNotBlank((String) val)) {
				return (String) val;
			}
		}
		return null;
	}
	
	private String resolveComplexTitle(String explicitTitle, String mimeType, String fallbackExt, Obs observation) {
		String ext = extensionForMimeType(mimeType, fallbackExt);
		if (StringUtils.isNotBlank(explicitTitle)) {
			if (explicitTitle.indexOf('.') >= 0 || StringUtils.isBlank(ext)) {
				return explicitTitle;
			}
			return explicitTitle + "." + ext;
		}
		String base = StringUtils.isNotBlank(observation.getUuid()) ? observation.getUuid() : "complex_obs";
		return StringUtils.isNotBlank(ext) ? base + "." + ext : base;
	}
	
	private String extensionForMimeType(String mimeType, String fallbackExt) {
		if (StringUtils.isBlank(mimeType)) {
			return fallbackExt;
		}
		String normalized = mimeType.toLowerCase(Locale.ROOT).trim();
		int semicolon = normalized.indexOf(';');
		if (semicolon >= 0) {
			normalized = normalized.substring(0, semicolon).trim();
		}
		String known = MIME_TYPE_EXTENSIONS.get(normalized);
		return known != null ? known : fallbackExt;
	}
	
	private void setInterpretationAndStatus(Obs obs, EncounterTransaction.Observation observationData) {
		String interpretation = observationData.getInterpretation();
		obs.setInterpretation(interpretation == null ? null : Obs.Interpretation.valueOf(interpretation));
		String status = observationData.getStatus();
		obs.setStatus(status == null ? Obs.Status.FINAL : Obs.Status.valueOf(status));
	}
	
	private String getUuidOfCodedObservationValue(Object codeObsVal) {
		if (codeObsVal instanceof LinkedHashMap)
			return (String) ((LinkedHashMap) codeObsVal).get("uuid");
		return (String) codeObsVal;
	}
	
	private Order getOrderByUuid(String orderUuid) {
		return orderService.getOrderByUuid(orderUuid);
	}
	
	public Obs getMatchingObservation(Set<Obs> existingObservations, String observationUuid) {
		if (existingObservations == null)
			return null;
		for (Obs obs : existingObservations) {
			if (StringUtils.equals(obs.getUuid(), observationUuid))
				return obs;
		}
		return null;
	}
}
