package it.unibo.sap.delivery.infrastructure;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The {@link Env} helper: an unset variable falls back to the default, a set one is read and a malformed
 * number falls back too.
 * PATH is set on every OS and is neither a number nor a boolean.
 */
class EnvTest {

    private static final String UNSET = "SPE_DEFINITELY_UNSET_VAR";
    private static final String PATH = "PATH";

    @Test
    void unsetVariablesFallBackToTheDefaults() {
        assertEquals("localhost", Env.get(UNSET, "localhost"));
        assertEquals(9000, Env.getInt(UNSET, 9000));
        assertTrue(Env.getBoolean(UNSET, true));
    }

    @Test
    void setVariablesAreReadAndAMalformedNumberFallsBack() {
        assertNotEquals("default", Env.get(PATH, "default"));
        assertEquals(9000, Env.getInt(PATH, 9000));
        assertFalse(Env.getBoolean(PATH, true));
    }
}
