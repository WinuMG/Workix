package com.workix.notification;

import com.workix.TestcontainersConfiguration;
import com.workix.identity.IdentityTestSupport;
import com.workix.identity.IdentityTestSupport.TestUsers;
import com.workix.identity.internal.domain.UserAccount;
import com.workix.organization.OrganizationTestSupport;
import com.workix.organization.internal.domain.OrganizationSettings;
import com.workix.organization.internal.domain.OrganizationSettingsRepository;
import com.workix.organization.internal.domain.SettingsValues;
import com.workix.shared.tenant.TenantContext;
import com.workix.testsupport.MutableClock;
import com.jayway.jsonpath.JsonPath;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static com.workix.organization.OrganizationTestSupport.id;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Emails from the action to the mail server (US-11.2) and the daily digest of overdue maintenance (US-11.3), with
 * every module running. Only the mail server is replaced: it keeps what it gets, or refuses it.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, IdentityTestSupport.Configuration.class, EmailsIT.MailServer.class})
class EmailsIT {

    /** Monday 2 November 2026, 06:00 in Colombo: before the digest. */
    static final Instant MORNING = Instant.parse("2026-11-02T00:30:00Z");

    @TestConfiguration(proxyBeanMethods = false)
    static class MailServer {

        @Bean
        @Primary
        FakeMailServer fakeMailServer() {
            return new FakeMailServer();
        }
    }

    static class FakeMailServer extends JavaMailSenderImpl {

        final List<MimeMessage> received = new CopyOnWriteArrayList<>();
        final Set<String> refused = new HashSet<>();

        @Override
        protected void doSend(MimeMessage[] messages, Object[] originals) {
            for (MimeMessage message : messages) {
                if (refused.contains(to(message))) {
                    throw new MailSendException("Mailbox unavailable");
                }
                received.add(message);
            }
        }

        List<MimeMessage> to(UserAccount user) {
            return received.stream().filter(message -> to(message).equals(user.getEmail())).toList();
        }

        static String to(MimeMessage message) {
            try {
                return message.getRecipients(Message.RecipientType.TO)[0].toString();
            } catch (MessagingException e) {
                throw new IllegalStateException(e);
            }
        }
    }

    @Autowired
    MockMvc mvc;

    @Autowired
    MutableClock clock;

    @Autowired
    TestUsers testUsers;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    OrganizationSettingsRepository settings;

    @Autowired
    ApplicationContext context;

    @Autowired
    FakeMailServer mail;

    @Autowired
    MeterRegistry metrics;

    UUID organization;
    UserAccount managerAccount;
    UserAccount technicianAccount;
    String manager;
    String technician;
    String press;

    @BeforeEach
    void setUp() throws Exception {
        clock.set(MORNING);
        mail.received.clear();
        mail.refused.clear();
        organization = UUID.randomUUID();
        jdbc.update("""
                insert into organization (id, created_at, updated_at, organization_id, name)
                values (gen_random_uuid(), now(), now(), ?, 'Factory')""", organization);
        TenantContext.runAs(organization, () -> settings.saveAndFlush(
                new OrganizationSettings(SettingsValues.defaults("Asia/Colombo", "LKR"))));
        managerAccount = testUsers.create(organization, "MAINTENANCE_MANAGER");
        technicianAccount = testUsers.create(organization, "MAINTENANCE_TECHNICIAN");
        manager = logIn(managerAccount);
        technician = logIn(technicianAccount);
        press = id(call(manager, post("/api/v1/equipment"), """
                {"assetCode":"PRS-01","name":"Main press","criticality":"HIGH"}""").andExpect(status().isCreated()));
    }

    String logIn(UserAccount user) throws Exception {
        String response = IdentityTestSupport.login(mvc, user.getEmail(), IdentityTestSupport.PASSWORD)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.accessToken");
    }

    ResultActions call(String token, MockHttpServletRequestBuilder request, String body) throws Exception {
        return OrganizationTestSupport.as(mvc, token, request, body);
    }

    String assignedOrder() throws Exception {
        String order = id(call(manager, post("/api/v1/work-orders"), """
                {"equipmentId":"%s","type":"CORRECTIVE","title":"Stop the leak","priority":"MEDIUM",\
                "assignment":{"leadTechnicianId":"%s","helperIds":[]}}""".formatted(press, technicianAccount.getId()))
                .andExpect(status().isCreated()));
        await().atMost(Duration.ofSeconds(15)).until(() -> emails(technicianAccount).size() == 1);
        return order;
    }

    void preventiveOrder(String title, String dueDate) throws Exception {
        call(manager, post("/api/v1/work-orders"), """
                {"equipmentId":"%s","type":"PREVENTIVE","title":"%s","priority":"MEDIUM","dueDate":"%s"}"""
                .formatted(press, title, dueDate)).andExpect(status().isCreated());
    }

    List<Map<String, Object>> emails(UserAccount user) {
        return jdbc.queryForList("select * from notification_email where recipient_id = ? order by created_at",
                user.getId());
    }

