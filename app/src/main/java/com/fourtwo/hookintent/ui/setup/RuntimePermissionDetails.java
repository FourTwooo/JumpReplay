package com.fourtwo.hookintent.ui.setup;

import com.topjohnwu.superuser.Shell;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

final class RuntimePermissionDetails {
    private static final String LSPOSED_MODULE_VERSION =
            "for module in /data/adb/modules/zygisk_lsposed /data/adb/modules/riru_lsposed; do "
                    + "if [ ! -e \"$module/disable\" ] && [ ! -e \"$module/remove\" ]"
                    + " && [ -r \"$module/module.prop\" ]; then "
                    + "sed -n 's/^version=//p' \"$module/module.prop\"; fi; done";

    private RuntimePermissionDetails() { }

    static void read(Shell authorizedShell, boolean includeLsposedModule, BiConsumer<String, String> complete) {
        List<String> output = new ArrayList<>();
        authorizedShell.newJob().add("su -v").to(output).submit(result -> {
            String rootVersion = result.isSuccess() ? formatSuVersion(consistentValue(output)) : null;
            if (!includeLsposedModule) {
                complete.accept(rootVersion, null);
                return;
            }
            List<String> versions = new ArrayList<>();
            authorizedShell.newJob().add(LSPOSED_MODULE_VERSION).to(versions).submit(moduleResult ->
                    complete.accept(rootVersion, moduleResult.isSuccess() ? consistentValue(versions) : null));
        });
    }

    private static String formatSuVersion(String output) {
        if (output == null) return null;
        int delimiter = output.indexOf(':');
        if (delimiter <= 0 || delimiter == output.length() - 1) return "su " + output;
        String version = output.substring(0, delimiter).trim();
        String implementation = output.substring(delimiter + 1).trim();
        if ("MAGISKSU".equals(implementation)) implementation = "MagiskSU";
        return implementation + " " + version;
    }

    private static String consistentValue(List<String> lines) {
        String found = null;
        for (String line : lines) {
            if (line.trim().isEmpty()) continue;
            String value = displayValue(line);
            if (value == null || (found != null && !found.equals(value))) return null;
            found = value;
        }
        return found;
    }

    static String displayValue(String line) {
        String value = line.trim();
        if (value.isEmpty() || value.length() > 100) return null;
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            if (Character.isISOControl(character) || Character.getType(character) == Character.FORMAT) return null;
        }
        return value;
    }
}
