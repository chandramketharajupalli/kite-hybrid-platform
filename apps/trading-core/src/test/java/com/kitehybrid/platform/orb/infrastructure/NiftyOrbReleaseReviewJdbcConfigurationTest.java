package com.kitehybrid.platform.orb.infrastructure;

import com.kitehybrid.platform.instrument.domain.BrokerInstrumentId;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.instrument.domain.InstrumentType;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseAuthorization.Request;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseEvidence;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseEvidence.Attestation;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseEvidence.Repository;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseEvidence.Requirement;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseEvidence.Review;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;
import com.kitehybrid.platform.orb.infrastructure.NiftyOrbReleaseReviewJdbcConfiguration.Ports;
import com.kitehybrid.platform.orb.infrastructure.PostgresNiftyOrbReleaseReviewStore.Writer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static com.kitehybrid.platform.orb.infrastructure.PostgresNiftyOrbReleaseReviewStore.Mutation.APPLIED;
import static com.kitehybrid.platform.orb.infrastructure.PostgresNiftyOrbReleaseReviewStore.Mutation.DENIED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class NiftyOrbReleaseReviewJdbcConfigurationTest {
    private static final String READER_ENABLED = "kite.nifty-orb.release.reader.enabled=true";
    private static final String WRITER_ENABLED = "kite.nifty-orb.release.writer.enabled=true";
    private static final String READER_BEAN = "niftyOrbReleaseReviewReader";
    private static final String WRITER_BEAN = "niftyOrbReleaseReviewWriter";
    private static final PostgresNiftyOrbReleaseReviewGrantProvisioner.Scope GRANTS =
            new PostgresNiftyOrbReleaseReviewGrantProvisioner.Scope("mock_v31", 55491, "mock_owner", "mock_writer", "mock_reader");
    private static final Instant NOW = Instant.parse("2026-12-28T04:05:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final Scope SCOPE = new Scope("mock-orb-release", new UUID(0, 52), LocalDate.of(2026, 12, 28));
    private static final Instrument OPTION = Instrument.create(new BrokerInstrumentId("ZERODHA", "442"),
            "NIFTY26DEC24350CE", "NFO", "OPTIONS", InstrumentType.CALL_OPTION, Optional.of(SCOPE.tradingDay().plusDays(1)),
            Optional.of(new BigDecimal("24350")), new BigDecimal("0.05"), 65);
    private static final Request EXACT = new Request(SCOPE, OPTION);
    private static final Review REVIEW = review(EXACT);
    private static final List<Step> ROLE_CHECKS = List.of(Step.TARGET, Step.SCHEMA, Step.PRIVILEGES);

    @Test
    void bothRolesAreDisabledByDefaultAndNeverBorrowFromThePrimarySource() {
        var reader = mock(DataSource.class);
        var writer = mock(DataSource.class);
        var primary = mock(DataSource.class);
        runner().run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(READER_BEAN).doesNotHaveBean(WRITER_BEAN));
        context(Optional.of(reader), Optional.of(writer)).withBean(DataSource.class, () -> primary).run(started ->
                assertThat(started).hasNotFailed().doesNotHaveBean(Repository.class).doesNotHaveBean(Writer.class));
        verifyNoInteractions(reader, writer, primary);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void eachOptInBuildsOnlyTheRequestedCapabilityWithoutBorrowingConnections(boolean reader) {
        var dedicated = mock(DataSource.class);
        var primary = mock(DataSource.class);
        context(reader ? Optional.of(dedicated) : Optional.empty(), reader ? Optional.empty() : Optional.of(dedicated))
                .withBean(DataSource.class, () -> primary).withPropertyValues(reader ? READER_ENABLED : WRITER_ENABLED)
                .run(started -> {
                    assertThat(started).hasNotFailed();
                    if (reader) {
                        assertThat(started).hasSingleBean(Repository.class).doesNotHaveBean(Writer.class);
                        assertThat(started.getBean(READER_BEAN)).isInstanceOf(Repository.class);
                    } else {
                        assertThat(started).hasSingleBean(Writer.class).doesNotHaveBean(Repository.class);
                        assertThat(started.getBean(WRITER_BEAN)).isInstanceOf(Writer.class).isNotInstanceOf(Repository.class);
                    }
                });
        verifyNoInteractions(dedicated, primary);
    }

    @Test
    void selectedRolesRequireTheirOwnPortsEvenWhenAnUnrelatedDataSourceExists() {
        var reader = mock(DataSource.class);
        var writer = mock(DataSource.class);
        var primary = mock(DataSource.class);
        runner().withPropertyValues(READER_ENABLED).withBean(DataSource.class, () -> primary)
                .run(started -> assertThat(started).hasFailed());
        context(Optional.empty(), Optional.of(writer)).withBean(DataSource.class, () -> primary)
                .withPropertyValues(READER_ENABLED).run(started -> assertThat(started).hasFailed());
        context(Optional.of(reader), Optional.empty()).withBean(DataSource.class, () -> primary)
                .withPropertyValues(WRITER_ENABLED).run(started -> assertThat(started).hasFailed());
        context(Optional.of(reader), Optional.of(reader)).withPropertyValues(READER_ENABLED, WRITER_ENABLED)
                .run(started -> assertThat(started).hasFailed());
        verifyNoInteractions(reader, writer, primary);
    }

    @Test
    void foreignAccountIsRejectedBeforeEitherRoleAcquiresAConnection() {
        var reader = mock(DataSource.class);
        var writer = mock(DataSource.class);
        var foreign = new Request(new Scope("another-orb-account", SCOPE.sessionId(), SCOPE.tradingDay()), OPTION);
        context(Optional.of(reader), Optional.of(writer)).withPropertyValues(READER_ENABLED, WRITER_ENABLED).run(started -> {
            assertThat(started).hasNotFailed();
            assertThat(started.getBean(Repository.class).findCurrent(foreign)).isEmpty();
            assertThat(started.getBean(Writer.class).publish(foreign, review(foreign))).isEqualTo(DENIED);
            assertThat(started.getBean(Writer.class).withdraw(foreign, review(foreign))).isEqualTo(DENIED);
        });
        verifyNoInteractions(reader, writer);
    }

    @ParameterizedTest
    @EnumSource(value = Step.class, names = {"TARGET", "SCHEMA", "PRIVILEGES"})
    void failedRoleCheckRollsBackBeforeAnyReviewOrAdvisoryLockQuery(Step denied) throws SQLException {
        var reader = new JdbcRole(true, new Database());
        var writer = new JdbcRole(false, new Database());
        reader.denied = denied;
        writer.denied = denied;
        context(Optional.of(reader.source), Optional.of(writer.source)).withPropertyValues(READER_ENABLED, WRITER_ENABLED)
                .run(started -> {
                    assertThat(started).hasNotFailed();
                    var repository = started.getBean(Repository.class);
                    assertThat(new NiftyOrbReleaseEvidence(repository, CLOCK).current(EXACT)).isEmpty();
                    assertThatThrownBy(() -> started.getBean(Writer.class).withdraw(EXACT, REVIEW))
                            .isInstanceOf(IllegalStateException.class);
                });

        var expected = new ArrayList<>(ROLE_CHECKS.subList(0, ROLE_CHECKS.indexOf(denied) + 1));
        expected.add(Step.ROLLBACK);
        expected.add(Step.CLOSE);
        for (var role : List.of(reader, writer)) {
            assertThat(role.events).containsExactlyElementsOf(expected);
            role.assertTarget(1);
            verify(role.connection, never()).commit();
        }
    }

    @Test
    void writerDoesNotUpgradeAnActuallyReadOnlyConnection() throws SQLException {
        var writer = new JdbcRole(false, new Database());
        writer.initialReadOnly = true;
        context(Optional.empty(), Optional.of(writer.source)).withPropertyValues(WRITER_ENABLED).run(started -> {
            assertThat(started).hasNotFailed();
            assertThatThrownBy(() -> started.getBean(Writer.class).publish(EXACT, REVIEW))
                    .isInstanceOf(IllegalStateException.class);
        });
        assertThat(writer.events).containsExactly(Step.TARGET, Step.ROLLBACK, Step.CLOSE);
        writer.assertTarget(1);
        verify(writer.connection, never()).setReadOnly(anyBoolean());
        verify(writer.connection, never()).createStatement();
        verify(writer.connection, never()).commit();
    }

    @Test
    void committedWithdrawalIsRecheckedByTheDedicatedReaderAndBlocksRelease() throws SQLException {
        var database = new Database();
        var reader = new JdbcRole(true, database);
        var writer = new JdbcRole(false, database);
        var primary = mock(DataSource.class);
        context(Optional.of(reader.source), Optional.of(writer.source)).withPropertyValues(READER_ENABLED, WRITER_ENABLED)
                .withBean(DataSource.class, () -> primary).run(started -> {
                    assertThat(started).hasNotFailed();
                    var repository = started.getBean(Repository.class);
                    var mutations = started.getBean(Writer.class);
                    var source = new NiftyOrbReleaseEvidence(repository, CLOCK);
                    assertThat(mutations.publish(EXACT, REVIEW)).isEqualTo(APPLIED);
                    assertThat(source.current(EXACT)).isPresent();
                    assertThat(mutations.withdraw(EXACT, REVIEW)).isEqualTo(APPLIED);
                    assertThat(source.current(EXACT)).isEmpty();
                });

        assertThat(reader.events).containsExactly(Step.TARGET, Step.SCHEMA, Step.PRIVILEGES, Step.HEAD, Step.COMMIT, Step.CLOSE,
                Step.TARGET, Step.SCHEMA, Step.PRIVILEGES, Step.HEAD, Step.COMMIT, Step.CLOSE);
        assertThat(writer.events).containsExactly(Step.TARGET, Step.SCHEMA, Step.PRIVILEGES, Step.LOCK, Step.HEAD, Step.INSERT,
                Step.COMMIT, Step.CLOSE, Step.TARGET, Step.SCHEMA, Step.PRIVILEGES, Step.LOCK, Step.HEAD, Step.WITHDRAW,
                Step.COMMIT, Step.CLOSE);
        reader.assertTarget(2);
        writer.assertTarget(2);
        verify(reader.connection, times(2)).setReadOnly(true);
        verify(reader.statements.get(Step.HEAD), times(2)).setString(1, SCOPE.accountId());
        verify(reader.statements.get(Step.HEAD), times(2)).setObject(2, SCOPE.sessionId());
        verify(reader.statements.get(Step.HEAD), times(2)).setObject(3, SCOPE.tradingDay());
        verify(reader.statements.get(Step.HEAD), times(2)).setObject(4, OPTION.id().value());
        verifyNoInteractions(primary);
    }

    private static ApplicationContextRunner runner() {
        return new ApplicationContextRunner().withUserConfiguration(NiftyOrbReleaseReviewJdbcConfiguration.class)
                .withBean(Clock.class, () -> CLOCK);
    }

    private static ApplicationContextRunner context(Optional<DataSource> reader, Optional<DataSource> writer) {
        return runner().withBean(Ports.class, () -> new Ports(GRANTS, SCOPE.accountId(), reader, writer));
    }

    private static Review review(Request request) {
        var attestations = Arrays.stream(Requirement.values())
                .map(check -> new Attestation(check, request, NOW.minusSeconds(1), NOW.plusSeconds(30), true)).toList();
        return new Review(request, 1, NOW, Optional.empty(), attestations);
    }

    private enum Step { TARGET, SCHEMA, PRIVILEGES, LOCK, HEAD, INSERT, WITHDRAW, COMMIT, ROLLBACK, CLOSE }

    private static final class Database {
        private String payload;
        private boolean withdrawn;
    }

    private static final class JdbcRole {
        private final DataSource source = mock(DataSource.class);
        private final Connection connection = mock(Connection.class);
        private final Map<Step, PreparedStatement> statements = new EnumMap<>(Step.class);
        private final List<Step> events = new ArrayList<>();
        private final boolean reader;
        private boolean initialReadOnly;
        private boolean readOnly;
        private boolean autoCommit;
        private int isolation;
        private Step denied;
        private String proposedPayload;
        private Runnable pendingMutation;

        JdbcRole(boolean reader, Database database) throws SQLException {
            this.reader = reader;
            when(source.getConnection()).thenAnswer(ignored -> {
                readOnly = initialReadOnly;
                autoCommit = true;
                isolation = Connection.TRANSACTION_REPEATABLE_READ;
                return connection;
            });
            when(connection.getAutoCommit()).thenAnswer(ignored -> autoCommit);
            when(connection.isReadOnly()).thenAnswer(ignored -> readOnly);
            doAnswer(call -> { readOnly = call.getArgument(0); return null; }).when(connection).setReadOnly(anyBoolean());
            doAnswer(call -> { autoCommit = call.getArgument(0); return null; }).when(connection).setAutoCommit(anyBoolean());
            doAnswer(call -> { isolation = call.getArgument(0); return null; })
                    .when(connection).setTransactionIsolation(anyInt());
            doAnswer(call -> {
                events.add(Step.COMMIT);
                if (pendingMutation != null) pendingMutation.run();
                pendingMutation = null;
                return null;
            }).when(connection).commit();
            doAnswer(call -> { events.add(Step.ROLLBACK); pendingMutation = null; return null; }).when(connection).rollback();
            doAnswer(call -> { events.add(Step.CLOSE); return null; }).when(connection).close();
            when(connection.prepareStatement(anyString())).thenAnswer(call -> {
                assertThat(autoCommit).isFalse();
                assertThat(isolation).isEqualTo(Connection.TRANSACTION_READ_COMMITTED);
                return statements.get(classify(call.getArgument(0)));
            });

            for (var step : List.of(Step.TARGET, Step.SCHEMA, Step.PRIVILEGES, Step.LOCK, Step.HEAD)) {
                var query = mock(PreparedStatement.class);
                when(query.executeQuery()).thenAnswer(ignored -> {
                    events.add(step);
                    if (step == Step.HEAD) return head(database);
                    var rows = mock(ResultSet.class);
                    when(rows.next()).thenReturn(true, false);
                    when(rows.getObject(1, Boolean.class)).thenReturn(step != denied && (step != Step.TARGET || reader == readOnly));
                    return rows;
                });
                statements.put(step, query);
            }

            var insert = mock(PreparedStatement.class);
            doAnswer(call -> { proposedPayload = call.getArgument(1); return null; }).when(insert).setString(eq(6), anyString());
            when(insert.executeUpdate()).thenAnswer(ignored -> {
                assertThat(readOnly).isFalse();
                events.add(Step.INSERT);
                pendingMutation = () -> database.payload = proposedPayload;
                return 1;
            });
            statements.put(Step.INSERT, insert);
            var withdraw = mock(PreparedStatement.class);
            when(withdraw.executeUpdate()).thenAnswer(ignored -> {
                assertThat(readOnly).isFalse();
                events.add(Step.WITHDRAW);
                pendingMutation = () -> database.withdrawn = true;
                return 1;
            });
            statements.put(Step.WITHDRAW, withdraw);
        }

        private static ResultSet head(Database database) throws SQLException {
            var rows = mock(ResultSet.class);
            when(rows.next()).thenReturn(database.payload != null, false);
            when(rows.getString("account_id")).thenReturn(SCOPE.accountId());
            when(rows.getObject("session_id", UUID.class)).thenReturn(SCOPE.sessionId());
            when(rows.getObject("trading_date", LocalDate.class)).thenReturn(SCOPE.tradingDay());
            when(rows.getObject("instrument_id", UUID.class)).thenReturn(OPTION.id().value());
            when(rows.getLong("revision")).thenReturn(REVIEW.revision());
            when(rows.getString("payload")).thenReturn(database.payload);
            when(rows.getObject("published_second", Long.class)).thenReturn(NOW.getEpochSecond());
            when(rows.getObject("published_nano", Integer.class)).thenReturn(NOW.getNano());
            when(rows.getObject("withdrawn_second", Long.class)).thenReturn(database.withdrawn ? NOW.getEpochSecond() : null);
            when(rows.getObject("withdrawn_nano", Integer.class)).thenReturn(database.withdrawn ? NOW.getNano() : null);
            return rows;
        }

        void assertTarget(int times) throws SQLException {
            var target = statements.get(Step.TARGET);
            verify(target, times(times)).setObject(1, GRANTS.database());
            verify(target, times(times)).setObject(2, GRANTS.port());
            verify(target, times(times)).setObject(3, reader ? GRANTS.reader() : GRANTS.writer());
            verify(target, times(times)).setObject(4, reader);
        }

        private static Step classify(String sql) {
            if (sql.startsWith("/* V31_ORB_RELEASE_RUNTIME_TARGET */")) {
                assertThat(sql).contains("session_user=current_user", "transaction_read_only", "NOT pg_catalog.pg_is_in_recovery()");
                return Step.TARGET;
            }
            if (sql.startsWith("/* V31_ORB_RELEASE_RUNTIME_SCHEMA */")) return Step.SCHEMA;
            if (sql.startsWith("/* V31_ORB_RELEASE_PRIVILEGES */")) return Step.PRIVILEGES;
            if (sql.contains("pg_try_advisory_xact_lock")) return Step.LOCK;
            if (sql.contains("ORDER BY revision DESC LIMIT 1")) return Step.HEAD;
            if (sql.startsWith("INSERT INTO trading.nifty_orb_release_reviews")) return Step.INSERT;
            if (sql.startsWith("UPDATE trading.nifty_orb_release_reviews")) return Step.WITHDRAW;
            throw new AssertionError("Unexpected V31 JDBC operation");
        }
    }
}
