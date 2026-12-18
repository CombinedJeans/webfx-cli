package dev.webfx.cli.modulefiles;

import dev.webfx.cli.core.Module;
import dev.webfx.cli.core.*;
import dev.webfx.cli.modulefiles.abstr.DevModuleFileImpl;
import dev.webfx.cli.specific.SpecificModules;
import dev.webfx.cli.util.textfile.TextFileReaderWriter;
import dev.webfx.lib.reusablestream.ReusableStream;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * @author Bruno Salmon
 */
public final class DevJavaModuleInfoFile extends DevModuleFileImpl {

    public DevJavaModuleInfoFile(DevProjectModule module) {
        super(module, module.getMainJavaSourceDirectory().resolve("module-info.java"));
    }

    public String getJavaModuleName() {
        return getJavaModuleName(getModule());
    }

    @Override
    public boolean writeFile() {
        DevProjectModule module = getProjectModule();
        if (module.getWebFxModuleFile().skipJavaModuleInfoUpdate())
            return false;
        StringBuilder sb = new StringBuilder("// File managed by WebFX (DO NOT EDIT MANUALLY)\n");
        String description = module.getWebFxModuleFile().getDescription();
        if (description != null) {
            description = DescriptionUtil.interpretJavaDocBlock(description, false);
            // Escaping the description for html (ex: "&" -> "&amp;")
            description = DescriptionUtil.escapeHtml(description);
            sb.append("\n/**\n * ").append(description).append("\n */");
        }
        sb.append("\nmodule ").append(getJavaModuleName()).append(" {\n");
        processSection(sb, "Direct dependencies modules", "requires",
            ReusableStream.fromIterable(
                    module.getMainJavaSourceRootAnalyzer().getDirectDependencies()
                        // Modules with "runtime", "test" or "verify" scope must not have a "requires" clause (since they are invisible for the source module).
                        // Exception is made, however, for JDK modules (since they are always visible) and may be needed (ex: java.sql for Vert.x)
                        .filter(d -> (!"runtime".equals(d.getScope()) && !"test".equals(d.getScope()) && !"verify".equals(d.getScope()) && (!d.getDestinationModule().isJavaBaseEmulationModule()) || SpecificModules.isJdkModule(d.getDestinationModule().getName())))
                        // Grouping by destination module
                        .collect(Collectors.groupingBy(ModuleDependency::getDestinationModule)).entrySet()
                )
                .map(this::getJavaModuleNameWithStaticOrTransitivePrefixIfApplicable)
                .filter(Objects::nonNull)
                .distinct()
        );

        processSection(sb, "Exported packages", "exports",
            module.getExportedJavaPackages()
        );
        processSection(sb, "Resources packages", "opens",
            module.getOpenPackages()
        );
        processSection(sb, "Used services", "uses",
            module.getMainJavaSourceRootAnalyzer().getUsedJavaServices()
        );
        ReusableStream<String> providedJavaServices = module.getProvidedJavaServices();
        if (module.getTarget().isPlatformSupported(Platform.JRE) && providedJavaServices.count() > 0) {
            sb.append("\n    // Provided services\n");
            providedJavaServices
                .sorted()
                .forEach(s -> sb.append("    provides ").append(s).append(" with ").append(module.getProvidedJavaServiceImplementations(s, true).collect(Collectors.joining(", "))).append(";\n"));
        }
        sb.append("\n}");

        TextFileReaderWriter.writeTextFileIfNewOrModified(sb.toString(), getModuleFilePath());
        return true;
    }

    private static void processSection(StringBuilder sb, String sectionName, String keyword, ReusableStream<String> tokens) {
        if (tokens.count() > 0) {
            sb.append("\n    // ").append(sectionName).append('\n');
            tokens.sorted(Comparator.comparing(DevJavaModuleInfoFile::moduleNameOnly)) // ignoring prefixes such as static or transitive
                .forEach(p -> sb.append("    ").append(keyword).append(' ').append(p).append(";\n"));
        }
    }

    private static String moduleNameOnly(String moduleNameWithPossiblePrefix) {
        moduleNameWithPossiblePrefix = moduleNameWithPossiblePrefix.trim();
        int lastSpaceIndex = moduleNameWithPossiblePrefix.lastIndexOf(' ');
        return lastSpaceIndex < 0 ? moduleNameWithPossiblePrefix : moduleNameWithPossiblePrefix.substring(lastSpaceIndex + 1);
    }

