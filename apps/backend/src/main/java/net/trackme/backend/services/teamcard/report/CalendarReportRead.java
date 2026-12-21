package net.trackme.backend.services.teamcard.report;

import java.sql.SQLException;
import java.util.Objects;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
public final class CalendarReportRead {
    private CalendarReportRead() {}

    public static <T> T withFallback(PlatformTransactionManager transactions, Supplier<T> readAdjusted,
                                     Supplier<T> readStored) {
        var read = new TransactionTemplate(transactions);
        read.setReadOnly(true);
        read.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        try {
            return Objects.requireNonNull(read.execute(status -> readAdjusted.get()));
        } catch (DataAccessException exception) {
            if (!(NestedExceptionUtils.getMostSpecificCause(exception) instanceof SQLException sql)
                    || !isSchemaUnavailable(sql.getSQLState())) {
                throw exception;
            }
            log.warn("Calendar adjustment unavailable (SQLSTATE {}). Generating report using stored values.",
                    sql.getSQLState());
            return Objects.requireNonNull(read.execute(status -> readStored.get()));
        }
    }

    private static boolean isSchemaUnavailable(String state) {
        return "42P01".equals(state) || "3F000".equals(state) || "42501".equals(state);
    }
}
