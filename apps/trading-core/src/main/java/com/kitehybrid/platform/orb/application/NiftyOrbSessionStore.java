package com.kitehybrid.platform.orb.application;

import java.util.Optional;
import java.util.function.Supplier;

/** Account-scoped CAS must commit before an order can be dispatched. Version zero means absent. */
public interface NiftyOrbSessionStore {
    /** Hold exclusive account ownership through the callback. A busy account runs no callback. */
    <T> Optional<T> tryWithAccount(String accountId, Supplier<T> action);
    Optional<NiftyOrbSession> find(String accountId);
    boolean compareAndSet(String accountId, long expectedVersion, NiftyOrbSession next);
}
