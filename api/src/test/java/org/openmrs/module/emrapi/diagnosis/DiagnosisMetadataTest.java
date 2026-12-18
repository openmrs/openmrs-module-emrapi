/*
 * This Source Code Form is subject to the terms of the Mozilla Public License,
 * v. 2.0. If a copy of the MPL was not distributed with this file, You can
 * obtain one at http://mozilla.org/MPL/2.0/. OpenMRS is also distributed under
 * the terms of the Healthcare Disclaimer located at http://openmrs.org/license.
 *
 * Copyright (C) OpenMRS Inc. OpenMRS is a registered trademark and the OpenMRS
 * graphic logo is a trademark of OpenMRS Inc.
 */
package org.openmrs.module.emrapi.diagnosis;

import org.junit.Before;
import org.junit.Test;
import org.openmrs.Concept;
import org.openmrs.ConceptAnswer;
import org.openmrs.ConceptMap;
import org.openmrs.ConceptMapType;
import org.openmrs.ConceptName;
import org.openmrs.ConceptReferenceTerm;
import org.openmrs.ConceptSource;
import org.openmrs.Obs;
import org.openmrs.api.ConceptService;
import org.openmrs.module.emrapi.EmrApiConstants;
import org.openmrs.module.emrapi.EmrApiProperties;
import org.openmrs.module.emrapi.test.MockMetadataTestUtil;

import java.util.Locale;

import static org.hamcrest.core.Is.is;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThat;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 *
 */
public class DiagnosisMetadataTest {
	
	private ConceptMapType sameAs;
	
	private ConceptSource emrConceptSource;
	
	private ConceptService conceptService;
	
	@Before
	public void setUp() throws Exception {
		sameAs = new ConceptMapType();
		emrConceptSource = new ConceptSource();
		emrConceptSource.setName(EmrApiConstants.EMR_CONCEPT_SOURCE_NAME);
		conceptService = mock(ConceptService.class);
	}
	
	@Test
	public void testConstructor() throws Exception {
		Concept codedDiagnosis = setupConcept(conceptService, "Coded Diagnosis",
		    EmrApiConstants.CONCEPT_CODE_CODED_DIAGNOSIS);
		Concept nonCodedDiagnosis = setupConcept(conceptService, "Non-Coded Diagnosis",
		    EmrApiConstants.CONCEPT_CODE_NON_CODED_DIAGNOSIS);
		Concept diagnosisOrder = setupConcept(conceptService, "Diagnosis Order",
		    EmrApiConstants.CONCEPT_CODE_DIAGNOSIS_ORDER);
		diagnosisOrder.addAnswer(new ConceptAnswer(
		        setupConcept(conceptService, "Primary", EmrApiConstants.CONCEPT_CODE_DIAGNOSIS_ORDER_PRIMARY)));
		diagnosisOrder.addAnswer(new ConceptAnswer(
		        setupConcept(conceptService, "Secondary", EmrApiConstants.CONCEPT_CODE_DIAGNOSIS_ORDER_SECONDARY)));
		Concept diagnosisCertainty = setupConcept(conceptService, "Diagnosis Certainty",
		    EmrApiConstants.CONCEPT_CODE_DIAGNOSIS_CERTAINTY);
		diagnosisCertainty.addAnswer(new ConceptAnswer(
		        setupConcept(conceptService, "Confirmed", EmrApiConstants.CONCEPT_CODE_DIAGNOSIS_CERTAINTY_CONFIRMED)));
		diagnosisCertainty.addAnswer(new ConceptAnswer(
		        setupConcept(conceptService, "Presumed", EmrApiConstants.CONCEPT_CODE_DIAGNOSIS_CERTAINTY_PRESUMED)));
		
		Concept diagnosisSet = setupConcept(conceptService, "Diagnosis Set",
		    EmrApiConstants.CONCEPT_CODE_DIAGNOSIS_CONCEPT_SET);
		diagnosisSet.addSetMember(codedDiagnosis);
		diagnosisSet.addSetMember(nonCodedDiagnosis);
		diagnosisSet.addSetMember(diagnosisOrder);
		diagnosisSet.addSetMember(diagnosisCertainty);
		
		DiagnosisMetadata diagnosisMetadata = new DiagnosisMetadata(conceptService, emrConceptSource);
		assertThat(diagnosisMetadata.getDiagnosisSetConcept(), is(diagnosisSet));
		assertThat(diagnosisMetadata.getCodedDiagnosisConcept(), is(codedDiagnosis));
		assertThat(diagnosisMetadata.getNonCodedDiagnosisConcept(), is(nonCodedDiagnosis));
		assertThat(diagnosisMetadata.getDiagnosisOrderConcept(), is(diagnosisOrder));
		assertThat(diagnosisMetadata.getDiagnosisCertaintyConcept(), is(diagnosisCertainty));
	}
	
