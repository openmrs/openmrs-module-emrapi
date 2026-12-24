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

import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openmrs.ConceptClass;
import org.openmrs.ConceptComplex;
import org.openmrs.ConceptDatatype;
import org.openmrs.ConceptName;
import org.openmrs.Encounter;
import org.openmrs.EncounterType;
import org.openmrs.GlobalProperty;
import org.openmrs.Location;
import org.openmrs.Obs;
import org.openmrs.Patient;
import org.openmrs.api.AdministrationService;
import org.openmrs.api.ConceptService;
import org.openmrs.api.EncounterService;
import org.openmrs.api.LocationService;
import org.openmrs.api.ObsService;
import org.openmrs.api.PatientService;
import org.openmrs.api.context.Context;
import org.openmrs.module.emrapi.EmrApiConstants;
import org.openmrs.module.emrapi.encounter.EmrEncounterService;
import org.openmrs.module.emrapi.encounter.domain.EncounterTransaction;
import org.openmrs.obs.ComplexData;
import org.openmrs.obs.ComplexObsHandler;
import org.openmrs.test.jupiter.BaseModuleContextSensitiveTest;
import org.openmrs.util.OpenmrsConstants;
import org.springframework.beans.factory.annotation.Autowired;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.not;
import static org.hamcrest.CoreMatchers.notNullValue;
import static org.hamcrest.CoreMatchers.nullValue;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;

public class ObsMapperComplexObsComponentTest extends BaseModuleContextSensitiveTest {
	
	@Autowired
	private ObsMapper obsMapper;
	
	@Autowired
	private EmrEncounterService emrEncounterService;
	
	@Autowired
	private EncounterService encounterService;
	
	@Autowired
	private ObsService obsService;
	
	@Autowired
	private ConceptService conceptService;
	
	@Autowired
	private PatientService patientService;
	
	@Autowired
	private LocationService locationService;
	
	@Autowired
	private AdministrationService administrationService;
	
	private Patient patient;
	
	private Location location;
	
	private EncounterType encounterType;
	
	@BeforeEach
	public void setUp() {
		administrationService.saveGlobalProperty(
		    new GlobalProperty(OpenmrsConstants.GLOBAL_PROPERTY_COMPLEX_OBS_DIR, "obs_component_test"));
		patient = patientService.getPatient(2);
		location = locationService.getLocation(1);
		encounterType = encounterService.getEncounterType(1);
	}
	
	private ConceptComplex createComplexConcept(String name, String handlerName) {
		ConceptDatatype complexDatatype = conceptService.getConceptDatatypeByUuid(ConceptDatatype.COMPLEX_UUID);
		ConceptClass questionClass = conceptService.getConceptClassByName("Question");
		ConceptComplex concept = new ConceptComplex();
		concept.setHandler(handlerName);
		concept.addName(new ConceptName(name, Locale.ENGLISH));
		concept.setDatatype(complexDatatype);
		concept.setConceptClass(questionClass);
		return (ConceptComplex) conceptService.saveConcept(concept);
	}
	
