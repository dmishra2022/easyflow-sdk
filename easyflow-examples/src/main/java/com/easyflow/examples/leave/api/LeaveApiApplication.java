package com.easyflow.examples.leave.api;

import com.easyflow.examples.leave.LeaveSystems;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Spring Boot app exposing the parental-leave flow over REST.
 *
 * <h2>Run</h2>
 *
 * <p>The agent runs on a real model, so set {@code OPENAI_API_KEY} or
 * {@code ANTHROPIC_API_KEY} first. Data lives in {@code ./data/leave} (H2);
 * point {@code LEAVE_DB_URL}, {@code LEAVE_DB_USER} and
 * {@code LEAVE_DB_PASSWORD} at Postgres to use that instead.</p>
 *
 * <pre>
 *   mvn install -DskipTests
 *   mvn -pl easyflow-examples spring-boot:run
 * </pre>
 *
 * <p>The server listens on {@code http://localhost:18090}; override with
 * {@code PORT}.</p>
 *
 * <h2>Try it out</h2>
 *
 * <pre>
 *   # 1. Add a policy and an employee
 *   curl -s -X POST localhost:18090/api/leave/admin/policies -H 'Content-Type: application/json' \
 *        -d '{"id":"UK-PL-001","country":"UK","employmentType":"FULL_TIME","entitlementWeeks":52,
 *             "bodyText":"UK statutory maternity leave: 52 weeks (26 ordinary + 26 additional)."}'
 *   curl -s -X POST localhost:18090/api/leave/employees -H 'Content-Type: application/json' \
 *        -d '{"employeeId":"emp-uk-001","country":"UK","employmentType":"FULL_TIME","tenureYears":4}'
 *
 *   # 2. Start a request; the agent drafts a case and stops at the approval gate
 *   FLOW=$(curl -s -X POST localhost:18090/api/leave/requests -H 'Content-Type: application/json' \
 *            -H 'X-Actor-Id: emp-uk-001' \
 *            -d '{"employeeId":"emp-uk-001","message":"I am due in four months.","expectedChildDate":"2027-04-01"}' \
 *          | jq -r .flowId)
 *   curl -s localhost:18090/api/leave/requests/$FLOW | jq
 *
 *   # 3. An HR specialist approves, then inspect the audit trail and the writes
 *   curl -s -X POST localhost:18090/api/leave/requests/$FLOW/approve -H 'Content-Type: application/json' \
 *        -d '{"approver":"hr-specialist-1"}'
 *   curl -s localhost:18090/api/leave/requests/$FLOW/audit | jq
 *   curl -s localhost:18090/api/leave/systems | jq
 * </pre>
 */
@SpringBootApplication
public class LeaveApiApplication {

    public static void main(String[] args) {
        SpringApplication.run(LeaveApiApplication.class, args);
    }

    @Bean
    public LeaveSystems leaveSystems(JdbcTemplate jdbc) {
        return new LeaveSystems(jdbc);
    }
}
