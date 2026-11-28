/*
 * This Source Code Form is subject to the terms of the Mozilla Public License,
 * v. 2.0. If a copy of the MPL was not distributed with this file, You can
 * obtain one at http://mozilla.org/MPL/2.0/. OpenMRS is also distributed under
 * the terms of the Healthcare Disclaimer located at http://openmrs.org/license.
 *
 * Copyright (C) OpenMRS Inc. OpenMRS is a registered trademark and the OpenMRS
 * graphic logo is a trademark of OpenMRS Inc.
 */
package org.openmrs.module.emrapi.utils;

import org.junit.jupiter.api.AfterEach;
import org.hamcrest.MatcherAssert;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.openmrs.Patient;
import org.openmrs.User;
import org.openmrs.api.AdministrationService;
import org.openmrs.api.PatientService;
import org.openmrs.api.UserService;
import org.openmrs.api.context.Context;
import org.openmrs.module.emrapi.EmrApiConstants;
import org.openmrs.util.OpenmrsConstants;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.TimeZone;

import static org.hamcrest.core.Is.is;
import static org.hamcrest.MatcherAssert.assertThat;
import static org.mockito.Mockito.*;

public class GeneralUtilsTest {
	
	private MockedStatic<Context> mockedContext;
	
	@BeforeEach
	public void setup() {
		mockedContext = Mockito.mockStatic(Context.class);
	}
	
	@AfterEach
	public void tearDown() {
		mockedContext.close();
	}
	
	@Test
	public void startOfDay_shouldTakeTheEarlierMidnightWhenTheClocksWentBackAcrossIt() {
		// in Havana the clocks went back from 01:00 to 00:00 on 2003-10-26, so that day's midnight came at
		// 04:00 and again at 05:00 UTC
		inTimeZone("America/Havana", () -> {
			Date afterTheChange = Date.from(Instant.parse("2003-10-26T05:30:00Z"));
			assertThat(GeneralUtils.startOfDay(afterTheChange), is(Date.from(Instant.parse("2003-10-26T04:00:00Z"))));
			assertThat(GeneralUtils.midnightOf(afterTheChange), is(Date.from(Instant.parse("2003-10-26T05:00:00Z"))));
		});
	}
	
	@Test
	public void endOfDay_shouldKeepTheOffsetOfTheDateWhenTheEndOfItsDayCameTwice() {
		// in Santiago the clocks went back from 00:00 to 23:00 on 2019-04-07, so 23:59:59.999 on April 6
		// came at 02:59:59.999 and again at 03:59:59.999 UTC
		inTimeZone("America/Santiago", () -> {
			assertThat(GeneralUtils.endOfDay(Date.from(Instant.parse("2019-04-07T02:30:00Z"))),
			    is(Date.from(Instant.parse("2019-04-07T02:59:59.999Z"))));
			assertThat(GeneralUtils.endOfDay(Date.from(Instant.parse("2019-04-07T03:30:00Z"))),
			    is(Date.from(Instant.parse("2019-04-07T03:59:59.999Z"))));
		});
	}
	
	private static void inTimeZone(String zone, Runnable test) {
		TimeZone saved = TimeZone.getDefault();
		TimeZone.setDefault(TimeZone.getTimeZone(zone));
		try {
			test.run();
		}
		finally {
			TimeZone.setDefault(saved);
		}
	}
	
	@Test
	public void shouldGetDefaultLocaleForUser() {
		User user = new User();
		user.setUserProperty(OpenmrsConstants.USER_PROPERTY_DEFAULT_LOCALE, "ht");
		Assertions.assertEquals("ht", GeneralUtils.getDefaultLocale(user).toString());
	}
	
	@Test
	public void setPropertyIfDifferent_shouldChangePropertyWhenDifferent() throws Exception {
		Date date = new Date();
		Patient p = new Patient();
		
		boolean changed = GeneralUtils.setPropertyIfDifferent(p, "birthdate", date);
		assertThat(changed, is(true));
		assertThat(p.getBirthdate(), is(date));
	}
	
