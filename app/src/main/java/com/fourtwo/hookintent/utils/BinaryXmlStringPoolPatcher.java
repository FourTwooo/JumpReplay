package com.fourtwo.hookintent.utils;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

public final class BinaryXmlStringPoolPatcher {

    private static final int RES_STRING_POOL_TYPE = 0x0001;
    private static final int RES_XML_TYPE = 0x0003;
    private static final int RES_XML_START_ELEMENT_TYPE = 0x0102;
    private static final int RES_XML_END_ELEMENT_TYPE = 0x0103;
    private static final int UTF8_FLAG = 0x100;
    private static final int SORTED_FLAG = 0x1;
    private static final int TYPE_STRING = 0x03;
    private static final String ANDROID_NS = "http://schemas.android.com/apk/res/android";
    private static final String SCHEME_MARKER = "blockslot00";
    private static final Pattern TEMPLATE_SLOT = Pattern.compile("blockslot[0-9]{2}");

    private BinaryXmlStringPoolPatcher() {
    }

    public static byte[] patchManifest(byte[] xmlBytes, Map<String, String> replacements) throws Exception {
        return patchManifest(xmlBytes, replacements, Collections.emptyList(), false);
    }

    static byte[] patchManifest(byte[] xmlBytes, Map<String, String> replacements, List<String> schemes)
            throws Exception {
        if (schemes.isEmpty()) {
            throw new IllegalArgumentException("No schemes to declare");
        }
        return patchManifest(xmlBytes, replacements, schemes, true);
    }

    private static byte[] patchManifest(byte[] xml, Map<String, String> replacements, List<String> schemes,
                                        boolean expandSchemes) throws Exception {
        if (xml == null || xml.length < 8 || readU16(xml, 0) != RES_XML_TYPE
                || readChunkSize(xml, 0) != xml.length) {
            throw new IllegalArgumentException("Invalid AndroidManifest.xml");
        }

        int pool = readU16(xml, 2);
        while (pool < xml.length && readU16(xml, pool) != RES_STRING_POOL_TYPE) {
            pool += readChunkSize(xml, pool);
        }
        if (pool == xml.length) {
            throw new IllegalStateException("String pool chunk not found in AndroidManifest.xml");
        }

        int poolEnd = pool + readChunkSize(xml, pool);
        List<String> originalStrings = readStrings(xml, pool);
        byte[] stringPool = rebuildStringPoolChunk(xml, pool, originalStrings, replacements, schemes);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        output.write(xml, 0, pool);
        output.write(stringPool);
        if (expandSchemes) {
            writeSchemeElements(output, xml, poolEnd, originalStrings, schemes.size());
        } else {
            output.write(xml, poolEnd, xml.length - poolEnd);
        }

        byte[] result = output.toByteArray();
        writeU32(result, 4, result.length);
        return result;
    }