    private String getJavaModuleNameWithStaticOrTransitivePrefixIfApplicable(Map.Entry<Module, List<ModuleDependency>> moduleGroup) {
        String javaModuleName = getJavaModuleName(moduleGroup.getKey());
        if (javaModuleName == null || javaModuleName.equals(SpecificModules.SLFJ_API) ||
            javaModuleName.equals(getJavaModuleName())) // May happen with modules implementing an interface module
            return null;
        if (moduleGroup.getValue().stream().anyMatch(ModuleDependency::isTransitive))
            javaModuleName = "transitive " + javaModuleName;
        if (moduleGroup.getValue().stream().anyMatch(ModuleDependency::isOptional))
            javaModuleName = "static " + javaModuleName;
        return javaModuleName;
    }

    private static String getJavaModuleName(Module module) {
        // Some WebFX modules are emulating Java(FX) modules, so they must have the same Java module name (as the user
        // application code is expecting)
        if (module.isJavaBaseEmulationModule())
            return null;
        String moduleName = module.getName();
        return switch (moduleName) {
            case SpecificModules.WEBFX_KIT_JAVAFXBASE_EMUL -> SpecificModules.JAVAFX_BASE.replace('-', '.');
            case SpecificModules.WEBFX_KIT_JAVAFXCONTROLS_EMUL -> SpecificModules.JAVAFX_CONTROLS.replace('-', '.');
            case SpecificModules.WEBFX_KIT_JAVAFXGRAPHICS_EMUL -> SpecificModules.JAVAFX_GRAPHICS.replace('-', '.');
            case SpecificModules.WEBFX_KIT_JAVAFXMEDIA_EMUL, SpecificModules.WEBFX_KIT_JAVAFXMEDIA_GLUON ->
                SpecificModules.JAVAFX_MEDIA.replace('-', '.');
            case SpecificModules.WEBFX_KIT_JAVAFXWEB_EMUL -> SpecificModules.JAVAFX_WEB.replace('-', '.');
            case SpecificModules.WEBFX_KIT_JAVAFXFXML_EMUL -> SpecificModules.JAVAFX_FXML.replace('-', '.');
            default -> {
                // For third-party libraries, the module name declared by the jar itself (module-info.class or
                // Automatic-Module-Name) is authoritative, as it may differ from the artifactId (ex: teavm-jso-apis
                // => org.teavm.jso.apis).
                if (module instanceof LibraryModule libraryModule) {
                    String jarJavaModuleName = libraryModule.getJarJavaModuleName();
                    if (jarJavaModuleName != null)
                        yield jarJavaModuleName;
                }
                if (module instanceof ProjectModule projectModule) {
                    String abstractModule = projectModule.implementedInterfaces().findFirst().orElse(null);
                    if (abstractModule != null && !abstractModule.isEmpty())
                        moduleName = projectModule.getRootModule().searchRegisteredModule(abstractModule).getName();
                }
                yield toJavaModuleName(moduleName);
            }
        };
    }

    // Java keywords (and literals) can't be used as a part of a module name
    private static final java.util.Set<String> JAVA_KEYWORDS = java.util.Set.of(
        "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class", "const", "continue",
        "default", "do", "double", "else", "enum", "extends", "final", "finally", "float", "for", "goto", "if",
        "implements", "import", "instanceof", "int", "interface", "long", "native", "new", "package", "private",
        "protected", "public", "return", "short", "static", "strictfp", "super", "switch", "synchronized", "this",
        "throw", "throws", "transient", "try", "void", "volatile", "while", "true", "false", "null", "_");

    /**
     * Java module name for a module (artifact) name: characters other than letters, digits and _ become dots, and a
     * part that is a Java keyword gets a trailing underscore (ex: my-app-native => my.app.native_), as the module-info
     * wouldn't compile otherwise.
     */
    public static String toJavaModuleName(String moduleName) {
        String[] parts = moduleName.replaceAll("[^a-zA-Z0-9_]", ".").split("\\.", -1);
        for (int i = 0; i < parts.length; i++) {
            if (JAVA_KEYWORDS.contains(parts[i]))
                parts[i] = parts[i] + "_";
        }
        return String.join(".", parts);
    }
}