	private Concept setupConcept(ConceptService mockConceptService, String name, String mappingCode) {
		Concept concept = new Concept();
		concept.addName(new ConceptName(name, Locale.ENGLISH));
		concept.addConceptMapping(new ConceptMap(new ConceptReferenceTerm(emrConceptSource, mappingCode, null), sameAs));
		when(mockConceptService.getConceptByMapping(mappingCode, emrConceptSource.getName())).thenReturn(concept);
		return concept;
	}
	
	@Test
	public void buildDiagnosisObsGroup_should_createNewObsGroup() throws Exception {
		String nonCodedAnswer = "Free text";
		
		EmrApiProperties emrApiProperties = mock(EmrApiProperties.class);
		MockMetadataTestUtil.setupMockConceptService(conceptService, emrApiProperties);
		MockMetadataTestUtil.setupDiagnosisMetadata(emrApiProperties, conceptService);
		
		Diagnosis diagnosis = new Diagnosis(new CodedOrFreeTextAnswer(nonCodedAnswer), Diagnosis.Order.PRIMARY);
		diagnosis.setCertainty(Diagnosis.Certainty.PRESUMED);
		
		DiagnosisMetadata dmd = emrApiProperties.getDiagnosisMetadata();
		Obs obs = dmd.buildDiagnosisObsGroup(diagnosis);
		
		assertThat(obs.getConcept(), is(dmd.getDiagnosisSetConcept()));
		assertThat(obs.getGroupMembers().size(), is(3));
		assertTrue(hasGroupMember(obs, dmd.getDiagnosisOrderConcept(), dmd.getConceptFor(Diagnosis.Order.PRIMARY), false));
		assertTrue(
		    hasGroupMember(obs, dmd.getDiagnosisCertaintyConcept(), dmd.getConceptFor(Diagnosis.Certainty.PRESUMED), false));
		assertTrue(hasGroupMember(obs, dmd.getNonCodedDiagnosisConcept(), nonCodedAnswer, false));
	}
	
	@Test
	public void buildDiagnosisObsGroup_should_editExistingObsGroup() throws Exception {
		String oldNonCodedAnswer = "Free text";
		String newNonCodedAnswer = "Another answer";
		
		EmrApiProperties emrApiProperties = mock(EmrApiProperties.class);
		MockMetadataTestUtil.setupMockConceptService(conceptService, emrApiProperties);
		MockMetadataTestUtil.setupDiagnosisMetadata(emrApiProperties, conceptService);
		
		// first, build the original obs
		Diagnosis diagnosis = new Diagnosis(new CodedOrFreeTextAnswer(oldNonCodedAnswer), Diagnosis.Order.PRIMARY);
		diagnosis.setCertainty(Diagnosis.Certainty.PRESUMED);
		
		DiagnosisMetadata dmd = emrApiProperties.getDiagnosisMetadata();
		Obs obs = dmd.buildDiagnosisObsGroup(diagnosis);
		
		// now modify it
		diagnosis.setExistingObs(obs);
		diagnosis.setCertainty(Diagnosis.Certainty.CONFIRMED);
		diagnosis.setDiagnosis(new CodedOrFreeTextAnswer(newNonCodedAnswer));
		obs = dmd.buildDiagnosisObsGroup(diagnosis);
		
		assertThat(obs.getConcept(), is(dmd.getDiagnosisSetConcept()));
		assertThat(obs.getGroupMembers(false).size(), is(3));
		assertThat(obs.getGroupMembers(true).size(), is(5));
		assertTrue(hasGroupMember(obs, dmd.getDiagnosisOrderConcept(), dmd.getConceptFor(Diagnosis.Order.PRIMARY), false));
		assertTrue(hasGroupMember(obs, dmd.getDiagnosisCertaintyConcept(), dmd.getConceptFor(Diagnosis.Certainty.CONFIRMED),
		    false));
		assertTrue(hasGroupMember(obs, dmd.getNonCodedDiagnosisConcept(), newNonCodedAnswer, false));
		assertTrue(
		    hasGroupMember(obs, dmd.getDiagnosisCertaintyConcept(), dmd.getConceptFor(Diagnosis.Certainty.PRESUMED), true));
		assertTrue(hasGroupMember(obs, dmd.getNonCodedDiagnosisConcept(), oldNonCodedAnswer, true));
		
	}
	
