package com.fourtwo.hookintent.ui.setup;

import android.os.Bundle;

import java.lang.reflect.Field;

/** Metadata from the bridge that actually loaded the module in the host process. */
public final class XposedRuntimeInfo {
    static final String NAME = "name";
    static final String VERSION = "version";
    static final String API = "api";
    private static volatile Bundle current;

    private XposedRuntimeInfo() { }

    static Bundle current() {
        return current;
    }

    public static void publish(ClassLoader host, Class<?> bridge, int api) throws ReflectiveOperationException {
        String tag = readString(bridge, "TAG");
        ClassLoader framework = bridge.getClassLoader();
        Class<?> patchLoader = findClass(framework, "org.lsposed.lspatch.loader.LSPApplication");
        Class<?> build = findClass(framework, "org.lsposed.lspd.core.BuildConfig");
        String name = readString(build, "FRAMEWORK_NAME");
        String version = readString(build, "VERSION_NAME");
        if (patchLoader != null) {
            name = "LSPatch";
            version = null; // LSPosed core version and the patch version may differ.
        } else if (name == null && tag != null) {
            // Read the value from the loaded bridge. The compile-time constant belongs to the API jar.
            name = tag.endsWith("-Bridge") ? tag.substring(0, tag.length() - "-Bridge".length()) : tag;
        }
        Bundle details = new Bundle();
        details.putString(NAME, name);
        details.putString(VERSION, version);
        details.putInt(API, api);
        // The injected module and the app may have distinct class loaders.
        Class<?> owner = Class.forName("com.fourtwo.hookintent.ui.setup.XposedRuntimeInfo", false, host);
        Field metadata = owner.getDeclaredField("current");
        metadata.setAccessible(true);
        metadata.set(null, details);
    }

    private static Class<?> findClass(ClassLoader loader, String name) {
        try {
            return Class.forName(name, false, loader);
        } catch (ClassNotFoundException | LinkageError unavailable) {
            return null;
        }
    }

    private static String readString(Class<?> owner, String field) {
        if (owner == null) return null;
        try {
            Object value = owner.getField(field).get(null);
            if (value instanceof String) return RuntimePermissionDetails.displayValue((String) value);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError unavailable) {
            // Optional on legacy bridges and on obfuscated framework builds.
        }
        return null;
    }
}
