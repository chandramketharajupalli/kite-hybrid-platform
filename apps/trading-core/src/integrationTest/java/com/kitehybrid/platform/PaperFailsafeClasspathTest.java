package com.kitehybrid.platform;

import com.kitehybrid.platform.support.NativePaperDatabaseIdentityH;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaperFailsafeClasspathTest {
    @Test void providerCanInvokeTheSharedIdentityGuardOnInertData() {
        var expected = new NativePaperDatabaseIdentityH.Expected(
                "1234567890123456789", "synthetic", "postgres", "fixture", 55437, null);
        var rejected = assertThrows(IllegalStateException.class,
                () -> NativePaperDatabaseIdentityH.require(Map.of(), expected));
        assertTrue(rejected.getMessage().contains("SYSTEM_ID"));
    }
}