	@Test
	public void buildDiagnosisObsGroup_shouldSetPreviousVersionOnReplacedMembers() throws Exception {
		EmrApiProperties emrApiProperties = mock(EmrApiProperties.class);
		MockMetadataTestUtil.setupMockConceptService(conceptService, emrApiProperties);
		MockMetadataTestUtil.setupDiagnosisMetadata(emrApiProperties, conceptService);
		DiagnosisMetadata dmd = emrApiProperties.getDiagnosisMetadata();
		
		Diagnosis diagnosis = new Diagnosis(new CodedOrFreeTextAnswer("Free text"), Diagnosis.Order.SECONDARY);
		diagnosis.setCertainty(Diagnosis.Certainty.PRESUMED);
		Obs obs = dmd.buildDiagnosisObsGroup(diagnosis);
		Obs oldOrder = findMember(obs, dmd.getDiagnosisOrderConcept(), false);
		Obs oldCertainty = findMember(obs, dmd.getDiagnosisCertaintyConcept(), false);
		Obs diagnosisValue = findMember(obs, dmd.getNonCodedDiagnosisConcept(), false);
		
		// change the order and certainty, keep the diagnosis itself
		diagnosis.setExistingObs(obs);
		diagnosis.setOrder(Diagnosis.Order.PRIMARY);
		diagnosis.setCertainty(Diagnosis.Certainty.CONFIRMED);
		obs = dmd.buildDiagnosisObsGroup(diagnosis);
		
		Obs newOrder = findMember(obs, dmd.getDiagnosisOrderConcept(), false);
		Obs newCertainty = findMember(obs, dmd.getDiagnosisCertaintyConcept(), false);
		assertThat(newOrder.getValueCoded(), is(dmd.getConceptFor(Diagnosis.Order.PRIMARY)));
		assertThat(newOrder.getPreviousVersion(), is(oldOrder));
		assertThat(newCertainty.getValueCoded(), is(dmd.getConceptFor(Diagnosis.Certainty.CONFIRMED)));
		assertThat(newCertainty.getPreviousVersion(), is(oldCertainty));
		
		// the unchanged diagnosis value is left alone
		assertThat(findMember(obs, dmd.getNonCodedDiagnosisConcept(), false), is(diagnosisValue));
		assertNull(diagnosisValue.getPreviousVersion());
		assertThat(obs.getGroupMembers(true).size(), is(5));
	}
	
	@Test
	public void buildDiagnosisObsGroup_shouldNotSetPreviousVersionOnANewObsGroup() throws Exception {
		EmrApiProperties emrApiProperties = mock(EmrApiProperties.class);
		MockMetadataTestUtil.setupMockConceptService(conceptService, emrApiProperties);
		MockMetadataTestUtil.setupDiagnosisMetadata(emrApiProperties, conceptService);
		
		Diagnosis diagnosis = new Diagnosis(new CodedOrFreeTextAnswer("Free text"), Diagnosis.Order.PRIMARY);
		diagnosis.setCertainty(Diagnosis.Certainty.PRESUMED);
		Obs obs = emrApiProperties.getDiagnosisMetadata().buildDiagnosisObsGroup(diagnosis);
		
		assertNull(obs.getPreviousVersion());
		for (Obs member : obs.getGroupMembers(true)) {
			assertNull(member.getPreviousVersion());
		}
	}
	
	private Obs findMember(Obs obsGroup, Concept question, boolean isVoided) {
		return obsGroup.getGroupMembers(true).stream()
		        .filter(obs -> obs.getConcept().equals(question) && obs.isVoided() == isVoided).findFirst().orElse(null);
	}
	
	private boolean hasGroupMember(Obs obsGroup, Concept question, Object answer, boolean isVoided) {
		return obsGroup.getGroupMembers(true).stream().anyMatch(obs -> obs.getConcept().equals(question)
		        && obs.isVoided() == isVoided
		        && ((answer instanceof Concept && obs.getValueCoded() != null && obs.getValueCoded().equals(answer))
		                || (answer instanceof String && obs.getValueText() != null && obs.getValueText().equals(answer))));
	}
	
}