	@Test
	public void setPropertyIfDifferent_shouldNotChangePropertyWhenAlreadySet() throws Exception {
		Date date = new Date();
		Patient p = new Patient();
		p.setBirthdate(date);
		
		boolean changed = GeneralUtils.setPropertyIfDifferent(p, "birthdate", date);
		assertThat(changed, is(false));
		assertThat(p.getBirthdate(), is(date));
	}
	
	/**
	 * @verifies return a list of the patients last viewed by the specified user
	 * @see GeneralUtils#getLastViewedPatients(org.openmrs.User)
	 */
	@Test
	public void getLastViewedPatients_shouldReturnAListOfThePatientsLastViewedByTheSpecifiedUser() throws Exception {
		User user = new User(1);
		user.setUserProperty(EmrApiConstants.USER_PROPERTY_NAME_LAST_VIEWED_PATIENT_IDS, "2,6,7");
		AdministrationService as = mock(AdministrationService.class);
		PatientService ps = mock(PatientService.class);
		UserService us = mock(UserService.class);
		mockedContext.when(Context::getAdministrationService).thenReturn(as);
		mockedContext.when(Context::getPatientService).thenReturn(ps);
		mockedContext.when(Context::getUserService).thenReturn(us);
		when(as.getGlobalProperty(Mockito.eq(EmrApiConstants.UNKNOWN_PATIENT_PERSON_ATTRIBUTE_TYPE_NAME))).thenReturn("");
		when(ps.getPatient(eq(2))).thenReturn(new Patient(2));
		when(ps.getPatient(eq(6))).thenReturn(new Patient(6));
		when(ps.getPatient(eq(7))).thenReturn(new Patient(7));
		when(us.getUser(eq(user.getId()))).thenReturn(user);
		
		List<Patient> lastViewed = GeneralUtils.getLastViewedPatients(user);
		Assertions.assertEquals(7, lastViewed.get(0).getId().intValue());
		Assertions.assertEquals(6, lastViewed.get(1).getId().intValue());
		Assertions.assertEquals(2, lastViewed.get(2).getId().intValue());
	}
	
	/**
	 * @verifies not return voided patients
	 * @see GeneralUtils#getLastViewedPatients(org.openmrs.User)
	 */
	@Test
	public void getLastViewedPatients_shouldNotReturnVoidedPatients() throws Exception {
		Patient voided = new Patient(999);
		voided.setVoided(true);
		User user = new User(1);
		user.setUserProperty(EmrApiConstants.USER_PROPERTY_NAME_LAST_VIEWED_PATIENT_IDS, "2,999,3");
		AdministrationService as = mock(AdministrationService.class);
		PatientService ps = mock(PatientService.class);
		UserService us = mock(UserService.class);
		mockedContext.when(Context::getAdministrationService).thenReturn(as);
		mockedContext.when(Context::getPatientService).thenReturn(ps);
		mockedContext.when(Context::getUserService).thenReturn(us);
		when(as.getGlobalProperty(Mockito.eq(EmrApiConstants.UNKNOWN_PATIENT_PERSON_ATTRIBUTE_TYPE_NAME))).thenReturn("");
		when(ps.getPatient(eq(2))).thenReturn(new Patient(2));
		when(ps.getPatient(eq(3))).thenReturn(new Patient(3));
		when(ps.getPatient(eq(999))).thenReturn(voided);
		when(us.getUser(eq(user.getId()))).thenReturn(user);
		
		List<Patient> lastViewed = GeneralUtils.getLastViewedPatients(user);
		Assertions.assertEquals(2, lastViewed.size());
		Assertions.assertEquals(3, lastViewed.get(0).getId().intValue());
		Assertions.assertEquals(2, lastViewed.get(1).getId().intValue());
	}
	
}