	@Test
	public void shouldCreateAndUpdateTextComplexObsThroughObsMapperAndCoreTextHandler() throws Exception {
		ConceptComplex textConcept = createComplexConcept("Complex Text Note", "TextHandler");
		
		Encounter encounter = new Encounter();
		encounter.setPatient(patient);
		encounter.setLocation(location);
		encounter.setEncounterType(encounterType);
		encounter.setEncounterDatetime(new Date());
		
		EncounterTransaction.Observation createEtObs = new EncounterTransaction.Observation();
		createEtObs.setConcept(new EncounterTransaction.Concept(textConcept.getUuid()));
		createEtObs.setValue("Initial complex text note");
		
		Obs mappedCreate = obsMapper.transformEtObs(encounter, null, createEtObs);
		assertThat(mappedCreate.getValueComplex(), is(nullValue()));
		assertThat(mappedCreate.getComplexData(), is(notNullValue()));
		
		encounter.addObs(mappedCreate);
		encounterService.saveEncounter(encounter);
		Context.flushSession();
		
		Integer firstObsId = mappedCreate.getObsId();
		String firstValueComplex = mappedCreate.getValueComplex();
		assertThat(firstObsId, is(notNullValue()));
		assertThat(firstValueComplex, is(notNullValue()));
		assertThat(firstValueComplex, is(not("Initial complex text note")));
		
		Obs fetchedFirst = obsService.getComplexObs(firstObsId, ComplexObsHandler.RAW_VIEW);
		assertThat(fetchedFirst.getComplexData(), is(notNullValue()));
		assertThat(readComplexText(fetchedFirst.getComplexData().getData()), is("Initial complex text note"));
		
		EncounterTransaction.Observation updateEtObs = new EncounterTransaction.Observation();
		updateEtObs.setUuid(mappedCreate.getUuid());
		updateEtObs.setConcept(new EncounterTransaction.Concept(textConcept.getUuid()));
		updateEtObs.setValue("Updated complex text note");
		
		// ObsMapper leaves previous valueComplex intact and supplies new ComplexData on the edited obs
		Obs mappedUpdate = obsMapper.transformEtObs(encounter, mappedCreate, updateEtObs);
		assertThat(mappedUpdate.getValueComplex(), is(firstValueComplex));
		assertThat(mappedUpdate.getComplexData(), is(notNullValue()));
		
		encounter.addObs(mappedUpdate);
		encounterService.saveEncounter(encounter);
		Context.flushSession();
		Context.clearSession();
		
		Obs voidedFirst = obsService.getObs(firstObsId);
		assertThat(voidedFirst.getVoided(), is(true));
		assertThat(voidedFirst.getValueComplex(), is(firstValueComplex));
		
		Encounter reloadedEncounter = encounterService.getEncounter(encounter.getEncounterId());
		Obs activeUpdated = reloadedEncounter.getObsAtTopLevel(false).iterator().next();
		assertThat(activeUpdated.getObsId(), is(not(firstObsId)));
		assertThat(activeUpdated.getPreviousVersion().getObsId(), is(firstObsId));
		assertThat(activeUpdated.getValueComplex(), is(not(firstValueComplex)));
	}
	
	@Test
	public void shouldCreateBinaryComplexObsThroughEmrEncounterServiceSave() throws Exception {
		ConceptComplex binaryConcept = createComplexConcept("Complex Binary Attachment", "BinaryDataHandler");
		administrationService
		        .saveGlobalProperty(new GlobalProperty(EmrApiConstants.GP_UNKNOWN_PROVIDER, "Test Unknown Provider"));
		
		byte[] firstBytes = new byte[] { 10, 20, 30, 40 };
		String firstDataUri = "data:application/octet-stream;base64," + Base64.getEncoder().encodeToString(firstBytes);
		
		EncounterTransaction createTx = new EncounterTransaction();
		createTx.setPatientUuid(patient.getUuid());
		createTx.setLocationUuid(location.getUuid());
		createTx.setEncounterTypeUuid(encounterType.getUuid());
		createTx.setEncounterDateTime(new Date());
		EncounterTransaction.Observation firstObsTx = new EncounterTransaction.Observation();
		firstObsTx.setConcept(new EncounterTransaction.Concept(binaryConcept.getUuid()));
		firstObsTx.setValue(firstDataUri);
		createTx.addObservation(firstObsTx);
		
		EncounterTransaction savedTx = emrEncounterService.save(createTx);
		Context.flushSession();
		Context.clearSession();
		
		Encounter savedEncounter = encounterService.getEncounterByUuid(savedTx.getEncounterUuid());
		Obs firstObs = savedEncounter.getObsAtTopLevel(false).iterator().next();
		assertThat(firstObs.getObsId(), is(notNullValue()));
		assertThat(firstObs.getValueComplex(), is(notNullValue()));
		assertThat(firstObs.getValueComplex(), is(not(firstDataUri)));
		
		Obs firstComplex = obsService.getComplexObs(firstObs.getObsId(), ComplexObsHandler.RAW_VIEW);
		assertArrayEquals(firstBytes, readComplexBytes(firstComplex.getComplexData().getData()));
	}
	
