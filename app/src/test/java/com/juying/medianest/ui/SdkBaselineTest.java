package com.juying.medianest.ui;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class SdkBaselineTest {
    @Test
    public void sdkAndDependencyPolicyIsPinned() throws Exception {
        Path root = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        while (root != null && !Files.exists(root.resolve("settings.gradle"))) {
            root = root.getParent();
        }
        assertTrue("settings.gradle not found", root != null);

        String appBuild = read(root.resolve("app/build.gradle"));
        String properties = read(root.resolve("gradle.properties"));

        assertTrue(appBuild.contains("compileSdk 36"));
        assertTrue(appBuild.contains("project.findProperty('fn.minSdk') ?: '16'"));
        assertTrue(appBuild.contains("project.findProperty('fn.targetSdk') ?: '27'"));
        assertTrue(properties.contains("fn.minSdk=16"));
        assertTrue(properties.contains("fn.targetSdk=27"));
        assertFalse(appBuild.contains("androidx."));
        assertFalse(appBuild.contains("com.google.android.material"));
        assertFalse(appBuild.contains("androidx.appcompat"));
        assertFalse(appBuild.contains("androidx.recyclerview"));
        assertTrue(properties.contains("android.enableJetifier=false"));
        assertTrue(properties.contains("android.useAndroidX=true"));
    }

    private static String read(Path path) throws Exception {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }
}
