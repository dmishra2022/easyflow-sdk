package com.easyflow.examples.leave;

import com.easyflow.examples.leave.LeaveTypes.PolicyEntry;
import com.easyflow.examples.leave.api.LeaveSeedData;
import org.h2.jdbcx.JdbcDataSource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import javax.sql.DataSource;
import java.util.UUID;

/** {@link LeaveSystems} on H2 with the production schema, for tests that run without Spring. */
public final class LeaveFixtures {

    private LeaveFixtures() {}

    /** A new in-memory database with the schema and the three governed policies. */
    public static LeaveSystems systems() {
        LeaveSystems systems = new LeaveSystems(new JdbcTemplate(
                database("jdbc:h2:mem:leave-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1")));
        for (PolicyEntry p : LeaveSeedData.POLICIES) systems.addPolicy(p);
        return systems;
    }

    /** A data source at {@code url} (H2, PostgreSQL mode) with {@code leave-schema.sql} applied. */
    public static DataSource database(String url) {
        JdbcDataSource ds = new JdbcDataSource();
        ds.setURL(url + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH");
        ds.setUser("sa");
        new ResourceDatabasePopulator(new ClassPathResource("leave-schema.sql")).execute(ds);
        return ds;
    }
}
