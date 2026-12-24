package com.kitehybrid.platform.orb.infrastructure;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseAuthorization.Request;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseEvidence;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseEvidence.Attestation;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseEvidence.Repository;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseEvidence.Review;
import com.kitehybrid.platform.orb.domain.NiftyOrbContractSelector;
import com.kitehybrid.platform.orb.infrastructure.PostgresNiftyOrbReleaseReviewGrantProvisioner.Scope;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

/** Committed release review history for one configured ORB account. Runtime wiring is explicit. */
public final class PostgresNiftyOrbReleaseReviewStore implements Repository {
    public enum Mutation { APPLIED, REPLAY, DENIED }

    public interface Writer {
        Mutation publish(Request request, Review review);
        Mutation withdraw(Request request, Review expected);
    }

    private static final int MAX_PAYLOAD_BYTES = 32_768;
    private static final int QUERY_TIMEOUT_SECONDS = 5;
    private static final int PAYLOAD_VERSION = 1;
    private static final String SCOPE = "account_id = ? AND session_id = ? AND trading_date = ? AND instrument_id = ?";
    private static final String SELECT = """
            SELECT account_id, session_id, trading_date, instrument_id, revision, payload,
                   published_second, published_nano, withdrawn_second, withdrawn_nano
            FROM trading.nifty_orb_release_reviews WHERE %s
            """.formatted(SCOPE).stripTrailing();
    private static final String HEAD = SELECT + " ORDER BY revision DESC LIMIT 1";
    private static final String REVISION = SELECT + " AND revision = ?";
    private static final String APPEND = """
            INSERT INTO trading.nifty_orb_release_reviews
                (account_id, session_id, trading_date, instrument_id, revision, payload, published_second, published_nano)
            VALUES (?, ?, ?, ?, ?, CAST(? AS jsonb), ?, ?)
            """;
    private static final String WITHDRAW = """
            UPDATE trading.nifty_orb_release_reviews SET withdrawn_second = ?, withdrawn_nano = ?
            WHERE %s AND revision = ? AND payload = CAST(? AS jsonb)
                AND withdrawn_second IS NULL AND withdrawn_nano IS NULL
            """.formatted(SCOPE);
    private static final String LOCK = "SELECT pg_catalog.pg_try_advisory_xact_lock(pg_catalog.hashtextextended(?, 0))";

