package com.easyflow.examples.leave;

import com.easyflow.examples.leave.LeaveTypes.EmployeeProfile;
import com.easyflow.examples.leave.LeaveTypes.LeaveCase;
import com.easyflow.examples.leave.LeaveTypes.PayrollTask;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.nio.file.Path;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LeaveSystemsTest {

    private static final EmployeeProfile ADA = new EmployeeProfile("emp-1", "UK", "FULL_TIME", 4, "mgr-1", "en-GB");
    private static final LeaveCase CASE = new LeaveCase("CASE-1", "emp-1", "UK",
            LocalDate.of(2027, 3, 1), LocalDate.of(2027, 6, 1), "UK-PL-001", "Draft");

    @Test
    void recordsSurviveARestartOnTheFileDatabase(@TempDir Path dir) {
        String url = "jdbc:h2:file:" + dir.resolve("leave").toAbsolutePath();
        LeaveSystems first = new LeaveSystems(new JdbcTemplate(LeaveFixtures.database(url)));
        first.withEmployee(ADA);
        PayrollTask task = first.createPayrollTask("key-1", CASE);
        first.sendNotification("emp-1", "email", "LEAVE_APPROVED", "Approved");

        LeaveSystems second = new LeaveSystems(new JdbcTemplate(LeaveFixtures.database(url)));
        assertEquals(ADA, second.getEmployee("emp-1"));
        assertEquals(task, second.payrollTasks().get(0));
        assertEquals(1, second.notifications().size());
        assertEquals(1, second.writeCount("createPayrollTask"));
    }

    @Test
    void writesAreIdempotentPerKeyAndCompensationsAreRecorded() {
        LeaveSystems s = LeaveFixtures.systems().withEmployee(ADA);
        PayrollTask first = s.createPayrollTask("key-1", CASE);
        assertEquals(first, s.createPayrollTask("key-1", CASE));
        assertEquals(1, s.payrollTasks().size());
        assertEquals(2, s.writeCount("createPayrollTask"), "both calls reached payroll");

        s.cancelPayrollTask("key-1");
        s.cancelPayrollTask("key-1");
        assertTrue(s.payrollTasks().isEmpty());
        assertEquals(1, s.writeCount("cancelPayrollTask"), "only a real cancellation counts");

        PayrollTask again = s.createPayrollTask("key-1", CASE);
        assertNotEquals(first.taskId(), again.taskId(), "a cancelled task is replaced, not revived");
        assertEquals(1, s.payrollTasks().size());

        s.updateHrisLeave("key-1", CASE);
        s.revertHrisLeave("key-1");
        assertTrue(s.hrisUpdates().isEmpty());
        assertEquals(1, s.writeCount("revertHrisLeave"));
    }

    @Test
    void writesNeedAnEmployeeThatExists() {
        LeaveSystems s = LeaveFixtures.systems();
        assertThrows(DataIntegrityViolationException.class, () -> s.createPayrollTask("key-1", CASE));
        assertThrows(DataIntegrityViolationException.class, () -> s.updateHrisLeave("key-1", CASE));
    }

    @Test
    void deletingEmployeesRemovesTheirWritesButKeepsPolicies() {
        LeaveSystems s = LeaveFixtures.systems().withEmployee(ADA);
        s.createPayrollTask("key-1", CASE);
        s.failHrisOnNextCall(true);
        s.clearFixtures();
        assertNull(s.getEmployee("emp-1"));
        assertTrue(s.payrollTasks().isEmpty());
        assertEquals(0, s.writeCount("createPayrollTask"));
        assertEquals(3, s.allPolicies().size());
        s.withEmployee(ADA);
        s.updateHrisLeave("key-2", CASE);
        assertEquals(1, s.hrisUpdates().size(), "clearing also switches the outage off");
    }

    @Test
    void searchFiltersByCountryAndEmploymentType() {
        LeaveSystems s = LeaveFixtures.systems();
        assertEquals("UK-PL-001", s.searchPolicies("UK", "FULL_TIME").get(0).id());
        assertTrue(s.searchPolicies("UK", "PART_TIME").isEmpty());
        assertEquals(1, s.searchPolicies("DE", null).size());
    }
}
