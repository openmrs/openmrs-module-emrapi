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
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.openmrs.Concept;
import org.openmrs.ConceptComplex;
import org.openmrs.ConceptDatatype;
import org.openmrs.Encounter;
import org.openmrs.Obs;
import org.openmrs.api.ConceptService;
import org.openmrs.api.ObsService;
import org.openmrs.api.OrderService;
import org.openmrs.module.emrapi.EmrApiProperties;
import org.openmrs.module.emrapi.encounter.domain.EncounterTransaction;
import org.openmrs.obs.ComplexData;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.hamcrest.CoreMatchers.instanceOf;
import static org.hamcrest.CoreMatchers.is;
import static org.hamcrest.CoreMatchers.notNullValue;
import static org.hamcrest.CoreMatchers.nullValue;
import static org.hamcrest.CoreMatchers.sameInstance;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

public class ObsMapperComplexObsTest {
	
	private static final String COMPLEX_CONCEPT_UUID = "complex-concept-uuid";
	
	@Mock
	private ConceptService conceptService;
	
	@Mock
	private EmrApiProperties emrApiProperties;
	
	@Mock
	private ObsService obsService;
	
	@Mock
	private OrderService orderService;
	
	private ObsMapper obsMapper;
	
	private Encounter encounter;
	
	private Concept complexConcept;
	
	@BeforeEach
	public void setUp() {
		MockitoAnnotations.initMocks(this);
		obsMapper = new ObsMapper(conceptService, emrApiProperties, obsService, orderService);
		encounter = new Encounter();
		
		ConceptDatatype complexDatatype = new ConceptDatatype();
		complexDatatype.setUuid(ConceptDatatype.COMPLEX_UUID);
		complexDatatype.setHl7Abbreviation("ED");
		ConceptComplex complexConcept = new ConceptComplex();
		complexConcept.setUuid(COMPLEX_CONCEPT_UUID);
		complexConcept.setDatatype(complexDatatype);
		this.complexConcept = complexConcept;
		when(conceptService.getConceptByUuid(COMPLEX_CONCEPT_UUID)).thenReturn(complexConcept);
	}
	
	@Test
	public void shouldSetComplexDataForStringValueWithoutTouchingValueComplexOrHandler() throws Exception {
		EncounterTransaction.Observation etObs = new EncounterTransaction.Observation();
		etObs.setConcept(new EncounterTransaction.Concept(COMPLEX_CONCEPT_UUID));
		etObs.setValue("Clinical attachment note");
		
		Obs mapped = obsMapper.transformEtObs(encounter, null, etObs);
		
		assertThat(mapped.getValueComplex(), is(nullValue()));
		assertThat(mapped.getComplexData(), is(notNullValue()));
		assertThat(mapped.getComplexData().getMimeType(), is("text/plain"));
		assertThat(mapped.getComplexData().getTitle(), is(mapped.getUuid() + ".txt"));
		assertThat(mapped.getComplexData().getData(), is(instanceOf(InputStream.class)));
		assertThat(IOUtils.toString((InputStream) mapped.getComplexData().getData(), StandardCharsets.UTF_8),
		    is("Clinical attachment note"));
		verifyNoInteractions(obsService);
	}
	
	@Test
	public void shouldDecodeDataUriIntoComplexDataWithMimeTypeAndExtension() throws Exception {
		byte[] rawBytes = new byte[] { 1, 2, 3, 4 };
		String dataUri = "data:image/png;base64," + Base64.getEncoder().encodeToString(rawBytes);
		
		EncounterTransaction.Observation etObs = new EncounterTransaction.Observation();
		etObs.setConcept(new EncounterTransaction.Concept(COMPLEX_CONCEPT_UUID));
		etObs.setValue(dataUri);
		
		Obs mapped = obsMapper.transformEtObs(encounter, null, etObs);
		
		assertThat(mapped.getValueComplex(), is(nullValue()));
		assertThat(mapped.getComplexData(), is(notNullValue()));
		assertThat(mapped.getComplexData().getMimeType(), is("image/png"));
		assertThat(mapped.getComplexData().getTitle(), is(mapped.getUuid() + ".png"));
		assertThat(mapped.getComplexData().getLength(), is(4L));
		assertArrayEquals(rawBytes, IOUtils.toByteArray((InputStream) mapped.getComplexData().getData()));
		verifyNoInteractions(obsService);
	}
	
	@Test
	public void shouldPassThroughExistingComplexDataUnchanged() {
		ComplexData complexData = new ComplexData("report.pdf", new ByteArrayInputStream(new byte[] { 9, 8 }));
		complexData.setMimeType("application/pdf");
		
		EncounterTransaction.Observation etObs = new EncounterTransaction.Observation();
		etObs.setConcept(new EncounterTransaction.Concept(COMPLEX_CONCEPT_UUID));
		etObs.setValue(complexData);
		
		Obs mapped = obsMapper.transformEtObs(encounter, null, etObs);
		
		assertThat(mapped.getValueComplex(), is(nullValue()));
		assertThat(mapped.getComplexData(), is(sameInstance(complexData)));
		verifyNoInteractions(obsService);
	}
	
