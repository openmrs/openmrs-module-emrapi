/*
 * This Source Code Form is subject to the terms of the Mozilla Public License,
 * v. 2.0. If a copy of the MPL was not distributed with this file, You can
 * obtain one at http://mozilla.org/MPL/2.0/. OpenMRS is also distributed under
 * the terms of the Healthcare Disclaimer located at http://openmrs.org/license.
 *
 * Copyright (C) OpenMRS Inc. OpenMRS is a registered trademark and the OpenMRS
 * graphic logo is a trademark of OpenMRS Inc.
 */
package org.openmrs.module.emrapi.descriptor;

import org.hamcrest.core.IsNull;
import org.junit.Before;
import org.junit.Test;
import org.openmrs.Concept;
import org.openmrs.Obs;
import org.openmrs.api.ConceptService;
import org.openmrs.module.emrapi.diagnosis.CodedOrFreeTextAnswer;

import static org.hamcrest.core.Is.is;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThat;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

public class ConceptSetDescriptorTest {
	
	private ConceptService conceptService;
	
	private Concept setConcept;
	
	private Concept firstMemberConcept;
	
	private Concept secondMemberConcept;
	
	@Before
	public void setup() {
		conceptService = mock(ConceptService.class);
		
		setConcept = new Concept();
		firstMemberConcept = new Concept();
		secondMemberConcept = new Concept();
		setConcept.addSetMember(firstMemberConcept);
		setConcept.addSetMember(secondMemberConcept);
		
		when(conceptService.getConceptByMapping("setConceptCode", "someConceptSource")).thenReturn(setConcept);
		when(conceptService.getConceptByMapping("firstMemberConceptCode", "someConceptSource"))
		        .thenReturn(firstMemberConcept);
		when(conceptService.getConceptByMapping("secondMemberConceptCode", "someConceptSource"))
		        .thenReturn(secondMemberConcept);
	}
	
	@Test
	public void shouldProperlySetupConcepts() {
		
		ConceptSetDescriptorImpl conceptSetDescriptorImpl = new ConceptSetDescriptorImpl();
		
		conceptSetDescriptorImpl.setup(conceptService, "someConceptSource",
		    ConceptSetDescriptorField.required("setConcept", "setConceptCode"),
		    ConceptSetDescriptorField.required("firstMemberConcept", "firstMemberConceptCode"),
		    ConceptSetDescriptorField.required("secondMemberConcept", "secondMemberConceptCode"));
		
		assertThat(conceptSetDescriptorImpl.getSetConcept(), is(setConcept));
		assertThat(conceptSetDescriptorImpl.getFirstMemberConcept(), is(firstMemberConcept));
		assertThat(conceptSetDescriptorImpl.getSecondMemberConcept(), is(secondMemberConcept));
		
	}
	
	@Test(expected = IllegalStateException.class)
	public void shouldRaiseExceptionIfRequiredConceptDoesNotExist() {
		
		ConceptSetDescriptorImpl conceptSetDescriptorImpl = new ConceptSetDescriptorImpl();
		
		conceptSetDescriptorImpl.setup(conceptService, "someConceptSource",
		    ConceptSetDescriptorField.required("setConcept", "setConceptCode"),
		    ConceptSetDescriptorField.required("firstMemberConcept", "nonExistingConceptCode"));
	}
	
	@Test
	public void shouldNotRaiseExceptionIfOptionalConceptDoesNotExist() {
		
		ConceptSetDescriptorImpl conceptSetDescriptorImpl = new ConceptSetDescriptorImpl();
		
		conceptSetDescriptorImpl.setup(conceptService, "someConceptSource",
		    ConceptSetDescriptorField.required("setConcept", "setConceptCode"),
		    ConceptSetDescriptorField.optional("firstMemberConcept", "nonExistingConceptCode"));
		
		assertThat(conceptSetDescriptorImpl.getSetConcept(), is(setConcept));
		assertThat(conceptSetDescriptorImpl.getFirstMemberConcept(), IsNull.nullValue());
	}
	
	@Test
	public void setCodedMember_shouldSetPreviousVersionWhenReplacingAMember() {
		Concept oldAnswer = new Concept();
		Concept newAnswer = new Concept();
		Obs group = groupWith(codedObs(firstMemberConcept, oldAnswer));
		Obs oldMember = group.getGroupMembers().iterator().next();
		
		new ConceptSetDescriptorImpl().setCodedMember(group, firstMemberConcept, newAnswer, null);
		
		assertTrue(oldMember.getVoided());
		Obs newMember = activeMember(group, firstMemberConcept);
		assertThat(newMember.getValueCoded(), is(newAnswer));
		assertThat(newMember.getPreviousVersion(), is(oldMember));
	}
	
