package com.juying.medianest.ui;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class SdkBaselineTest {
    private final Path root = findRoot();

    @Test
    public void sdkAndDependencyPolicyIsPinned() throws Exception {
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

    @Test
    public void playerAndNativeCompatibilityDependenciesStayPinned() throws Exception {
        String build = read(root.resolve("app/build.gradle"));
        assertTrue(build.contains("ndkVersion '16.1.4479499'"));
        assertTrue(build.contains("com.google.android.exoplayer:exoplayer-core:2.19.1"));
        assertTrue(build.contains("com.google.android.exoplayer:exoplayer-hls:2.19.1"));
        assertTrue(build.contains("org.conscrypt:conscrypt-android:2.5.3"));
        assertTrue(build.contains("com.squareup.okhttp3:okhttp:3.12.13"));
        assertTrue(build.contains("com.squareup.okio:okio:1.15.0"));
        assertTrue(build.contains("force 'com.google.guava:guava:31.1-android'"));
    }

    private static Path findRoot() {
        Path root = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        while (root != null && !Files.exists(root.resolve("settings.gradle"))) {
            root = root.getParent();
        }
        assertTrue("settings.gradle not found", root != null);
        return root;
    }

    private static String read(Path path) throws Exception {
        return new String(Files.readAllBytes(path), StandardCharsets.UTF_8);
    }
}