	@Test
	public void shouldSupportStructuredMapWithTitleMimeTypeAndBase64Payload() throws Exception {
		byte[] rawBytes = "PDF-BYTES".getBytes(StandardCharsets.UTF_8);
		Map<String, Object> valueMap = new LinkedHashMap<String, Object>();
		valueMap.put("title", "lab-report");
		valueMap.put("mimeType", "application/pdf");
		valueMap.put("base64", Base64.getEncoder().encodeToString(rawBytes));
		
		EncounterTransaction.Observation etObs = new EncounterTransaction.Observation();
		etObs.setConcept(new EncounterTransaction.Concept(COMPLEX_CONCEPT_UUID));
		etObs.setValue(valueMap);
		
		Obs mapped = obsMapper.transformEtObs(encounter, null, etObs);
		
		assertThat(mapped.getValueComplex(), is(nullValue()));
		assertThat(mapped.getComplexData().getTitle(), is("lab-report.pdf"));
		assertThat(mapped.getComplexData().getMimeType(), is("application/pdf"));
		assertArrayEquals(rawBytes, IOUtils.toByteArray((InputStream) mapped.getComplexData().getData()));
		verifyNoInteractions(obsService);
	}
	
	@Test
	public void shouldSupportByteArrayCharArrayReaderAndRenderedImagePayloads() throws Exception {
		EncounterTransaction.Observation byteObs = new EncounterTransaction.Observation();
		byteObs.setConcept(new EncounterTransaction.Concept(COMPLEX_CONCEPT_UUID));
		byteObs.setValue(new byte[] { 5, 6, 7 });
		Obs mappedBytes = obsMapper.transformEtObs(encounter, null, byteObs);
		assertArrayEquals(new byte[] { 5, 6, 7 }, IOUtils.toByteArray((InputStream) mappedBytes.getComplexData().getData()));
		assertThat(mappedBytes.getComplexData().getLength(), is(3L));
		
		EncounterTransaction.Observation charObs = new EncounterTransaction.Observation();
		charObs.setConcept(new EncounterTransaction.Concept(COMPLEX_CONCEPT_UUID));
		charObs.setValue(new char[] { 'o', 'k' });
		Obs mappedChars = obsMapper.transformEtObs(encounter, null, charObs);
		assertThat((char[]) mappedChars.getComplexData().getData(), is(new char[] { 'o', 'k' }));
		
		Reader reader = new StringReader("stream");
		EncounterTransaction.Observation readerObs = new EncounterTransaction.Observation();
		readerObs.setConcept(new EncounterTransaction.Concept(COMPLEX_CONCEPT_UUID));
		readerObs.setValue(reader);
		Obs mappedReader = obsMapper.transformEtObs(encounter, null, readerObs);
		assertThat(mappedReader.getComplexData().getData(), is(sameInstance((Object) reader)));
		
		BufferedImage image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
		EncounterTransaction.Observation imageObs = new EncounterTransaction.Observation();
		imageObs.setConcept(new EncounterTransaction.Concept(COMPLEX_CONCEPT_UUID));
		imageObs.setValue(image);
		Obs mappedImage = obsMapper.transformEtObs(encounter, null, imageObs);
		assertThat(mappedImage.getComplexData().getData(), is(sameInstance((Object) image)));
		assertThat(mappedImage.getComplexData().getTitle(), is(mappedImage.getUuid() + ".png"));
		
		verifyNoInteractions(obsService);
	}
	
	@Test
	public void shouldPreserveExistingValueComplexWhenUpdatingComplexObsAndMarkDirty() throws Exception {
		Obs existingObs = new Obs(101);
		existingObs.setUuid("existing-obs-uuid");
		existingObs.setConcept(complexConcept);
		existingObs.setObsDatetime(new Date());
		existingObs.setValueComplex("text file|existing.txt");
		
		EncounterTransaction.Observation updateEtObs = new EncounterTransaction.Observation();
		updateEtObs.setUuid("existing-obs-uuid");
		updateEtObs.setConcept(new EncounterTransaction.Concept(COMPLEX_CONCEPT_UUID));
		updateEtObs.setValue("Updated clinical note");
		
		Obs updated = obsMapper.transformEtObs(encounter, existingObs, updateEtObs);
		
		assertThat(updated, is(sameInstance(existingObs)));
		assertThat(updated.getValueComplex(), is("text file|existing.txt"));
		assertThat(updated.isDirty(), is(true));
		assertThat(updated.getComplexData(), is(notNullValue()));
		assertThat(IOUtils.toString((InputStream) updated.getComplexData().getData(), StandardCharsets.UTF_8),
		    is("Updated clinical note"));
		verifyNoInteractions(obsService);
	}
	
	@Test
	public void shouldRejectInvalidBase64AndMissingMapData() {
		EncounterTransaction.Observation badUriObs = new EncounterTransaction.Observation();
		badUriObs.setConcept(new EncounterTransaction.Concept(COMPLEX_CONCEPT_UUID));
		badUriObs.setValue("data:image/png;base64,not!valid!");
		assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable() {
			
			@Override
			public void execute() {
				obsMapper.transformEtObs(encounter, null, badUriObs);
			}
		});
		
		EncounterTransaction.Observation emptyMapObs = new EncounterTransaction.Observation();
		emptyMapObs.setConcept(new EncounterTransaction.Concept(COMPLEX_CONCEPT_UUID));
		emptyMapObs.setValue(Collections.singletonMap("title", "only-title.txt"));
		assertThrows(IllegalArgumentException.class, new org.junit.jupiter.api.function.Executable() {
			
			@Override
			public void execute() {
				obsMapper.transformEtObs(encounter, null, emptyMapObs);
			}
		});
	}
}
