package com.example.quickband.ui.screen

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportingValidationTest {
    private val draft = ReportingState(incident = null, people = null, landmark = " ",
        barangay = "", coordinates = "", lat = null, lng = null, photos = emptyList())

    @Test fun emptyFormIdentifiesEachMissingRequiredInput() {
        val result = draft.validateFields()
        assertTrue(result.incidentError.isNotEmpty())
        assertTrue(result.peopleError.isNotEmpty())
        assertTrue(result.landmarkError.isNotEmpty())
    }

    @Test fun currentLocationRequiresBothCoordinatesAndAcceptsZero() {
        assertTrue(draft.copy(lat = 0.0).validateFields().landmarkError.isNotEmpty())
        assertEquals("", draft.copy(lat = 0.0, lng = 0.0).validateFields().landmarkError)
    }

    @Test fun manualReportWorksWithoutGpsOrARegisteredBarangay() {
        val result = draft.copy(incident = IncidentChoice.Injured, people = PeopleChoice.Multiple,
            landmark = "Third floor stairwell").validateFields()
        assertTrue(listOf(result.incidentError, result.peopleError, result.landmarkError, result.barangayError)
            .all(String::isEmpty))
    }

    @Test fun invalidBarangayAndOverlongLandmarkAreFlagged() {
        val result = draft.copy(barangay = "Unlisted", landmark = "a".repeat(501)).validateFields()
        assertTrue(result.landmarkError.isNotEmpty())
        assertTrue(result.barangayError.isNotEmpty())
    }
}