	@Test
	public void shouldCreateAndUpdateComplexObsViaEmrEncounterServiceWithCustomHandler() throws Exception {
		final String handlerKey = "Ea234InMemoryHandler";
		final Map<String, byte[]> store = new HashMap<String, byte[]>();
		final AtomicInteger seq = new AtomicInteger(0);
		
		ComplexObsHandler inMemoryHandler = new ComplexObsHandler() {
			
			@Override
			public Obs saveObs(Obs obs) {
				try {
					Object data = obs.getComplexData().getData();
					byte[] bytes = readComplexBytes(data);
					String storageKey = "mem://" + seq.incrementAndGet() + "/" + obs.getComplexData().getTitle();
					store.put(storageKey, bytes);
					obs.setValueComplex(storageKey);
					obs.setComplexData(null);
					return obs;
				}
				catch (Exception e) {
					throw new RuntimeException(e);
				}
			}
			
			@Override
			public Obs getObs(Obs obs, String view) {
				byte[] bytes = store.get(obs.getValueComplex());
				if (bytes != null) {
					obs.setComplexData(new ComplexData(obs.getValueComplex(), bytes));
				}
				return obs;
			}
			
			@Override
			public boolean purgeComplexData(Obs obs) {
				return true;
			}
			
			@Override
			public String[] getSupportedViews() {
				return new String[] { ComplexObsHandler.RAW_VIEW };
			}
			
			@Override
			public boolean supportsView(String view) {
				return ComplexObsHandler.RAW_VIEW.equals(view);
			}
		};
		
		obsService.registerHandler(handlerKey, inMemoryHandler);
		try {
			ConceptComplex concept = createComplexConcept("InMemory Complex Concept", handlerKey);
			administrationService
			        .saveGlobalProperty(new GlobalProperty(EmrApiConstants.GP_UNKNOWN_PROVIDER, "Test Unknown Provider"));
			
			EncounterTransaction createTx = new EncounterTransaction();
			createTx.setPatientUuid(patient.getUuid());
			createTx.setLocationUuid(location.getUuid());
			createTx.setEncounterTypeUuid(encounterType.getUuid());
			createTx.setEncounterDateTime(new Date());
			EncounterTransaction.Observation createObsTx = new EncounterTransaction.Observation();
			createObsTx.setConcept(new EncounterTransaction.Concept(concept.getUuid()));
			createObsTx.setValue("First payload");
			createTx.addObservation(createObsTx);
			
			EncounterTransaction savedTx = emrEncounterService.save(createTx);
			Context.flushSession();
			Context.clearSession();
			
			Encounter savedEncounter = encounterService.getEncounterByUuid(savedTx.getEncounterUuid());
			Obs firstObs = savedEncounter.getObsAtTopLevel(false).iterator().next();
			Integer firstObsId = firstObs.getObsId();
			String firstKey = firstObs.getValueComplex();
			assertThat(store.get(firstKey), is("First payload".getBytes(StandardCharsets.UTF_8)));
			
			EncounterTransaction updateTx = new EncounterTransaction();
			updateTx.setEncounterUuid(savedTx.getEncounterUuid());
			updateTx.setPatientUuid(patient.getUuid());
			updateTx.setLocationUuid(location.getUuid());
			updateTx.setEncounterTypeUuid(encounterType.getUuid());
			updateTx.setEncounterDateTime(savedEncounter.getEncounterDatetime());
			EncounterTransaction.Observation updateObsTx = new EncounterTransaction.Observation();
			updateObsTx.setUuid(firstObs.getUuid());
			updateObsTx.setConcept(new EncounterTransaction.Concept(concept.getUuid()));
			updateObsTx.setValue("Second payload");
			updateObsTx.setObservationDateTime(firstObs.getObsDatetime());
			updateTx.addObservation(updateObsTx);
			
			emrEncounterService.save(updateTx);
			Context.flushSession();
			Context.clearSession();
			
			Obs voidedFirst = obsService.getObs(firstObsId);
			assertThat(voidedFirst.getVoided(), is(true));
			assertThat(store.get(firstKey), is("First payload".getBytes(StandardCharsets.UTF_8)));
			
			Encounter updatedEncounter = encounterService.getEncounterByUuid(savedTx.getEncounterUuid());
			Obs activeUpdated = updatedEncounter.getObsAtTopLevel(false).iterator().next();
			assertThat(activeUpdated.getObsId(), is(not(firstObsId)));
			assertThat(activeUpdated.getPreviousVersion().getObsId(), is(firstObsId));
			assertThat(activeUpdated.getValueComplex(), is(not(firstKey)));
			assertThat(store.get(activeUpdated.getValueComplex()), is("Second payload".getBytes(StandardCharsets.UTF_8)));
		}
		finally {
			obsService.removeHandler(handlerKey);
		}
	}
	