    private static final JsonMapper CODEC = JsonMapper.builder(JsonFactory.builder()
                    .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                    .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(16)
                            .maxStringLength(512).maxNumberLength(64).build()).build())
            .addModule(new JavaTimeModule()).addModule(new Jdk8Module())
            .addModule(new SimpleModule().addSerializer(BigDecimal.class, ToStringSerializer.instance))
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .enable(DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();

    private record Key(String accountId, UUID sessionId, LocalDate tradingDay, UUID instrumentId) {
        String lockName() {
            return "nifty-orb-release:v31/" + accountId + "/" + sessionId + "/" + tradingDay + "/" + instrumentId;
        }
    }

    private record Payload(int version, Request request, List<Attestation> attestations) {}

    private record ScopedWriter(PostgresNiftyOrbReleaseReviewStore store) implements Writer {
        @Override public Mutation publish(Request request, Review review) {
            return store.publish(request, review);
        }

        @Override public Mutation withdraw(Request request, Review expected) {
            return store.withdraw(request, expected);
        }
    }

    @FunctionalInterface
    private interface JdbcWork<T> {
        T run(Connection connection) throws SQLException;
    }

    private final DataSource dataSource;
    private final String accountId;
    private final Clock clock;
    private final Optional<Scope> grantScope;

    public PostgresNiftyOrbReleaseReviewStore(DataSource dataSource, String accountId, Clock clock) {
        this(dataSource, accountId, clock, Optional.empty());
    }

    private PostgresNiftyOrbReleaseReviewStore(DataSource dataSource, String accountId, Clock clock,
                                              Optional<Scope> grantScope) {
        this.dataSource = Objects.requireNonNull(dataSource);
        this.clock = Objects.requireNonNull(clock);
        this.grantScope = grantScope;
        if (accountId == null || accountId.isBlank() || accountId.length() > 128 || !accountId.equals(accountId.strip())
                || accountId.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("ORB_RELEASE_REVIEW_ACCOUNT_INVALID");
        }
        this.accountId = accountId;
    }

    static Repository reader(DataSource dataSource, Scope grantScope, String accountId, Clock clock) {
        return new PostgresNiftyOrbReleaseReviewStore(dataSource, accountId, clock, Optional.of(grantScope))::findCurrent;
    }

    static Writer writer(DataSource dataSource, Scope grantScope, String accountId, Clock clock) {
        return new ScopedWriter(new PostgresNiftyOrbReleaseReviewStore(dataSource, accountId, clock,
                Optional.of(grantScope)));
    }

    @Override public Optional<Review> findCurrent(Request request) {
        var key = key(request);
        if (key == null) return Optional.empty();
        // Select the head before checking full terms, expiry or withdrawal. A newer receipt supersedes older terms.
        JdbcWork<Optional<Review>> select = connection -> read(connection, key, null)
                .filter(review -> request.equals(review.request()));
        return standalone(connection -> grantScope.isPresent()
                ? transaction(connection, true, select, ignored -> true) : select.run(connection));
    }

    public Mutation publish(Request request, Review proposed) {
        var key = key(request);
        if (key == null || !originalReceipt(request, proposed)) return Mutation.DENIED;
        return write(key, connection -> {
            var head = read(connection, key, null).orElse(null);
            if (head != null && proposed.revision() <= head.revision()) {
                return exactRevision(connection, key, head, proposed.revision())
                        .filter(proposed::equals).map(ignored -> Mutation.REPLAY).orElse(Mutation.DENIED);
            }
            var startedAt = clock.instant();
            if (!isSuccessor(head, proposed) || !NiftyOrbReleaseEvidence.validForPublication(request, proposed, startedAt)) {
                return Mutation.DENIED;
            }
            try (var insert = prepare(connection, APPEND)) {
                bindKey(insert, 1, key);
                insert.setLong(5, proposed.revision());
                insert.setString(6, encode(proposed));
                bindTime(insert, 7, proposed.publishedAt());
                requireOne(insert.executeUpdate());
            }
            // An expiry or clock regression during the write cannot leave a newly published approval.
            var finishedAt = clock.instant();
            return !finishedAt.isBefore(startedAt) && NiftyOrbReleaseEvidence.validForPublication(request, proposed, finishedAt)
                    ? Mutation.APPLIED : Mutation.DENIED;
        });
    }

    public Mutation withdraw(Request request, Review expected) {
        var key = key(request);
        if (key == null || !originalReceipt(request, expected)) return Mutation.DENIED;
        return write(key, connection -> {
            var head = read(connection, key, null).orElse(null);
            var matching = exactRevision(connection, key, head, expected.revision())
                    .filter(review -> expected.equals(withoutWithdrawal(review))).orElse(null);
            if (matching == null) return Mutation.DENIED;
            if (matching.withdrawnAt().isPresent()) return Mutation.REPLAY;
            var now = clock.instant();
            if (matching.revision() != head.revision() || now.isBefore(matching.publishedAt())) return Mutation.DENIED;
            try (var update = prepare(connection, WITHDRAW)) {
                bindTime(update, 1, now);
                bindKey(update, 3, key);
                update.setLong(7, expected.revision());
                update.setString(8, encode(expected));
                requireOne(update.executeUpdate());
            }
            return Mutation.APPLIED;
        });
    }

    private static boolean isSuccessor(Review head, Review proposed) {
        if (head == null) return proposed.revision() == 1;
        return proposed.revision() - 1 == head.revision() && !proposed.publishedAt().isBefore(head.publishedAt())
                && head.withdrawnAt().map(at -> proposed.attestations().stream()
                        .allMatch(attestation -> attestation.reviewedAt().isAfter(at))).orElse(true);
    }

    private static Optional<Review> exactRevision(Connection connection, Key key, Review head, long revision)
            throws SQLException {
        if (head == null || revision > head.revision()) return Optional.empty();
        return revision == head.revision() ? Optional.of(head) : read(connection, key, revision);
    }

    private Mutation write(Key key, JdbcWork<Mutation> operation) {
        // Serialize mutations even for an empty scope and read the head in a separate statement.
        return standalone(connection -> transaction(connection, false,
                locked -> tryLock(locked, key) ? operation.run(locked) : Mutation.DENIED,
                result -> result == Mutation.APPLIED));
    }

    private <T> T transaction(Connection connection, boolean readOnly, JdbcWork<T> operation, Predicate<T> commit)
            throws SQLException {
        connection.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
        if (readOnly) connection.setReadOnly(true);
        connection.setAutoCommit(false);
        try {
            if (grantScope.isPresent()) {
                var scope = grantScope.orElseThrow();
                boolean verified = readOnly
                        ? PostgresNiftyOrbReleaseReviewGrantProvisioner.verifyReader(connection, scope)
                        : PostgresNiftyOrbReleaseReviewGrantProvisioner.verifyWriter(connection, scope);
                if (!verified) throw unavailable();
            }
            var result = operation.run(connection);
            if (commit.test(result)) connection.commit();
            else connection.rollback();
            return result;
        } catch (SQLException | RuntimeException failure) {
            try {
                connection.rollback();
            } catch (SQLException rollbackFailure) {
                throw unavailable();
            }
            throw failure;
        }
    }

    private <T> T standalone(JdbcWork<T> work) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) throw unavailable();
        try (var connection = dataSource.getConnection()) {
            if (!connection.getAutoCommit()) throw unavailable();
            return work.run(connection);
        } catch (SQLException | RuntimeException failure) {
            throw unavailable();
        }
    }

    private static boolean tryLock(Connection connection, Key key) throws SQLException {
        try (var statement = prepare(connection, LOCK)) {
            statement.setString(1, key.lockName());
            try (var rows = statement.executeQuery()) {
                if (!rows.next()) throw unavailable();
                var acquired = rows.getObject(1, Boolean.class);
                if (acquired == null || rows.next()) throw unavailable();
                return acquired;
            }
        }
    }

    private static Optional<Review> read(Connection connection, Key key, Long revision) throws SQLException {
        try (var statement = prepare(connection, revision == null ? HEAD : REVISION)) {
            bindKey(statement, 1, key);
            if (revision != null) statement.setLong(5, revision);
            try (var rows = statement.executeQuery()) {
                if (!rows.next()) return Optional.empty();
                var review = decode(rows, key, revision);
                if (rows.next()) throw unavailable();
                return Optional.of(review);
            }
        }
    }

    private static Review decode(ResultSet row, Key expected, Long revision) throws SQLException {
        var actual = new Key(row.getString("account_id"), row.getObject("session_id", UUID.class),
                row.getObject("trading_date", LocalDate.class), row.getObject("instrument_id", UUID.class));
        long storedRevision = row.getLong("revision");
        if (!expected.equals(actual) || storedRevision <= 0 || (revision != null && revision != storedRevision)) throw unavailable();

        var published = readTime(row, "published").orElseThrow(PostgresNiftyOrbReleaseReviewStore::unavailable);
        var withdrawn = readTime(row, "withdrawn");
        var payload = decodePayload(row.getString("payload"));
        if (payload == null || payload.version() != PAYLOAD_VERSION || !expected.equals(key(expected.accountId(), payload.request()))
                || withdrawn.filter(at -> at.isBefore(published)).isPresent()) throw unavailable();
        var review = new Review(payload.request(), storedRevision, published, withdrawn, payload.attestations());
        if (!originalReceipt(review.request(), withoutWithdrawal(review))) throw unavailable();
        return review;
    }

    private static Review withoutWithdrawal(Review review) {
        return new Review(review.request(), review.revision(), review.publishedAt(), Optional.empty(), review.attestations());
    }

    private static boolean originalReceipt(Request request, Review review) {
        return review != null && NiftyOrbReleaseEvidence.validForPublication(request, review, review.publishedAt());
    }

    private Key key(Request request) { return key(accountId, request); }

    private static Key key(String accountId, Request request) {
        if (request == null || request.scope() == null || !NiftyOrbContractSelector.isNiftyOption(request.contract())) return null;
        var scope = request.scope();
        return accountId.equals(scope.accountId()) && scope.sessionId() != null && scope.tradingDay() != null
                && !request.contract().expiry().orElseThrow().isBefore(scope.tradingDay())
                ? new Key(accountId, scope.sessionId(), scope.tradingDay(), request.contract().id().value()) : null;
    }

    private static PreparedStatement prepare(Connection connection, String sql) throws SQLException {
        var statement = connection.prepareStatement(sql);
        try {
            statement.setQueryTimeout(QUERY_TIMEOUT_SECONDS);
            return statement;
        } catch (SQLException | RuntimeException failure) {
            statement.close();
            throw failure;
        }
    }

    private static void bindKey(PreparedStatement statement, int start, Key key) throws SQLException {
        statement.setString(start, key.accountId());
        statement.setObject(start + 1, key.sessionId());
        statement.setObject(start + 2, key.tradingDay());
        statement.setObject(start + 3, key.instrumentId());
    }

    private static void bindTime(PreparedStatement statement, int start, Instant time) throws SQLException {
        statement.setLong(start, time.getEpochSecond());
        statement.setInt(start + 1, time.getNano());
    }

    private static Optional<Instant> readTime(ResultSet row, String prefix) throws SQLException {
        var seconds = row.getObject(prefix + "_second", Long.class);
        var nanos = row.getObject(prefix + "_nano", Integer.class);
        if (seconds == null && nanos == null) return Optional.empty();
        if (seconds == null || nanos == null || nanos < 0 || nanos > 999_999_999) throw unavailable();
        return Optional.of(Instant.ofEpochSecond(seconds, nanos));
    }

    private static void requireOne(int count) {
        if (count != 1) throw unavailable();
    }

    private static String encode(Review review) {
        try {
            return bounded(CODEC.writeValueAsString(new Payload(PAYLOAD_VERSION, review.request(), review.attestations())));
        } catch (JsonProcessingException failure) {
            throw unavailable();
        }
    }

    private static Payload decodePayload(String payload) {
        try {
            return CODEC.readValue(bounded(payload), Payload.class);
        } catch (JsonProcessingException failure) {
            throw unavailable();
        }
    }

    private static String bounded(String payload) {
        if (payload == null || payload.isBlank() || payload.length() > MAX_PAYLOAD_BYTES
                || payload.getBytes(StandardCharsets.UTF_8).length > MAX_PAYLOAD_BYTES) throw unavailable();
        return payload;
    }

    private static IllegalStateException unavailable() {
        return new IllegalStateException("ORB_RELEASE_REVIEW_STORE_UNAVAILABLE");
    }
}
