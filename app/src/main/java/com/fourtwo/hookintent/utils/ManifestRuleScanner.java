package com.fourtwo.hookintent.utils;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.AssetManager;
import android.content.res.Resources;
import android.content.res.XmlResourceParser;
import android.util.Log;

import com.fourtwo.hookintent.ui.blocker.BlockerGroup;
import com.fourtwo.hookintent.ui.blocker.DeepLinkRule;

import org.xmlpull.v1.XmlPullParser;
import org.xmlpull.v1.XmlPullParserException;

import java.io.IOException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

public class ManifestRuleScanner {
    private static final String TAG = "ManifestRuleScanner";
    private static final String ANDROID_NS = "http://schemas.android.com/apk/res/android";

    public static List<BlockerGroup> scan(Context context) {
        List<BlockerGroup> result = new ArrayList<>();
        PackageManager pm = context.getPackageManager();
        List<ApplicationInfo> applications = pm.getInstalledApplications(PackageManager.GET_META_DATA);
        for (ApplicationInfo appInfo : applications) {
            if (Thread.currentThread().isInterrupted()) {
                break;
            }
            try {
                String appName = String.valueOf(pm.getApplicationLabel(appInfo));
                List<DeepLinkRule> rules = readAppSchemes(pm, appInfo, appName);
                if (!rules.isEmpty()) {
                    result.add(new BlockerGroup(appInfo.packageName, appName, false, rules));
                }
            } catch (RuntimeException e) {
                // An application can be removed while the scan is in progress.
                Log.w(TAG, "Cannot scan package " + appInfo.packageName, e);
            }
        }
        result.sort(Comparator.comparing(BlockerGroup::getAppName, String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    private static List<DeepLinkRule> readAppSchemes(PackageManager pm, ApplicationInfo appInfo,
                                                    String appName) {
        Set<String> schemes = new LinkedHashSet<>();
        Set<String> apkPaths = new LinkedHashSet<>();
        if (appInfo.sourceDir != null) {
            apkPaths.add(appInfo.sourceDir);
        }
        if (appInfo.splitSourceDirs != null) {
            apkPaths.addAll(Arrays.asList(appInfo.splitSourceDirs));
        }
        try {
            Resources resources = pm.getResourcesForApplication(appInfo);
            for (String apkPath : apkPaths) {
                if (Thread.currentThread().isInterrupted()) {
                    break;
                }
                parseManifest(apkPath, appInfo.packageName, resources, schemes);
            }
        } catch (PackageManager.NameNotFoundException e) {
            Log.w(TAG, "Package disappeared during scan: " + appInfo.packageName);
        }
        List<DeepLinkRule> rules = new ArrayList<>(schemes.size());
        for (String scheme : schemes) {
            rules.add(new DeepLinkRule(appInfo.packageName, appName, scheme));
        }
        return rules;
    }

    private static void parseManifest(String apkPath, String packageName, Resources resources,
                                      Set<String> schemes) {
        AssetManager assetManager = null;
        XmlResourceParser parser = null;
        try {
            assetManager = AssetManager.class.getDeclaredConstructor().newInstance();
            Method addAssetPath = AssetManager.class.getMethod("addAssetPath", String.class);
            int cookie = (int) addAssetPath.invoke(assetManager, apkPath);
            if (cookie == 0) {
                return;
            }
            Method openXml = AssetManager.class.getMethod("openXmlResourceParser", int.class, String.class);
            XmlResourceParser manifest =
                    (XmlResourceParser) openXml.invoke(assetManager, cookie, "AndroidManifest.xml");
            parser = manifest;
            collectSchemes(manifest, attr -> value(manifest, resources, attr), schemes);
        } catch (Exception e) {
            // Keep the other splits usable if one archive cannot be read.
            Log.w(TAG, "Cannot read manifest for " + packageName, e);
        } finally {
            if (parser != null) {
                parser.close();
            }
            if (assetManager != null) {
                assetManager.close();
            }
        }
    }

    static void collectSchemes(XmlPullParser parser, Function<String, String> attribute,
                               Set<String> schemes) throws IOException, XmlPullParserException {
        int activityDepth = -1;
        int filterDepth = -1;
        boolean hasView = false;
        boolean hasBrowsable = false;
        Set<String> filterSchemes = new LinkedHashSet<>();

        for (int event = parser.getEventType(); event != XmlPullParser.END_DOCUMENT; event = parser.next()) {
            if (Thread.currentThread().isInterrupted()) return;
            int depth = parser.getDepth();
            String tag = parser.getName();
            if (event == XmlPullParser.START_TAG) {
                if (activityDepth == -1 && ("activity".equals(tag) || "activity-alias".equals(tag))
                        && !attribute.apply("name").isEmpty()) {
                    activityDepth = depth;
                } else if (activityDepth != -1 && depth == activityDepth + 1 && "intent-filter".equals(tag)) {
                    filterDepth = depth;
                    hasView = false;
                    hasBrowsable = false;
                    filterSchemes.clear();
                } else if (filterDepth != -1 && depth == filterDepth + 1) {
                    if ("action".equals(tag)) {
                        hasView |= "android.intent.action.VIEW".equals(attribute.apply("name"));
                    } else if ("category".equals(tag)) {
                        hasBrowsable |= "android.intent.category.BROWSABLE".equals(attribute.apply("name"));
                    } else if ("data".equals(tag)) {
                        String scheme = BlockerScheme.normalize(attribute.apply("scheme"));
                        if (!scheme.isEmpty()) filterSchemes.add(scheme);
                    }
                }
            } else if (event == XmlPullParser.END_TAG) {
                if (depth == filterDepth) {
                    if (hasView && hasBrowsable) schemes.addAll(filterSchemes);
                    filterDepth = -1;
                } else if (depth == activityDepth) {
                    activityDepth = -1;
                }
            }
        }
    }

    private static String value(XmlResourceParser parser, Resources resources, String attr) {
        int resourceId = parser.getAttributeResourceValue(ANDROID_NS, attr, 0);
        if (resourceId != 0) {
            try {
                return resources.getString(resourceId);
            } catch (Resources.NotFoundException ignored) {
                return "";
            }
        }
        String value = parser.getAttributeValue(ANDROID_NS, attr);
        return value == null ? "" : value;
    }
}
