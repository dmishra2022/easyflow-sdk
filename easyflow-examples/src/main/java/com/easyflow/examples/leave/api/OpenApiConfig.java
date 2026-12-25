package com.easyflow.examples.leave.api;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.info.License;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * springdoc-openapi configuration — populates the "info" block visible
 * at the top of {@code /swagger-ui.html} and in the generated OpenAPI
 * spec at {@code /v3/api-docs}.
 *
 * <p>Everything else is picked up by component scan: the
 * {@link LeaveController} and {@link EvalController} are both
 * {@code @RestController}s and are discovered automatically, so the UI
 * groups them under their {@code @Tag} annotations.</p>
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI leaveApiOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("EasyFlow — Parental Leave Agent API")
                        .version("0.1.0")
                        .description("""
                                Reference deployment of the ServiceNow HRSD parental-leave agent built
                                on EasyFlow. Demonstrates:
                                
                                * Reasoning phase: AgentNode + ToolExecutorNode with 4 governed tools
                                  (profile, policy, eligibility, draft case).
                                * Determinism boundary: eligibility is deterministic Java;
                                  payroll + HRIS writes are plain nodes behind an ApprovalGateNode.
                                * Idempotency + saga compensations for the write phase.
                                * PII guardrails, autonomy policy, taint tracking on untrusted content.
                                * Full audit trail accessible via /api/leave/requests/{flowId}/audit.
                                
                                The agent runs on OpenAI or Anthropic (set OPENAI_API_KEY or ANTHROPIC_API_KEY).
                                Records live in JDBC tables: an H2 file by default, Postgres via LEAVE_DB_URL.
                                """)
                        .contact(new Contact()
                                .name("EasyFlow")
                                .url("https://github.com/dmishra2022/easyflow-sdk"))
                        .license(new License()
                                .name("Apache-2.0")
                                .url("https://www.apache.org/licenses/LICENSE-2.0")));
    }
}
