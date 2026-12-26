package com.workix.equipment;

import com.jayway.jsonpath.JsonPath;
import com.workix.TestcontainersConfiguration;
import com.workix.identity.IdentityTestSupport;
import com.workix.identity.IdentityTestSupport.TestUsers;
import com.workix.identity.internal.domain.UserAccount;
import com.workix.organization.OrganizationTestSupport;
import com.workix.testsupport.MutableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static com.workix.identity.IdentityTestSupport.T0;
import static com.workix.organization.OrganizationTestSupport.id;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Hour-meter readings over HTTP (US-04.3): recorded by the three roles that may, refused when lower than the previous
 * one unless the meter was replaced, listed newest first, and copied to the equipment. {@code T0} is
 * 2026-11-02 at 08:00 UTC.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class})
class MeterReadingIT {

    @Autowired
    MockMvc mvc;

    @Autowired
    MutableClock clock;

    @Autowired
    TestUsers testUsers;

    @Autowired
    JdbcTemplate jdbc;

    UUID organization;
    UserAccount technicianAccount;
    String manager;
    String technician;
    String press;
    String readings;

    @BeforeEach
    void setUp() throws Exception {
        clock.set(T0.minusSeconds(86_400));
        organization = UUID.randomUUID();
        UserAccount managerAccount = testUsers.create(organization, "MAINTENANCE_MANAGER");
        technicianAccount = testUsers.create(organization, "MAINTENANCE_TECHNICIAN");
        manager = logIn(managerAccount);
        press = equipment("\"initialMeterReading\":1000");
        readings = "/api/v1/equipment/" + press + "/meter-readings";
        clock.set(T0);
        manager = logIn(managerAccount);
        technician = logIn(technicianAccount);
    }

