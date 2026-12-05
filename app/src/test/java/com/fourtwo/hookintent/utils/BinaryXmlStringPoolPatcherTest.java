package com.fourtwo.hookintent.utils;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class BinaryXmlStringPoolPatcherTest {
    @Test
    public void replacesAllStringsIncludingCaseSensitiveLastScheme() throws Exception {
        Map<String, String> replacements = new LinkedHashMap<>();
        for (int i = 0; i < 64; i++) {
            replacements.put(String.format(Locale.ROOT, "blockslot%02d", i),
                    i == 63 ? "CaseSensitive" : "scheme" + i);
        }
        byte[] result = BinaryXmlStringPoolPatcher.patchManifest(
                manifest(new ArrayList<>(replacements.keySet())), replacements);
        assertEquals(result.length, ByteBuffer.wrap(result).order(ByteOrder.LITTLE_ENDIAN).getInt(4));
        String data = new String(result, StandardCharsets.UTF_8);
        assertTrue(data.contains("CaseSensitive"));
        assertTrue(data.contains("scheme62"));
    }

    @Test(expected = IllegalStateException.class)
    public void refusesOldTemplateWithMissingLastSlot() throws Exception {
        Map<String, String> replacements = new LinkedHashMap<>();
        List<String> strings = new ArrayList<>();
        for (int i = 0; i < 64; i++) {
            String placeholder = String.format(Locale.ROOT, "blockslot%02d", i);
            replacements.put(placeholder, "scheme" + i);
            strings.add(i == 63 ? "dewulink" : placeholder);
        }
        BinaryXmlStringPoolPatcher.patchManifest(manifest(strings), replacements);
    }

    @Test
    public void expandsOneMarkerIntoMoreThanAThousandSchemeElements() throws Exception {
        List<String> schemes = new ArrayList<>();
        schemes.add("HTTP");
        schemes.add("http");
        schemes.add("__qa_scheme__");
        for (int i = 1; i <= 1600; i++) {
            schemes.add("qa.scheme" + i);
        }
        assertEquals(schemes, declaredSchemes(BinaryXmlStringPoolPatcher.patchManifest(
                manifestWithSchemes("blockslot00"), new LinkedHashMap<>(), schemes)));
    }

    @Test
    public void removesExtraOldMarkersAndPreservesOtherDataElements() throws Exception {
        List<String> schemes = List.of("blockslot01", "custom+scheme");
        assertEquals(List.of("blockslot01", "custom+scheme", "original"),
                declaredSchemes(BinaryXmlStringPoolPatcher.patchManifest(
                        manifestWithSchemes("blockslot00", "blockslot01", "blockslot63", "original"),
                        new LinkedHashMap<>(), schemes)));
    }

    @Test(expected = IllegalStateException.class)
    public void failsIfTheSchemeMarkerIsMissing() throws Exception {
        BinaryXmlStringPoolPatcher.patchManifest(manifestWithSchemes("original"),
                new LinkedHashMap<>(), List.of("custom"));
    }

    private byte[] manifestWithSchemes(String... schemes) throws Exception {
        List<String> strings = new ArrayList<>(List.of("data", "scheme", "http://schemas.android.com/apk/res/android"));
        strings.addAll(List.of(schemes));
        byte[] header = manifest(strings);
        ByteBuffer xml = ByteBuffer.allocate(header.length + schemes.length * (56 + 24)).order(ByteOrder.LITTLE_ENDIAN);
        xml.put(header);
        xml.putInt(4, xml.capacity());
        for (int i = 0; i < schemes.length; i++) {
            int scheme = 3 + i;
            xml.putShort((short) 0x102).putShort((short) 16).putInt(56).putInt(1).putInt(-1);
            xml.putInt(-1).putInt(0); // Unnamespaced <data>.
            xml.putShort((short) 20).putShort((short) 20).putShort((short) 1);
            xml.putShort((short) 0).putShort((short) 0).putShort((short) 0);
            xml.putInt(2).putInt(1).putInt(scheme); // android:scheme raw value.
            xml.putShort((short) 8).put((byte) 0).put((byte) 3).putInt(scheme);
            xml.putShort((short) 0x103).putShort((short) 16).putInt(24).putInt(1).putInt(-1);
            xml.putInt(-1).putInt(0);
        }
        return xml.array();
    }

    private List<String> declaredSchemes(byte[] manifest) {
        ByteBuffer xml = ByteBuffer.wrap(manifest).order(ByteOrder.LITTLE_ENDIAN);
        assertEquals(manifest.length, xml.getInt(4));
        int poolEnd = 8 + xml.getInt(12);
        int strings = 8 + xml.getInt(28);
        List<String> schemes = new ArrayList<>();
        for (int element = poolEnd; element < manifest.length; element += 56 + 24) {
            assertEquals(0x102, xml.getShort(element));
            assertEquals(56, xml.getInt(element + 4));
            assertEquals(0x103, xml.getShort(element + 56));
            assertEquals(24, xml.getInt(element + 60));
            int rawIndex = xml.getInt(element + 44);
            assertEquals(rawIndex, xml.getInt(element + 52));
            int stringOffset = strings + xml.getInt(8 + 28 + rawIndex * 4);
            schemes.add(new String(manifest, stringOffset + 2, manifest[stringOffset + 1], StandardCharsets.UTF_8));
        }
        return schemes;
    }

    private byte[] manifest(List<String> strings) throws Exception {
        List<Integer> offsets = new ArrayList<>();
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        for (String value : strings) {
            offsets.add(data.size());
            byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
            data.write(value.length());
            data.write(bytes.length);
            data.write(bytes);
            data.write(0);
        }
        while (data.size() % 4 != 0) {
            data.write(0);
        }
        int stringsStart = 28 + 4 * strings.size();
        int poolSize = stringsStart + data.size();
        ByteBuffer xml = ByteBuffer.allocate(8 + poolSize).order(ByteOrder.LITTLE_ENDIAN);
        xml.putShort((short) 3).putShort((short) 8).putInt(xml.capacity());
        xml.putShort((short) 1).putShort((short) 28).putInt(poolSize);
        xml.putInt(strings.size()).putInt(0).putInt(0x100).putInt(stringsStart).putInt(0);
        for (int offset : offsets) {
            xml.putInt(offset);
        }
        xml.put(data.toByteArray());
        return xml.array();
    }
}