    /** The jobs without their locks: ShedLock would skip a second run within seconds. */
    void run(String job, String method) {
        ReflectionTestUtils.invokeMethod(AopTestUtils.<Object>getTargetObject(context.getBean(job)), method);
    }

    double countedEmails(String outcome) {
        return metrics.counter("workix.emails", "outcome", outcome).count();
    }

    void deliver() {
        run("emailDeliveryJob", "sendWaitingEmails");
    }

    void digest() {
        run("overdueDigestJob", "sendDigests");
        deliver();
    }

    static String source(MimeMessage message) throws MessagingException, IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        message.writeTo(out);
        return out.toString(StandardCharsets.UTF_8);
    }

    @Test
    void anAssignmentIsEmailedOnce() throws Exception {
        String order = assignedOrder();
        assertThat(mail.to(technicianAccount)).as("nothing is sent while somebody waits").isEmpty();
        deliver();
        deliver();

        assertThat(mail.to(technicianAccount)).hasSize(1);
        MimeMessage message = mail.to(technicianAccount).getFirst();
        Map<String, Object> stored = emails(technicianAccount).getFirst();
        assertThat(message.getSubject()).isEqualTo("WO-000001 was assigned to you");
        assertThat(message.getFrom()[0]).hasToString("workix@example.com");
        assertThat(message.getHeader("Message-ID")).containsExactly("<" + stored.get("id") + "@workix.example.com>");
        assertThat(message.getHeader("Auto-Submitted")).containsExactly("auto-generated");
        assertThat(source(message)).contains("multipart/alternative", "text/plain", "text/html");
        assertThat((String) stored.get("text_body"))
                .contains("PRS-01 Main press, Medium priority. You are the lead technician.",
                        "https://workix.example.com/work-orders/" + order);
        assertThat(stored).containsEntry("status", "SENT").containsEntry("attempts", 1)
                .containsEntry("next_attempt_at", null);
    }

    /** Sub-task 11.2.1: five retries after longer and longer waits, then failed; other emails are not held up. */
    @Test
    void aRefusedEmailIsRetriedFiveTimesAndThenGivenUp() throws Exception {
        double retriedBefore = countedEmails("retried");
        double failedBefore = countedEmails("failed");
        mail.refused.add(technicianAccount.getEmail());
        assignedOrder();
        deliver();
        assertThat(emails(technicianAccount).getFirst()).containsEntry("status", "PENDING")
                .containsEntry("attempts", 1).containsEntry("last_error", "Mailbox unavailable");
        deliver();
        assertThat(emails(technicianAccount).getFirst()).as("not before the wait is over")
                .containsEntry("attempts", 1);

        int attempts = 1;
        for (Duration wait : List.of(Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(15),
                Duration.ofHours(1), Duration.ofHours(4))) {
            assertThat(emails(technicianAccount).getFirst()).containsEntry("status", "PENDING");
            clock.advance(wait.minusSeconds(1));
            deliver();
            assertThat(emails(technicianAccount).getFirst()).containsEntry("attempts", attempts);
            clock.advance(Duration.ofSeconds(1));
            deliver();
            assertThat(emails(technicianAccount).getFirst()).containsEntry("attempts", ++attempts);
        }
        assertThat(emails(technicianAccount).getFirst()).containsEntry("status", "FAILED")
                .containsEntry("attempts", 6).containsEntry("next_attempt_at", null);
        assertThat(countedEmails("retried") - retriedBefore).isEqualTo(5);
        assertThat(countedEmails("failed") - failedBefore).isEqualTo(1);

        mail.refused.clear();
        clock.advance(Duration.ofDays(1));
        deliver();
        assertThat(mail.to(technicianAccount)).as("given up").isEmpty();
    }

    @Test
    void oneRefusedAddressDoesNotHoldUpTheOthers() throws Exception {
        UserAccount colleague = testUsers.create(organization, "MAINTENANCE_MANAGER");
        mail.refused.add(managerAccount.getEmail());
        call(technician, post("/api/v1/failures"), """
                {"equipmentId":"%s","failedAt":"2026-11-02T00:15:00Z","symptoms":"Hydraulic leak",\
                "equipmentStopped":true,"category":"HYDRAULIC","severity":2,"productionImpact":2,"safetyRisk":1}"""
                .formatted(press)).andExpect(status().isCreated());
        await().atMost(Duration.ofSeconds(15)).until(() -> emails(managerAccount).size() == 1);
        deliver();
        assertThat(mail.to(colleague)).hasSize(1);
        assertThat(mail.to(colleague).getFirst().getSubject()).isEqualTo("Breakdown on PRS-01 Main press");
        assertThat(emails(managerAccount).getFirst()).containsEntry("status", "PENDING");
    }

    @Test
    void someoneWhoWasDeactivatedMeanwhileGetsNothing() throws Exception {
        assignedOrder();
        jdbc.update("update app_user set enabled = false where id = ?", technicianAccount.getId());
        deliver();
        assertThat(mail.to(technicianAccount)).isEmpty();
        assertThat(emails(technicianAccount).getFirst()).containsEntry("status", "SKIPPED");
    }

    /** Sub-task 11.2.3. In the app Critical items cannot be turned off, by email they can. */
    @Test
    void everyTypeCanBeTurnedOffForEmail() throws Exception {
        String preferences = "/api/v1/notifications/preferences";
        call(technician, get(preferences), null).andExpect(status().isOk())
                .andExpect(jsonPath("$.preferences[*].type")
                        .value(contains("WORK_ORDER_ASSIGNED", "CRITICAL_WORK_ORDER", "INVESTIGATION_ASSIGNED")))
                .andExpect(jsonPath("$.preferences[*].email").value(contains(true, true, true)));
        call(technician, put(preferences), """
                {"preferences":[{"type":"WORK_ORDER_ASSIGNED","inApp":false,"email":true},
                                {"type":"CRITICAL_WORK_ORDER","inApp":true,"email":false}]}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.preferences[*].email").value(contains(true, false, true)));
        call(technician, put(preferences), """
                {"preferences":[{"type":"CRITICAL_WORK_ORDER","inApp":true}]}""")
                .andExpect(jsonPath("$.preferences[*].email").value(contains(true, false, true)));

        call(manager, post("/api/v1/work-orders"), """
                {"equipmentId":"%s","type":"CORRECTIVE","title":"Stop the leak","priority":"CRITICAL",\
                "assignment":{"leadTechnicianId":"%s","helperIds":[]}}""".formatted(press, technicianAccount.getId()))
                .andExpect(status().isCreated());
        await().atMost(Duration.ofSeconds(15)).until(() -> emails(technicianAccount).size() == 1
                && emails(managerAccount).size() == 1);
        assertThat(emails(technicianAccount).getFirst()).containsEntry("type", "WORK_ORDER_ASSIGNED");
        assertThat(emails(managerAccount).getFirst()).containsEntry("type", "CRITICAL_WORK_ORDER");
    }

    /** Sub-task 11.3.1. */
    @Test
    void theDigestComesOnceADayWithAllOverdueMaintenance() throws Exception {
        preventiveOrder("Change the oil", "2026-10-30");
        preventiveOrder("Grease the bearings", "2026-11-01");
        preventiveOrder("Check the guards", "2026-11-02");
        digest();
        assertThat(mail.to(managerAccount)).as("06:00 in Colombo").isEmpty();

        clock.advance(Duration.ofHours(1));
        digest();
        clock.advance(Duration.ofHours(1));
        digest();
        assertThat(mail.to(managerAccount)).as("from 07:00 on, once").hasSize(1);
        assertThat(mail.to(technicianAccount)).isEmpty();
        assertThat(mail.to(managerAccount).getFirst().getSubject()).isEqualTo("2 maintenance orders are overdue");
        assertThat((String) emails(managerAccount).getFirst().get("text_body"))
                .containsSubsequence("- WO-000001 Change the oil",
                        "PRS-01 Main press. Due on 30 Oct 2026, 3 days ago. Nobody is assigned.",
                        "- WO-000002 Grease the bearings", "Due on 1 Nov 2026, yesterday.")
                .doesNotContain("Check the guards");

        // In the app every order has its own notification; that one is not emailed as well.
        run("overdueMaintenanceJob", "notifyOverdueMaintenance");
        deliver();
        assertThat(jdbc.queryForObject("select count(*) from notification where recipient_id = ?", Integer.class,
                managerAccount.getId())).isEqualTo(2);
        assertThat(mail.to(managerAccount)).hasSize(1);

        clock.advance(Duration.ofDays(1));
        digest();
        assertThat(mail.to(managerAccount)).as("the next day again").hasSize(2);
        assertThat(mail.to(managerAccount).getLast().getSubject()).isEqualTo("3 maintenance orders are overdue");
    }

    @Test
    void withoutOverdueMaintenanceOrWithTheTypeTurnedOffThereIsNoDigest() throws Exception {
        clock.advance(Duration.ofHours(2));
        digest();
        assertThat(emails(managerAccount)).isEmpty();

        manager = logIn(managerAccount);
        preventiveOrder("Change the oil", "2026-10-30");
        call(manager, put("/api/v1/notifications/preferences"), """
                {"preferences":[{"type":"MAINTENANCE_OVERDUE","inApp":true,"email":false}]}""")
                .andExpect(status().isOk());
        digest();
        assertThat(emails(managerAccount)).isEmpty();
    }

    @Test
    void finishedEmailsAreDeletedAfterAMonthButNotWaitingOnes() throws Exception {
        assignedOrder();
        clock.advance(Duration.ofDays(31));
        run("emailDeliveryJob", "deleteOldEmails");
        assertThat(emails(technicianAccount)).as("still waiting").hasSize(1);
        deliver();
        run("emailDeliveryJob", "deleteOldEmails");
        assertThat(emails(technicianAccount)).isEmpty();
    }
}
