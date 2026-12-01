package com.juying.medianest.core.util;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class VersionTest {

    @Test
    public void normalizeStripsPrefixAndSuffix() {
        assertEquals("1.2.3", Version.normalize("v1.2.3"));
        assertEquals("1.2.3", Version.normalize("V1.2.3-beta"));
        assertEquals("1.2.3", Version.normalize("1.2.3+build7"));
        assertEquals("", Version.normalize("release"));
    }

    @Test
    public void comparesNumericSegments() {
        assertTrue(Version.compare("1.0.1", "1.0.0") > 0);
        assertTrue(Version.compare("1.0.0", "1.0.1") < 0);
        assertEquals(0, Version.compare("1.0", "1.0.0"));
        assertTrue(Version.compare("1.10.0", "1.9.9") > 0);
        assertTrue(Version.compare("2.0.0", "1.99.99") > 0);
    }

    @Test
    public void isNewerUsesCurrentVersion() {
        assertTrue(Version.isNewer("v1.0.1", "1.0.0"));
        assertFalse(Version.isNewer("1.0.0", "v1.0.0"));
        assertFalse(Version.isNewer("v0.9.9", "1.0.0"));
    }
}