    private static List<String> readStrings(byte[] xml, int pool) {
        int offsets = pool + readU16(xml, pool + 2);
        int count = readU32(xml, pool + 8);
        boolean utf8 = (readU32(xml, pool + 16) & UTF8_FLAG) != 0;
        int strings = pool + readU32(xml, pool + 20);
        List<String> values = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int absolute = strings + readU32(xml, offsets + i * 4);
            values.add(utf8 ? readUtf8String(xml, absolute) : readUtf16String(xml, absolute));
        }
        return values;
    }

    private static byte[] rebuildStringPoolChunk(byte[] xml, int pool, List<String> originalStrings,
                                                 Map<String, String> replacements, List<String> schemes)
            throws Exception {
        int headerSize = readU16(xml, pool + 2);
        int originalSize = readU32(xml, pool + 4);
        int styleCount = readU32(xml, pool + 12);
        int flags = readU32(xml, pool + 16);
        int stylesStart = readU32(xml, pool + 24);

        Set<String> missingReplacements = new HashSet<>(replacements.keySet());
        List<String> strings = new ArrayList<>(originalStrings.size() + schemes.size());
        for (String value : originalStrings) {
            missingReplacements.remove(value);
            strings.add(replacements.getOrDefault(value, value));
        }
        if (!missingReplacements.isEmpty()) {
            throw new IllegalStateException("模板 Manifest 缺少占位符: " + missingReplacements);
        }
        // Existing XML nodes and resource IDs still refer to the original string pool indexes.
        strings.addAll(schemes);

        boolean utf8 = (flags & UTF8_FLAG) != 0;
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        ByteArrayOutputStream offsets = new ByteArrayOutputStream();
        for (String value : strings) {
            writeU32(offsets, data.size());
            data.write(utf8 ? encodeUtf8String(value) : encodeUtf16String(value));
        }
        while (data.size() % 4 != 0) {
            data.write(0);
        }

        int newStringsStart = headerSize + offsets.size() + styleCount * 4;
        int newStylesStart = stylesStart == 0 ? 0 : newStringsStart + data.size();
        int styleSize = stylesStart == 0 ? 0 : originalSize - stylesStart;
        byte[] header = Arrays.copyOfRange(xml, pool, pool + headerSize);
        writeU32(header, 4, newStringsStart + data.size() + styleSize);
        writeU32(header, 8, strings.size());
        // Replacement values and newly appended schemes can change the sort order.
        writeU32(header, 16, flags & ~SORTED_FLAG);
        writeU32(header, 20, newStringsStart);
        writeU32(header, 24, newStylesStart);

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        output.write(header);
        offsets.writeTo(output);
        output.write(xml, pool + headerSize + originalStrings.size() * 4, styleCount * 4);
        data.writeTo(output);
        if (styleSize > 0) {
            output.write(xml, pool + stylesStart, styleSize);
        }
        return output.toByteArray();
    }

    private static void writeSchemeElements(ByteArrayOutputStream output, byte[] xml, int offset,
                                            List<String> strings, int count) throws Exception {
        boolean expanded = false;
        while (offset < xml.length) {
            int size = readChunkSize(xml, offset);
            int schemeAttribute = findSchemeAttribute(xml, offset, size, strings);
            String value = schemeAttribute < 0 ? "" : stringAt(strings, readU32(xml, schemeAttribute + 16));
            if (!TEMPLATE_SLOT.matcher(value).matches()) {
                output.write(xml, offset, size);
                offset += size;
                continue;
            }

            int end = offset + size;
            int endSize = readChunkSize(xml, end);
            int endExtension = end + readU16(xml, end + 2);
            if (readU16(xml, end) != RES_XML_END_ELEMENT_TYPE || endExtension + 8 > end + endSize
                    || !"data".equals(stringAt(strings, readU32(xml, endExtension + 4)))) {
                throw new IllegalStateException("模板 Manifest 的 Scheme 占位符必须为空标签");
            }
            // Older bundled templates have additional numbered placeholders. Only expand the first one.
            if (SCHEME_MARKER.equals(value)) {
                if (expanded) {
                    throw new IllegalStateException("模板 Manifest 的 Scheme 占位符重复");
                }
                byte[] start = Arrays.copyOfRange(xml, offset, end);
                int attribute = schemeAttribute - offset;
                for (int i = 0; i < count; i++) {
                    int stringIndex = strings.size() + i;
                    writeU32(start, attribute + 8, stringIndex); // raw value
                    writeU32(start, attribute + 16, stringIndex); // typed string
                    output.write(start);
                    output.write(xml, end, endSize);
                }
                expanded = true;
            }
            offset = end + endSize;
        }
        if (!expanded) {
            throw new IllegalStateException("模板 Manifest 缺少 Scheme 占位符");
        }
    }

    private static int findSchemeAttribute(byte[] xml, int offset, int size, List<String> strings) {
        int extension = offset + readU16(xml, offset + 2);
        if (readU16(xml, offset) != RES_XML_START_ELEMENT_TYPE || extension + 20 > offset + size
                || !"data".equals(stringAt(strings, readU32(xml, extension + 4)))) {
            return -1;
        }
        int attributes = extension + readU16(xml, extension + 8);
        int attributeSize = readU16(xml, extension + 10);
        int attributeCount = readU16(xml, extension + 12);
        if (attributeSize < 20 || attributes < extension + 20
                || (long) attributes + (long) attributeSize * attributeCount > offset + size) {
            throw new IllegalArgumentException("Invalid AndroidManifest.xml data attributes");
        }
        for (int i = 0; i < attributeCount; i++) {
            int attribute = attributes + i * attributeSize;
            if ("scheme".equals(stringAt(strings, readU32(xml, attribute + 4)))
                    && ANDROID_NS.equals(stringAt(strings, readU32(xml, attribute)))
                    && (xml[attribute + 15] & 0xFF) == TYPE_STRING) {
                return attribute;
            }
        }
        return -1;
    }

    private static String stringAt(List<String> strings, int index) {
        return index >= 0 && index < strings.size() ? strings.get(index) : "";
    }

    private static int readChunkSize(byte[] xml, int offset) {
        if (offset < 0 || offset > xml.length - 8) {
            throw new IllegalArgumentException("Invalid AndroidManifest.xml chunk");
        }
        int header = readU16(xml, offset + 2);
        int size = readU32(xml, offset + 4);
        if (header < 8 || size < header || size > xml.length - offset) {
            throw new IllegalArgumentException("Invalid AndroidManifest.xml chunk");
        }
        return size;
    }

    private static String readUtf8String(byte[] bytes, int offset) {
        IntWithSize charLen = readUtf8Length(bytes, offset);
        IntWithSize byteLen = readUtf8Length(bytes, offset + charLen.size);
        int strStart = offset + charLen.size + byteLen.size;
        int len = byteLen.value;
        return new String(bytes, strStart, len, java.nio.charset.StandardCharsets.UTF_8);
    }

    private static String readUtf16String(byte[] bytes, int offset) {
        IntWithSize charLen = readUtf16Length(bytes, offset);
        int strStart = offset + charLen.size;
        int byteLen = charLen.value * 2;
        return new String(bytes, strStart, byteLen, java.nio.charset.StandardCharsets.UTF_16LE);
    }

    private static byte[] encodeUtf8String(String value) throws Exception {
        byte[] utf8 = value.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        int charLen = value.length();

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeUtf8Length(out, charLen);
        writeUtf8Length(out, utf8.length);
        out.write(utf8);
        out.write(0);
        return out.toByteArray();
    }

    private static byte[] encodeUtf16String(String value) throws Exception {
        byte[] utf16 = value.getBytes(java.nio.charset.StandardCharsets.UTF_16LE);
        int charLen = value.length();

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writeUtf16Length(out, charLen);
        out.write(utf16);
        out.write(0);
        out.write(0);
        return out.toByteArray();
    }

    private static IntWithSize readUtf8Length(byte[] bytes, int offset) {
        int first = bytes[offset] & 0xFF;
        if ((first & 0x80) == 0) {
            return new IntWithSize(first, 1);
        }
        int second = bytes[offset + 1] & 0xFF;
        return new IntWithSize(((first & 0x7F) << 8) | second, 2);
    }

    private static IntWithSize readUtf16Length(byte[] bytes, int offset) {
        int first = readU16(bytes, offset);
        if ((first & 0x8000) == 0) {
            return new IntWithSize(first, 2);
        }
        int second = readU16(bytes, offset + 2);
        return new IntWithSize(((first & 0x7FFF) << 16) | second, 4);
    }

    private static void writeUtf8Length(ByteArrayOutputStream out, int value) {
        if (value > 0x7F) {
            out.write(((value >> 8) & 0x7F) | 0x80);
            out.write(value & 0xFF);
        } else {
            out.write(value);
        }
    }

    private static void writeUtf16Length(ByteArrayOutputStream out, int value) {
        if (value > 0x7FFF) {
            writeU16(out, ((value >> 16) & 0x7FFF) | 0x8000);
            writeU16(out, value & 0xFFFF);
        } else {
            writeU16(out, value);
        }
    }

    private static int readU16(byte[] bytes, int offset) {
        return (bytes[offset] & 0xFF) | ((bytes[offset + 1] & 0xFF) << 8);
    }

    private static int readU32(byte[] bytes, int offset) {
        return (bytes[offset] & 0xFF)
                | ((bytes[offset + 1] & 0xFF) << 8)
                | ((bytes[offset + 2] & 0xFF) << 16)
                | ((bytes[offset + 3] & 0xFF) << 24);
    }

    private static void writeU32(byte[] bytes, int offset, int value) {
        bytes[offset] = (byte) (value & 0xFF);
        bytes[offset + 1] = (byte) ((value >> 8) & 0xFF);
        bytes[offset + 2] = (byte) ((value >> 16) & 0xFF);
        bytes[offset + 3] = (byte) ((value >> 24) & 0xFF);
    }

    private static void writeU16(ByteArrayOutputStream out, int value) {
        out.write(value & 0xFF);
        out.write((value >> 8) & 0xFF);
    }

    private static void writeU32(ByteArrayOutputStream out, int value) {
        out.write(value & 0xFF);
        out.write((value >> 8) & 0xFF);
        out.write((value >> 16) & 0xFF);
        out.write((value >> 24) & 0xFF);
    }

    private static final class IntWithSize {
        final int value;
        final int size;

        IntWithSize(int value, int size) {
            this.value = value;
            this.size = size;
        }
    }
}
