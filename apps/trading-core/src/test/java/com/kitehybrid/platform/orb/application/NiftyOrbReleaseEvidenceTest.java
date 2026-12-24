package com.kitehybrid.platform.orb.application;

import com.kitehybrid.platform.instrument.domain.BrokerInstrumentId;
import com.kitehybrid.platform.instrument.domain.Instrument;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseAuthorization.Approval;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseAuthorization.Checks;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseAuthorization.Request;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseEvidence.Attestation;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseEvidence.Repository;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseEvidence.Requirement;
import com.kitehybrid.platform.orb.application.NiftyOrbReleaseEvidence.Review;
import com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.MutableClock;
import com.kitehybrid.platform.orb.domain.NiftyOrbEntryRisk.Scope;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import static com.kitehybrid.platform.orb.application.NiftyOrbReleaseEvidence.Requirement.BROKER_RELEASE;
import static com.kitehybrid.platform.orb.application.NiftyOrbReleaseEvidence.Requirement.STATIC_IP;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.CALL;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.DAY;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.PUT;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.SCOPE;
import static com.kitehybrid.platform.orb.application.NiftyOrbRuntimeTest.bd;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NiftyOrbReleaseEvidenceTest {
    private static final Instant PUBLISHED = Instant.parse("2026-12-28T04:05:00Z");
    private static final Instant REVIEWED = PUBLISHED.minusSeconds(4);
    private static final Instant FIRST_EXPIRY = PUBLISHED.plusSeconds(7);
    private static final Instant LATER_EXPIRY = PUBLISHED.plusSeconds(30);
    private static final Request EXACT = new Request(SCOPE, CALL);
    private static final long REVISION = 12;

    private final MutableClock clock = new MutableClock();
    private final Repository repository = mock(Repository.class);
    private final NiftyOrbReleaseEvidence source = new NiftyOrbReleaseEvidence(repository, clock);

    @BeforeEach
    void setTime() {
        clock.now = PUBLISHED;
    }

    @Test
    void projectsOnlyTheExactCommittedReviewAndExpiresAtTheFirstRequirementExpiry() {
        committed(review(EXACT, complete(EXACT)));
        var expected = new Approval(EXACT, REVISION, PUBLISHED, FIRST_EXPIRY,
                new Checks(true, true, true, true), false);

        assertEquals(Optional.of(expected), source.current(EXACT));
        clock.now = FIRST_EXPIRY.minusNanos(1);
        assertEquals(Optional.of(expected), source.current(EXACT));
        clock.now = FIRST_EXPIRY;
        assertHeld();

        verify(repository, times(3)).findCurrent(EXACT);
    }

    @ParameterizedTest
    @MethodSource("differentScope")
    void holdsIfEitherTheReviewOrOneAttestationIsOutsideTheRequestedScope(Request other) {
        committed(review(other, complete(other)));
        assertHeld();

        var attestations = new ArrayList<>(complete(EXACT));
        attestations.removeIf(item -> item.requirement() == BROKER_RELEASE);
        attestations.add(new Attestation(BROKER_RELEASE, other, REVIEWED, LATER_EXPIRY, true));
        committed(review(EXACT, attestations));
        assertHeld();
    }

    static Stream<Request> differentScope() {
        var changedTerms = Instrument.create(new BrokerInstrumentId("ZERODHA", "303"), CALL.tradingSymbol(),
                CALL.exchange(), CALL.segment(), CALL.type(), CALL.expiry(), CALL.strike(), bd("0.10"), 130);
        return Stream.of(new Request(new Scope("other-account", SCOPE.sessionId(), DAY), CALL),
                new Request(new Scope(SCOPE.accountId(), new UUID(0, 2), DAY), CALL),
                new Request(new Scope(SCOPE.accountId(), SCOPE.sessionId(), DAY.minusDays(1)), CALL),
                new Request(SCOPE, PUT), new Request(SCOPE, changedTerms));
    }

    @ParameterizedTest
    @EnumSource(Requirement.class)
    void everyRequirementMustBeVerifiedIncludingStaticIpAndOwnerRisk(Requirement held) {
        var attestations = complete(EXACT).stream().map(item -> item.requirement() == held
                ? new Attestation(held, EXACT, item.reviewedAt(), item.expiresAt(), false) : item).toList();
        committed(review(EXACT, attestations));

        assertHeld();
    }

    @Test
    void rejectsMissingAndDuplicateAttestations() {
        var attestations = new ArrayList<>(complete(EXACT));
        var missing = attestations.removeFirst();
        committed(review(EXACT, List.copyOf(attestations)));
        assertHeld();

        attestations.add(attestations.getFirst());
        committed(review(EXACT, List.copyOf(attestations)));
        assertHeld();

        attestations.add(missing);
        committed(review(EXACT, List.copyOf(attestations)));
        assertHeld();
    }

    @Test
    void refreshReadsWithdrawalWithoutReusingAnEarlierApproval() {
        var active = review(EXACT, complete(EXACT));
        var withdrawn = new Review(EXACT, REVISION, PUBLISHED, Optional.of(PUBLISHED.plusSeconds(1)),
                active.attestations());
        when(repository.findCurrent(EXACT)).thenReturn(Optional.of(active), Optional.of(withdrawn));
        assertTrue(source.current(EXACT).isPresent());

        clock.now = PUBLISHED.plusSeconds(1);
        assertHeld();
        verify(repository, times(2)).findCurrent(EXACT);
    }

    @Test
    void rejectsFuturePublicationAndAttestationsReviewedAfterPublicationOrOnAPriorDay() {
        committed(new Review(EXACT, REVISION, PUBLISHED.plusSeconds(1), Optional.empty(), complete(EXACT)));
        assertHeld();

        clock.now = PUBLISHED.plusSeconds(2);
        for (var reviewedAt : List.of(PUBLISHED.plusSeconds(1), REVIEWED.minusSeconds(86_400))) {
            var attestations = complete(EXACT).stream().map(item -> item.requirement() == STATIC_IP
                    ? new Attestation(STATIC_IP, EXACT, reviewedAt, item.expiresAt(), true) : item).toList();
            committed(review(EXACT, attestations));
            assertHeld();
        }
    }

    @Test
    void holdsIfEvidenceExpiresOrTheClockRegressesWhileReadingCommittedState() {
        var active = review(EXACT, complete(EXACT));
        doAnswer(invocation -> {
            clock.now = FIRST_EXPIRY;
            return Optional.of(active);
        }).when(repository).findCurrent(EXACT);
        assertHeld();

        clock.now = PUBLISHED.plusSeconds(2);
        doAnswer(invocation -> {
            clock.now = PUBLISHED.plusSeconds(1);
            return Optional.of(active);
        }).when(repository).findCurrent(EXACT);
        assertHeld();
    }

    @Test
    void missingMalformedAndUnavailableRepositoryResponsesHoldRelease() {
        when(repository.findCurrent(EXACT)).thenReturn(Optional.empty());
        assertHeld();

        committed(new Review(EXACT, 0, PUBLISHED, Optional.empty(), complete(EXACT)));
        assertHeld();

        when(repository.findCurrent(EXACT)).thenThrow(new IllegalStateException("mock repository unavailable"));
        assertHeld();
    }

    private void committed(Review review) {
        when(repository.findCurrent(EXACT)).thenReturn(Optional.of(review));
    }

    private void assertHeld() {
        assertTrue(source.current(EXACT).isEmpty());
    }

    private static Review review(Request request, List<Attestation> attestations) {
        return new Review(request, REVISION, PUBLISHED, Optional.empty(), attestations);
    }

    private static List<Attestation> complete(Request request) {
        return Arrays.stream(Requirement.values()).map(requirement -> new Attestation(requirement, request, REVIEWED,
                requirement == STATIC_IP ? FIRST_EXPIRY : LATER_EXPIRY, true)).toList();
    }
}
