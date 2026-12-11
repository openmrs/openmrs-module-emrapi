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

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.openmrs.Concept;
import org.openmrs.Encounter;
import org.openmrs.Obs;
import org.openmrs.api.ConceptService;
import org.openmrs.api.EncounterService;
import org.openmrs.api.ObsService;
import org.openmrs.api.context.Context;
import org.openmrs.module.emrapi.EmrApiProperties;
import org.openmrs.module.emrapi.test.ContextSensitiveMetadataTestUtils;
import org.openmrs.test.jupiter.BaseModuleContextSensitiveTest;
import org.springframework.beans.factory.annotation.Autowired;

import static org.hamcrest.MatcherAssert.assertThat;
import static org.hamcrest.core.Is.is;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class DiagnosisMetadataComponentTest extends BaseModuleContextSensitiveTest {
	
	@Autowired
	ConceptService conceptService;
	
	@Autowired
	EncounterService encounterService;
	
	@Autowired
	ObsService obsService;
	
	@Autowired
	EmrApiProperties emrApiProperties;
	
	DiagnosisMetadata dmd;
	
	@BeforeEach
	public void setUp() {
		dmd = ContextSensitiveMetadataTestUtils.setupDiagnosisMetadata(conceptService, emrApiProperties);
	}
	
	@Test
	public void buildDiagnosisObsGroup_shouldPersistPreviousVersionOfReplacedMembers() {
		Encounter encounter = encounterService.getEncounter(3);
		Diagnosis diagnosis = new Diagnosis(new CodedOrFreeTextAnswer("non-coded pain"), Diagnosis.Order.SECONDARY,
		        Diagnosis.Certainty.PRESUMED);
		Obs group = dmd.buildDiagnosisObsGroup(diagnosis);
		encounter.addObs(group);
		encounterService.saveEncounter(encounter);
		Integer groupId = group.getObsId();
		Integer oldCertaintyId = member(group, dmd.getDiagnosisCertaintyConcept(), false).getObsId();
		Integer orderId = member(group, dmd.getDiagnosisOrderConcept(), false).getObsId();
		flushAndClear();
		
		// edit the saved diagnosis: only the certainty changes
		group = obsService.getObs(groupId);
		diagnosis.setExistingObs(group);
		diagnosis.setCertainty(Diagnosis.Certainty.CONFIRMED);
		dmd.buildDiagnosisObsGroup(diagnosis);
		encounterService.saveEncounter(group.getEncounter());
		flushAndClear();
		
		group = obsService.getObs(groupId);
		assertFalse(group.getVoided());
		Obs oldCertainty = obsService.getObs(oldCertaintyId);
		assertTrue(oldCertainty.getVoided());
		Obs newCertainty = member(group, dmd.getDiagnosisCertaintyConcept(), false);
		assertNotNull(newCertainty.getObsId());
		assertThat(newCertainty.getValueCoded(), is(dmd.getConceptFor(Diagnosis.Certainty.CONFIRMED)));
		assertNotNull(newCertainty.getPreviousVersion());
		assertThat(newCertainty.getPreviousVersion().getObsId(), is(oldCertaintyId));
		
		Obs order = member(group, dmd.getDiagnosisOrderConcept(), false);
		assertThat(order.getObsId(), is(orderId));
		assertNull(order.getPreviousVersion());
	}
	
	private void flushAndClear() {
		Context.flushSession();
		Context.clearSession();
	}
	
	private Obs member(Obs group, Concept concept, boolean voided) {
		Obs found = null;
		for (Obs candidate : group.getGroupMembers(true)) {
			if (candidate.getConcept().equals(concept) && candidate.getVoided() == voided) {
				assertNull(found, "more than one matching member for " + concept);
				found = candidate;
			}
		}
		assertNotNull(found, "no matching member for " + concept);
		return found;
	}
}