	@Test
	public void setCodedMember_shouldNotTouchAMemberWhoseValueIsUnchanged() {
		Concept answer = new Concept();
		Obs group = groupWith(codedObs(firstMemberConcept, answer));
		Obs member = group.getGroupMembers().iterator().next();
		
		new ConceptSetDescriptorImpl().setCodedMember(group, firstMemberConcept, answer, null);
		
		assertFalse(member.getVoided());
		assertThat(group.getGroupMembers(true).size(), is(1));
		assertNull(member.getPreviousVersion());
	}
	
	@Test
	public void setCodedMember_shouldNotSetPreviousVersionWhenAddingANewMember() {
		Obs group = groupWith(codedObs(secondMemberConcept, new Concept()));
		
		new ConceptSetDescriptorImpl().setCodedMember(group, firstMemberConcept, new Concept(), null);
		
		assertNull(activeMember(group, firstMemberConcept).getPreviousVersion());
	}
	
	@Test
	public void setCodedMember_shouldVoidAnExistingMemberWhenTheNewAnswerIsNull() {
		Obs group = groupWith(codedObs(firstMemberConcept, new Concept()));
		Obs member = group.getGroupMembers().iterator().next();
		
		new ConceptSetDescriptorImpl().setCodedMember(group, firstMemberConcept, null, null);
		
		assertTrue(member.getVoided());
		assertThat(group.getGroupMembers(false).size(), is(0));
	}
	
	@Test
	public void setCodedOrFreeTextMember_shouldSetPreviousVersionWhenReplacingAFreeTextMember() {
		Obs oldMember = new Obs();
		oldMember.setConcept(secondMemberConcept);
		oldMember.setValueText("old text");
		Obs group = groupWith(oldMember);
		
		new ConceptSetDescriptorImpl().setCodedOrFreeTextMember(group, new CodedOrFreeTextAnswer("new text"),
		    firstMemberConcept, secondMemberConcept);
		
		assertTrue(oldMember.getVoided());
		Obs newMember = activeMember(group, secondMemberConcept);
		assertThat(newMember.getValueText(), is("new text"));
		assertThat(newMember.getPreviousVersion(), is(oldMember));
	}
	
	@Test
	public void setCodedOrFreeTextMember_shouldSwitchFromCodedToFreeTextWithoutLinkingDifferentConcepts() {
		Obs codedMember = codedObs(firstMemberConcept, new Concept());
		Obs group = groupWith(codedMember);
		
		new ConceptSetDescriptorImpl().setCodedOrFreeTextMember(group, new CodedOrFreeTextAnswer("free text"),
		    firstMemberConcept, secondMemberConcept);
		
		assertTrue(codedMember.getVoided());
		Obs freeTextMember = activeMember(group, secondMemberConcept);
		assertThat(freeTextMember.getValueText(), is("free text"));
		assertNull(freeTextMember.getPreviousVersion());
	}
	
	private Obs codedObs(Concept question, Concept answer) {
		Obs obs = new Obs();
		obs.setConcept(question);
		obs.setValueCoded(answer);
		return obs;
	}
	
	private Obs groupWith(Obs... members) {
		Obs group = new Obs();
		group.setConcept(setConcept);
		for (Obs member : members) {
			group.addGroupMember(member);
		}
		return group;
	}
	
	private Obs activeMember(Obs group, Concept concept) {
		Obs found = null;
		for (Obs member : group.getGroupMembers(false)) {
			if (member.getConcept().equals(concept)) {
				assertNull("more than one active member for the concept", found);
				found = member;
			}
		}
		return found;
	}
	
	public class ConceptSetDescriptorImpl extends ConceptSetDescriptor {
		
		private Concept setConcept;
		
		private Concept firstMemberConcept;
		
		private Concept secondMemberConcept;
		
		public ConceptSetDescriptorImpl() {
			
		}
		
		public Concept getSetConcept() {
			return setConcept;
		}
		
		public void setSetConcept(Concept setConcept) {
			this.setConcept = setConcept;
		}
		
		public Concept getFirstMemberConcept() {
			return firstMemberConcept;
		}
		
		public void setFirstMemberConcept(Concept firstMemberConcept) {
			this.firstMemberConcept = firstMemberConcept;
		}
		
		public Concept getSecondMemberConcept() {
			return secondMemberConcept;
		}
		
		public void setSecondMemberConcept(Concept secondMemberConcept) {
			this.secondMemberConcept = secondMemberConcept;
		}
	}
}