    String logIn(UserAccount user) throws Exception {
        return JsonPath.read(IdentityTestSupport.login(mvc, user.getEmail(), IdentityTestSupport.PASSWORD)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.accessToken");
    }

    ResultActions call(String token, MockHttpServletRequestBuilder request, String body) throws Exception {
        return OrganizationTestSupport.as(mvc, token, request, body);
    }

    String equipment(String extra) throws Exception {
        return id(call(manager, post("/api/v1/equipment"), """
                {"assetCode":"PRS-%s","name":"Main press","criticality":"HIGH"%s}"""
                .formatted(UUID.randomUUID().toString().substring(0, 8), extra.isEmpty() ? "" : "," + extra))
                .andExpect(status().isCreated()));
    }

    ResultActions record(String body) throws Exception {
        return call(technician, post(readings), body);
    }

    void refused(String body, String code) throws Exception {
        record(body).andExpect(status().isUnprocessableContent()).andExpect(jsonPath("$.code").value(code));
    }

    @Test
    void aReadingIsStampedKeptAndBecomesTheCurrentOne() throws Exception {
        record("{\"reading\":1016.5,\"note\":\" End of shift \"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.readAt").value(T0.toString()))
                .andExpect(jsonPath("$.reading").value(1016.5))
                .andExpect(jsonPath("$.meterReplaced").value(false))
                .andExpect(jsonPath("$.note").value("End of shift"))
                .andExpect(jsonPath("$.recordedBy.id").value(technicianAccount.getId().toString()));

        call(technician, get("/api/v1/equipment/" + press), null)
                .andExpect(jsonPath("$.currentMeterReading").value(1016.5));
        // Newest first; the reading given at registration is the first one.
        call(technician, get(readings), null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[*].reading", contains(1016.5, 1000.0)))
                .andExpect(jsonPath("$.content[1].note").value("Reading when the equipment was registered"));
        assertThat(jdbc.queryForObject("""
                select changes::text from audit_log
                where organization_id = ? and entity_id = ?::uuid and action = 'METER_READING_RECORDED'""",
                String.class, organization, press)).contains("1000.0").contains("1016.5");
    }

    @Test
    void aReadingLowerThanThePreviousOneNeedsAReplacedMeter() throws Exception {
        refused("{\"reading\":999.9}", "METER_READING_TOO_LOW");
        call(technician, get("/api/v1/equipment/" + press), null)
                .andExpect(jsonPath("$.currentMeterReading").value(1000.0));

        record("{\"reading\":3,\"meterReplaced\":true}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.meterReplaced").value(true))
                .andExpect(jsonPath("$.runningHours").value(1000.0));
        clock.set(T0.plusSeconds(600));
        record("{\"reading\":4}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.runningHours").value(1001.0));
        call(technician, get("/api/v1/equipment/" + press), null)
                .andExpect(jsonPath("$.currentMeterReading").value(4.0));
    }

    @Test
    void readingsAreEnteredInOrderAndNotForTheFuture() throws Exception {
        // Read this morning, typed in now.
        record("{\"reading\":1010,\"readAt\":\"2026-11-02T05:00:00Z\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.readAt").value("2026-11-02T05:00:00Z"));

        refused("{\"reading\":1011,\"readAt\":\"2026-11-02T05:00:00Z\"}", "METER_READING_NOT_AFTER_PREVIOUS");
        refused("{\"reading\":1005,\"readAt\":\"2026-11-02T01:00:00Z\"}", "METER_READING_NOT_AFTER_PREVIOUS");
        refused("{\"reading\":1020,\"readAt\":\"2026-11-02T08:00:01Z\"}", "METER_READ_IN_FUTURE");
    }

    @Test
    void theInputIsChecked() throws Exception {
        for (String body : new String[] {"{}", "{\"reading\":-1}", "{\"reading\":1000.55}",
                "{\"reading\":123456789012}"}) {
            record(body).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[*].field", contains("reading")));
        }
    }

    @Test
    void onlyPeopleWhoReadMetersMayRecordOneAndNotForRetiredEquipment() throws Exception {
        String supervisor = logIn(testUsers.create(organization, "PRODUCTION_SUPERVISOR"));
        String storekeeper = logIn(testUsers.create(organization, "INVENTORY_MANAGER"));

        call(storekeeper, post(readings), "{\"reading\":1001}").andExpect(status().isForbidden());
        call(supervisor, post(readings), "{\"reading\":1001}").andExpect(status().isCreated());

        call(manager, get("/api/v1/equipment/" + press), null).andDo(result -> call(manager,
                post("/api/v1/equipment/" + press + "/retire"), "{\"reason\":\"Scrapped\",\"version\":%s}".formatted(
                        JsonPath.read(result.getResponse().getContentAsString(), "$.version").toString()))
                .andExpect(status().isOk()));
        refused("{\"reading\":1002}", "EQUIPMENT_RETIRED");
        call(technician, get(readings), null).andExpect(jsonPath("$.content", hasSize(2)));
        call(technician, get("/api/v1/equipment/" + UUID.randomUUID() + "/meter-readings"), null)
                .andExpect(status().isNotFound());
    }

    @Test
    void equipmentWithoutAMeterReadingGetsItsFirstOne() throws Exception {
        String pump = "/api/v1/equipment/" + equipment("") + "/meter-readings";

        call(manager, get(pump), null).andExpect(jsonPath("$.content", hasSize(0)));
        call(manager, post(pump), "{\"reading\":12.5}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.runningHours").value(12.5));
    }

    @Test
    void theDatabaseKeepsOneReadingPerMoment() {
        assertThatThrownBy(() -> jdbc.update("""
                insert into meter_reading (id, created_at, organization_id, equipment_id, read_at, reading,
                    running_hours)
                select gen_random_uuid(), now(), organization_id, equipment_id, read_at, 5, 5 from meter_reading
                where equipment_id = ?::uuid""", press))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("uk_meter_reading_organization_equipment_read_at");
    }

    // --- Schedules by operating hours (US-08.3) ---------------------------------------------------------------------

    static String hoursSchedule(String equipmentId, String extra) {
        return """
                {"equipmentId":"%s","title":"Change the oil","intervalValue":500,"intervalUnit":"HOURS"%s}"""
                .formatted(equipmentId, extra);
    }

    @Test
    void aScheduleByOperatingHoursIsDueAtAReadingAndProjectsTheDay() throws Exception {
        // 10 hours in the last day, with one reading the day before.
        record("{\"reading\":1010}").andExpect(status().isCreated());

        String created = call(manager, post("/api/v1/maintenance-schedules"), hoursSchedule(press, ""))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.intervalUnit").value("HOURS"))
                .andExpect(jsonPath("$.dueBasis").value("FLOATING"))
                .andExpect(jsonPath("$.currentReading").value(1010.0))
                .andExpect(jsonPath("$.nextDueReading").value(1510.0))
                .andExpect(jsonPath("$.remainingHours").value(500.0))
                // 500 hours at 10 a day.
                .andExpect(jsonPath("$.nextDueDate").value("2026-12-22"))
                .andExpect(jsonPath("$.workOrderDate").value("2026-12-15"))
                .andReturn().getResponse().getContentAsString();
        String schedule = "/api/v1/maintenance-schedules/" + JsonPath.read(created, "$.id");

        // The manager knows the last oil change was earlier.
        call(manager, put(schedule), """
                {"title":"Change the oil","intervalValue":500,"intervalUnit":"HOURS","nextDueReading":1060,\
                "version":%s}""".formatted(JsonPath.read(created, "$.version").toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.remainingHours").value(50.0))
                .andExpect(jsonPath("$.nextDueDate").value("2026-11-07"));
        call(manager, get("/api/v1/maintenance-schedules/due").queryParam("days", "7"), null)
                .andExpect(jsonPath("$.content[*].nextDueReading", contains(1060.0)));
    }

    @Test
    void schedulesByOperatingHoursAreChecked() throws Exception {
        String path = "/api/v1/maintenance-schedules";
        call(manager, post(path), hoursSchedule(equipment(""), ""))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("EQUIPMENT_HAS_NO_METER"))
                .andExpect(jsonPath("$.detail").value(containsString("no meter reading")));
        call(manager, post(path), hoursSchedule(press, ",\"dueBasis\":\"FIXED\""))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("HOURS_CANNOT_BE_FIXED"));
        call(manager, post(path), hoursSchedule(press, "").replace("HOURS", "DAYS"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("DUE_DATE_REQUIRED"));
        call(manager, post(path), hoursSchedule(press, ",\"nextDueDate\":\"2026-12-01\"").replace("HOURS", "DAYS")
                .replace("500", "1000"))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("INTERVAL_TOO_LONG"));
    }
}