	@Test
	public void shouldStoreImageDataUriThroughCoreImageHandler() throws Exception {
		ConceptComplex imageConcept = createComplexConcept("Complex Image", "ImageHandler");
		
		BufferedImage image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
		image.setRGB(0, 0, Color.RED.getRGB());
		ByteArrayOutputStream pngOut = new ByteArrayOutputStream();
		ImageIO.write(image, "png", pngOut);
		String imageDataUri = "data:image/png;base64," + Base64.getEncoder().encodeToString(pngOut.toByteArray());
		
		Encounter encounter = new Encounter();
		encounter.setPatient(patient);
		encounter.setLocation(location);
		encounter.setEncounterType(encounterType);
		encounter.setEncounterDatetime(new Date());
		
		EncounterTransaction.Observation imgEtObs = new EncounterTransaction.Observation();
		imgEtObs.setConcept(new EncounterTransaction.Concept(imageConcept.getUuid()));
		imgEtObs.setValue(imageDataUri);
		
		Obs mapped = obsMapper.transformEtObs(encounter, null, imgEtObs);
		assertThat(mapped.getValueComplex(), is(nullValue()));
		encounter.addObs(mapped);
		encounterService.saveEncounter(encounter);
		Context.flushSession();
		
		assertThat(mapped.getObsId(), is(notNullValue()));
		assertThat(mapped.getValueComplex(), is(notNullValue()));
		Obs stored = obsService.getComplexObs(mapped.getObsId(), ComplexObsHandler.RAW_VIEW);
		assertThat(stored.getComplexData().getData(), is(notNullValue()));
	}
	
	private String readComplexText(Object data) throws Exception {
		if (data instanceof String) {
			return (String) data;
		}
		if (data instanceof char[]) {
			return new String((char[]) data);
		}
		if (data instanceof byte[]) {
			return new String((byte[]) data, StandardCharsets.UTF_8);
		}
		if (data instanceof InputStream) {
			return IOUtils.toString((InputStream) data, StandardCharsets.UTF_8);
		}
		throw new AssertionError("Unexpected complex text data type: " + (data == null ? "null" : data.getClass()));
	}
	
	private byte[] readComplexBytes(Object data) throws Exception {
		if (data instanceof byte[]) {
			return (byte[]) data;
		}
		if (data instanceof InputStream) {
			return IOUtils.toByteArray((InputStream) data);
		}
		throw new AssertionError("Unexpected complex binary data type: " + (data == null ? "null" : data.getClass()));
	}
}
