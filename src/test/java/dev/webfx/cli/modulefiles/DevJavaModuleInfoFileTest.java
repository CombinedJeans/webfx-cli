package dev.webfx.cli.modulefiles;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DevJavaModuleInfoFileTest {

    @Test
    void moduleNameFromArtifactName() {
        assertEquals("my.app.openjfx", DevJavaModuleInfoFile.toJavaModuleName("my-app-openjfx"));
        assertEquals("webfx.platform.os.jre", DevJavaModuleInfoFile.toJavaModuleName("webfx-platform-os-jre"));
    }

    @Test
    void javaKeywordsGetAnUnderscore() {
        // the GraalVM native target module (ex: my-app-native) must still have a valid module-info
        assertEquals("my.app.native_", DevJavaModuleInfoFile.toJavaModuleName("my-app-native"));
        assertEquals("my.static_.lib", DevJavaModuleInfoFile.toJavaModuleName("my-static-lib"));
        assertEquals("my.nativeimage", DevJavaModuleInfoFile.toJavaModuleName("my-nativeimage"));
    }
}
