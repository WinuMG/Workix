package com.workix.organization;

import com.jayway.jsonpath.DocumentContext;
import com.jayway.jsonpath.JsonPath;
import com.workix.TestcontainersConfiguration;
import com.workix.identity.IdentityTestSupport;
import com.workix.identity.IdentityTestSupport.TestUsers;
import com.workix.identity.internal.domain.UserAccount;
import com.workix.organization.OrganizationTestSupport.Registered;
import com.workix.testsupport.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;

import static com.workix.identity.IdentityTestSupport.PASSWORD;
import static com.workix.identity.IdentityTestSupport.T0;
import static com.workix.organization.OrganizationTestSupport.as;
import static com.workix.organization.OrganizationTestSupport.registerAndLogIn;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Organization settings and factory details (US-03.2, sub-task 03.2.1): every value is validated, the priority
 * weights must add up to exactly 1.00, stale edits are rejected, and changes are announced for the audit trail and
 * the priority engine.
 */
@SpringBootTest
@AutoConfigureMockMvc
@RecordApplicationEvents
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
class OrganizationSettingsIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    MutableClock clock;

    @Autowired
    TestUsers testUsers;

    @Autowired
    ApplicationEvents events;

    Registered organization;

    @BeforeEach
    void setUp() throws Exception {
        clock.set(T0);
        organization = registerAndLogIn(mvc);
    }

    @Test
    void savesEveryValueAndAnnouncesWhatChanged() throws Exception {
        DocumentContext request = currentSettingsAsRequest();
        request.set("$.settings.timeZone", "Europe/Berlin");
        request.set("$.settings.priorityWeights.safety", 0.30);
        request.set("$.settings.priorityWeights.urgency", 0.05);
        request.set("$.settings.workingHours.sunday", 0);
        request.set("$.settings.recommendations.monthlyDowntimeCostThreshold", 250000.50);
        request.set("$.settings.meterBasedOperatingTime", true);

        as(mvc, organization.token(), put("/api/v1/settings"), request.jsonString())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.settings.timeZone").value("Europe/Berlin"))
                .andExpect(jsonPath("$.settings.priorityWeights.safety").value(0.30))
                .andExpect(jsonPath("$.settings.workingHours.sunday").value(0))
                .andExpect(jsonPath("$.settings.recommendations.monthlyDowntimeCostThreshold").value(250000.50))
                .andExpect(jsonPath("$.settings.meterBasedOperatingTime").value(true))
                .andExpect(jsonPath("$.version").value(1));

        OrganizationSettingsChanged event = events.stream(OrganizationSettingsChanged.class)
                .filter(e -> e.organizationId().equals(organization.organizationId()))
                .findFirst().orElseThrow();
        assertThat(event.changedBy()).isEqualTo(organization.administratorId());
        assertThat(event.newValues()).containsExactlyInAnyOrderEntriesOf(Map.of(
                "timeZone", "Europe/Berlin",
                "priorityWeights.safety", "0.3",
                "priorityWeights.urgency", "0.05",
                "workingHours.sunday", "0",
                "recommendations.monthlyDowntimeCostThreshold", "250000.5",
                "meterBasedOperatingTime", "true"));
        assertThat(event.previousValues()).containsEntry("timeZone", "Asia/Colombo")
                .containsEntry("priorityWeights.safety", "0.25")
                .containsEntry("recommendations.monthlyDowntimeCostThreshold", "");
    }

    @Test
    void priorityWeightsMustAddUpToExactlyOne() throws Exception {
        DocumentContext request = currentSettingsAsRequest();
        request.set("$.settings.priorityWeights.safety", 0.30);

        as(mvc, organization.token(), put("/api/v1/settings"), request.jsonString())
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("PRIORITY_WEIGHTS_MUST_TOTAL_ONE"));
        as(mvc, organization.token(), get("/api/v1/settings"), null)
                .andExpect(jsonPath("$.settings.priorityWeights.safety").value(0.25))
                .andExpect(jsonPath("$.version").value(0));
        assertThat(events.stream(OrganizationSettingsChanged.class)).isEmpty();
    }

    @Test
    void rejectsValuesOutsideTheAllowedRanges() throws Exception {
        DocumentContext request = currentSettingsAsRequest();
        request.set("$.settings.repeatFailureThreshold", 11);
        request.set("$.settings.repeatFailureWindowDays", 6);
        request.set("$.settings.workingHours.monday", 25);
        request.set("$.settings.defaultDowntimeCostPerHour", -1);
        request.set("$.settings.currency", "EURO");
        request.set("$.settings.timeZone", "Nowhere/Special");

        as(mvc, organization.token(), put("/api/v1/settings"), request.jsonString())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[*].field", hasItem("settings.repeatFailureThreshold")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("settings.repeatFailureWindowDays")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("settings.workingHours.monday")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("settings.defaultDowntimeCostPerHour")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("settings.currency")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("settings.timeZone")));
    }

    @Test
    void theWorkingCalendarNeedsAtLeastOneWorkingHour() throws Exception {
        DocumentContext request = currentSettingsAsRequest();
        for (String day : new String[] {"monday", "tuesday", "wednesday", "thursday", "friday", "saturday",
                "sunday"}) {
            request.set("$.settings.workingHours." + day, 0);
        }

        as(mvc, organization.token(), put("/api/v1/settings"), request.jsonString())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", hasItem("settings.workingHours.anyWorkingTime")));
    }

    @Test
    void editsBasedOnAnOldVersionAreRejected() throws Exception {
        String request = currentSettingsAsRequest().jsonString();
        as(mvc, organization.token(), put("/api/v1/settings"), request.replace("Asia/Colombo", "UTC"))
                .andExpect(status().isOk());

        as(mvc, organization.token(), put("/api/v1/settings"), request.replace("Asia/Colombo", "Europe/Paris"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_VERSION"));
    }

    @Test
    void everyoneCanReadTheSettingsButOnlyAdministratorsChangeThem() throws Exception {
        UserAccount technician = testUsers.create(organization.organizationId(), "MAINTENANCE_TECHNICIAN");
        String token = JsonPath.read(IdentityTestSupport.login(mvc, technician.getEmail(), PASSWORD)
                .andReturn().getResponse().getContentAsString(), "$.accessToken");

        as(mvc, token, get("/api/v1/settings"), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.settings.currency").value("LKR"));
        as(mvc, token, get("/api/v1/organization"), null).andExpect(status().isOk());
        as(mvc, token, put("/api/v1/settings"), currentSettingsAsRequest().jsonString())
                .andExpect(status().isForbidden());
        as(mvc, token, put("/api/v1/organization"), "{\"details\":{\"name\":\"Mine now\"},\"version\":0}")
                .andExpect(status().isForbidden());
    }

    @Test
    void changesTheFactoryDetails() throws Exception {
        as(mvc, organization.token(), put("/api/v1/organization"), """
                {"details":{"name":"  Lanka Textiles (Pvt) Ltd ","address":"","city":"Kandy",\
                "contactEmail":"ops@example.com"},"version":0}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.details.name").value("Lanka Textiles (Pvt) Ltd"))
                .andExpect(jsonPath("$.details.address").doesNotExist())
                .andExpect(jsonPath("$.details.city").value("Kandy"))
                .andExpect(jsonPath("$.version").value(1));

        as(mvc, organization.token(), put("/api/v1/organization"), """
                {"details":{"name":"","contactEmail":"not-an-email"},"version":1}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[*].field", hasItem("details.name")))
                .andExpect(jsonPath("$.errors[*].field", hasItem("details.contactEmail")));
    }

    /** The current settings, wrapped as an update request with the current version. */
    private DocumentContext currentSettingsAsRequest() throws Exception {
        String current = as(mvc, organization.token(), get("/api/v1/settings"), null)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        DocumentContext request = JsonPath.parse(current);
        request.delete("$.updatedAt");
        return request;
    }
}
