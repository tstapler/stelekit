package dev.stapler.stelekit.codegen;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.jetbrains.compose.internal.com.squareup.kotlinpoet.FileSpec;
import org.jetbrains.compose.resources.GeneratedResClassSpecKt;
import org.jetbrains.compose.resources.ResourceItem;
import org.jetbrains.compose.resources.ResourceType;

/**
 * The Compose Gradle plugin's resource tasks, minus Gradle. Java, because the plugin's spec builders
 * are Kotlin-internal. XML value resources need the plugin's converter, so they fail loudly.
 */
final class ComposeResourcesGen {
    private static final String PACKAGE = "stelekit.kmp.generated.resources";
    private static final String MODULE_DIR = "composeResources/" + PACKAGE + "/";
    private static final String RES = "Res";

    static void generate(File resources, File out) throws IOException {
        File common = new File(out, "commonMain");
        GeneratedResClassSpecKt.getResFileSpec(PACKAGE, RES, MODULE_DIR, false)
            .writeTo(new File(common, "commonResClass"));

        File accessors = new File(common, "commonMainResourceAccessors");
        Map<ResourceType, List<String>> collectors = new LinkedHashMap<>();
        for (FileSpec spec : GeneratedResClassSpecKt.getAccessorsSpecs(
                items(resources), PACKAGE, "commonMain", MODULE_DIR, RES, false, true)) {
            spec.writeTo(accessors);
            addCollector(collectors, spec.getName());
        }
        collectors.values().forEach(Collections::sort);

        GeneratedResClassSpecKt.getExpectResourceCollectorsFileSpec(PACKAGE, "ExpectResourceCollectors", RES, false)
            .writeTo(new File(common, "commonMainResourceCollectors"));
        GeneratedResClassSpecKt.getActualResourceCollectorsFileSpec(
                PACKAGE, "ActualResourceCollectors", RES, false, true, collectors)
            .writeTo(new File(out, "wasmJsMain/wasmJsMainResourceCollectors"));
    }

    private static Map<ResourceType, Map<String, List<ResourceItem>>> items(File resources) throws IOException {
        Map<ResourceType, Map<String, List<ResourceItem>>> items = new LinkedHashMap<>();
        for (File dir : visible(resources)) {
            String[] parts = dir.getName().split("-");
            String typeName = parts[0].toLowerCase(Locale.ROOT);
            if (typeName.equals("files")) continue;
            ResourceType type = ResourceType.Companion.fromString(typeName);
            if (type == null || typeName.equals("values")) {
                throw new IllegalStateException("tools/codegen cannot generate accessors for " + dir);
            }
            List<String> qualifiers = Arrays.asList(parts).subList(1, parts.length);
            for (File file : visible(dir)) {
                ResourceItem item = item(type, qualifiers, file, resources);
                items.computeIfAbsent(type, t -> new LinkedHashMap<>())
                    .computeIfAbsent(item.getName(), n -> new ArrayList<>())
                    .add(item);
            }
        }
        return items;
    }

    private static ResourceItem item(ResourceType type, List<String> qualifiers, File file, File resources)
            throws IOException {
        String name = identifier(file.getName().replaceFirst("\\.[^.]*$", ""));
        int hash = Arrays.hashCode(Files.readAllBytes(file.toPath()));
        return new ResourceItem(
            type, qualifiers, name, resources.toPath().relativize(file.toPath()), hash, -1L, -1L);
    }

    /** Accessor files are named "&lt;Type&gt;&lt;chunk&gt;.commonMain". */
    private static void addCollector(Map<ResourceType, List<String>> collectors, String fileName) {
        String stem = fileName.split("\\.")[0];
        for (ResourceType type : ResourceType.values()) {
            String prefix = type.getAccessorName();
            if (stem.regionMatches(true, 0, prefix, 0, prefix.length())) {
                collectors.computeIfAbsent(type, t -> new ArrayList<>())
                    .add("_collectCommonMain" + stem + "Resources");
                return;
            }
        }
    }

    private static List<File> visible(File dir) {
        File[] files = dir.listFiles(f -> !f.isHidden());
        if (files == null) throw new IllegalStateException("not a directory: " + dir);
        Arrays.sort(files);
        return Arrays.asList(files);
    }

    private static String identifier(String name) {
        String s = name.replace('-', '_');
        return !s.isEmpty() && Character.isDigit(s.charAt(0)) ? "_" + s : s;
    }
}
