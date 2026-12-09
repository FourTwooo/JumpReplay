package com.fourtwo.hookintent.utils;

import android.app.Application;
import android.util.Xml;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.xmlpull.v1.XmlPullParser;

import java.io.StringReader;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 33)
public class ManifestRuleScannerTest {
    private static final String ANDROID_NS = "http://schemas.android.com/apk/res/android";
    private static final String VIEW = "<action android:name=\"android.intent.action.VIEW\"/>";
    private static final String BROWSABLE = "<category android:name=\"android.intent.category.BROWSABLE\"/>";

    @Test
    public void mergesManyUrlAndHostPathDeclarationsIntoDistinctSchemes() throws Exception {
        StringBuilder data = new StringBuilder();
        for (int i = 0; i < 100; i++) {
            data.append("<data android:scheme=\"http://shop.example/page").append(i)
                    .append("\" android:host=\"host").append(i).append(".example\" android:path=\"/a")
                    .append(i).append("\"/>");
        }
        Set<String> schemes = new LinkedHashSet<>();
        scan("<activity android:name=\".Web\"><intent-filter>"
                + data + "<data android:scheme=\"http\"/><data android:scheme=\"https\"/>"
                + "<data android:scheme=\"my-App+v2\"/><data android:scheme=\"__sdk_auth__\"/>"
                + "<data android:scheme=\"invalid/scheme\"/>"
                + "<data android:scheme=\"${unresolved}\"/>"
                + VIEW + BROWSABLE + "</intent-filter></activity>", schemes);
        scan("<activity-alias android:name=\".Alias\" android:targetActivity=\".Web\">"
                + "<intent-filter>" + VIEW + BROWSABLE
                + "<data android:scheme=\"https://other.example/x\"/>"
                + "<data android:scheme=\"plain-split\"/></intent-filter></activity-alias>", schemes);

        assertEquals(new LinkedHashSet<>(Arrays.asList("http", "https", "my-App+v2", "__sdk_auth__",
                "plain-split")), schemes);
    }

    @Test
    public void ignoresSchemesOutsideBrowsableActivityFiltersAndKeepsCase() throws Exception {
        Set<String> schemes = new LinkedHashSet<>();
        scan("<activity android:name=\".Viewer\">"
                + "<intent-filter>" + VIEW + "<data android:scheme=\"private\"/></intent-filter>"
                + "<intent-filter>" + BROWSABLE + "<data android:scheme=\"notview\"/></intent-filter>"
                + "<intent-filter>" + VIEW + BROWSABLE + "<data android:scheme=\"links\"/>"
                + "<data android:scheme=\"Links\"/><data android:host=\"onlyhost.example\"/>"
                + "</intent-filter></activity>"
                + "<receiver android:name=\".Receiver\"><intent-filter>" + VIEW + BROWSABLE
                + "<data android:scheme=\"broadcast\"/></intent-filter></receiver>", schemes);

        assertEquals(new LinkedHashSet<>(Arrays.asList("links", "Links")), schemes);
    }

    @Test
    public void acceptsUriPrefixesAndRejectsInvalidSchemeTokens() {
        assertEquals("https", BlockerScheme.normalize("  https://shop.example/buy  "));
        assertEquals("Case+ful", BlockerScheme.normalize("Case+ful:"));
        assertEquals("__sdk_auth__", BlockerScheme.normalize("__sdk_auth__://return"));
        assertEquals("__sdk_auth__", BlockerScheme.normalize("__sdk_auth__"));
        assertEquals("mailto", BlockerScheme.normalize("mailto:someone@example.org"));
        assertEquals("", BlockerScheme.normalize("://missing"));
        assertEquals("", BlockerScheme.normalize(" bad token://example.org"));
        assertEquals("", BlockerScheme.normalize("3bad"));
        assertEquals("", BlockerScheme.normalize("@string/scheme"));
        assertEquals("", BlockerScheme.normalize(null));
    }

    private static void scan(String appElements, Set<String> schemes) throws Exception {
        XmlPullParser parser = Xml.newPullParser();
        parser.setInput(new StringReader("<manifest xmlns:android=\"" + ANDROID_NS + "\">"
                + "<application>" + appElements + "</application></manifest>"));
        ManifestRuleScanner.collectSchemes(parser, attr -> {
            String value = parser.getAttributeValue(ANDROID_NS, attr);
            return value == null ? "" : value;
        }, schemes);
    }
}
