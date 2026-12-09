package com.fourtwo.hookintent.ui.detail;

import android.os.Bundle;
import android.util.JsonReader;
import android.util.JsonToken;
import android.util.JsonWriter;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.io.StringReader;
import java.io.Writer;
import java.lang.reflect.Array;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;

/** Formats a field for display without changing its stored or clipboard value. */
public final class DetailValueFormatter {
    private static final int MAX_CHARS = 64 * 1024;
    private static final int MAX_DEPTH = 24;
    private static final int MAX_VALUES = 2048;

    private DetailValueFormatter() { }

    public static String format(String key, Object value) {
        boolean capturedExtras = "intentExtras".equals(key);
        if (value instanceof String) {
            String text = (String) value;
            if (text.length() > MAX_CHARS) return text;
            String trimmed = text.trim();
            if (trimmed.isEmpty() || trimmed.charAt(0) != '{' && trimmed.charAt(0) != '[') return text;
            try (JsonReader reader = new JsonReader(new StringReader(trimmed))) {
                Preview preview = new Preview(capturedExtras);
                preview.writeJson(reader, 0);
                if (reader.peek() == JsonToken.END_DOCUMENT) return preview.finish();
            } catch (IOException | RuntimeException ignored) {
                // Malformed text or a very large object remains readable in its original form.
            }
        } else if (isStructured(value)) {
            try {
                Preview preview = new Preview(capturedExtras);
                preview.writeValue(value, 0);
                return preview.finish();
            } catch (IOException | RuntimeException ignored) {
                // Foreign objects and overlarge structures keep their previous presentation.
            }
        }
        return String.valueOf(value);
    }

    private static boolean isStructured(Object value) {
        return value instanceof Bundle || value instanceof JSONObject || value instanceof JSONArray
                || value instanceof Map || value instanceof List || value != null && value.getClass().isArray();
    }

    private static final class Preview {
        private final BoundedWriter output = new BoundedWriter();
        private final JsonWriter json = new JsonWriter(output);
        private final boolean capturedExtras;
        private int values;

        Preview(boolean capturedExtras) {
            this.capturedExtras = capturedExtras;
            json.setIndent("  ");
        }

        String finish() throws IOException {
            json.close();
            return output.text.toString();
        }

        private void checkLimit(int depth) throws IOException {
            if (depth > MAX_DEPTH || ++values > MAX_VALUES) throw new IOException("Preview too large");
        }

        void writeJson(JsonReader reader, int depth) throws IOException {
            checkLimit(depth);
            switch (reader.peek()) {
                case BEGIN_OBJECT:
                    reader.beginObject();
                    json.beginObject();
                    while (reader.hasNext()) {
                        json.name(reader.nextName());
                        writeJson(reader, depth + 1);
                    }
                    reader.endObject();
                    json.endObject();
                    break;
                case BEGIN_ARRAY:
                    reader.beginArray();
                    json.beginArray();
                    while (reader.hasNext()) writeJson(reader, depth + 1);
                    reader.endArray();
                    json.endArray();
                    break;
                case STRING: json.value(reader.nextString()); break;
                case NUMBER: json.value(new JsonNumber(reader.nextString())); break;
                case BOOLEAN: json.value(reader.nextBoolean()); break;
                case NULL:
                    reader.nextNull();
                    json.nullValue();
                    break;
                default: throw new IOException("Unrecognized JSON token");
            }
        }

        void writeValue(Object value, int depth) throws IOException {
            checkLimit(depth);
            if (value == null || value == JSONObject.NULL) {
                json.nullValue();
            } else if (value instanceof Bundle) {
                Bundle bundle = (Bundle) value;
                json.beginObject();
                for (String key : bundle.keySet()) writeField(key, bundle.get(key), depth);
                json.endObject();
            } else if (value instanceof Map) {
                writeMap((Map<?, ?>) value, depth);
            } else if (value instanceof JSONObject) {
                JSONObject object = (JSONObject) value;
                json.beginObject();
                Iterator<String> keys = object.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    writeField(key, object.opt(key), depth);
                }
                json.endObject();
            } else if (value instanceof List) {
                List<?> list = (List<?>) value;
                writeArray(list.size(), list::get, depth);
            } else if (value instanceof JSONArray) {
                JSONArray array = (JSONArray) value;
                writeArray(array.length(), array::opt, depth);
            } else if (value.getClass().isArray()) {
                writeArray(Array.getLength(value), index -> Array.get(value, index), depth);
            } else if (value instanceof Number && isFiniteNumber((Number) value)) {
                json.value((Number) value);
            } else if (value instanceof Boolean) {
                json.value((Boolean) value);
            } else {
                json.value(String.valueOf(value));
            }
        }

        private void writeField(String name, Object value, int depth) throws IOException {
            json.name(name);
            writeValue(value, depth + 1);
        }

        private void writeMap(Map<?, ?> fields, int depth) throws IOException {
            json.beginObject();
            if (capturedExtras && depth == 1 && fields.size() == 3 && fields.containsKey("key")
                    && fields.containsKey("class") && fields.containsKey("value")) {
                writeField("key", fields.get("key"), depth);
                writeField("class", fields.get("class"), depth);
                writeField("value", fields.get("value"), depth);
            } else {
                for (Map.Entry<?, ?> entry : fields.entrySet()) {
                    writeField(String.valueOf(entry.getKey()), entry.getValue(), depth);
                }
            }
            json.endObject();
        }

        private void writeArray(int length, IntFunction<Object> itemAt, int depth) throws IOException {
            if (length > MAX_VALUES - values) throw new IOException("Preview too large");
            boolean compact = length > 0;
            for (int i = 0; i < length && compact; i++) {
                Object item = itemAt.apply(i);
                compact = item == null || item == JSONObject.NULL || item instanceof Boolean
                        || item instanceof Number && isFiniteNumber((Number) item);
            }
            json.beginArray();
            if (compact) {
                // Byte and numeric arrays can wrap naturally instead of taking one row per byte.
                json.setIndent("");
                output.spaceAfterComma = true;
            }
            for (int i = 0; i < length; i++) writeValue(itemAt.apply(i), depth + 1);
            json.endArray();
            if (compact) {
                output.spaceAfterComma = false;
                json.setIndent("  ");
            }
        }
    }

    private static boolean isFiniteNumber(Number value) {
        return !(value instanceof Double || value instanceof Float) || Double.isFinite(value.doubleValue());
    }

    /** JsonWriter writes Number.toString(), preserving the number from the original JSON token. */
    private static final class JsonNumber extends Number {
        private final String token;
        JsonNumber(String token) { this.token = token; }
        @Override public int intValue() { return (int) longValue(); }
        @Override public long longValue() { return (long) doubleValue(); }
        @Override public float floatValue() { return Float.parseFloat(token); }
        @Override public double doubleValue() { return Double.parseDouble(token); }
        @Override public String toString() { return token; }
    }

    private static final class BoundedWriter extends Writer {
        private final StringBuilder text = new StringBuilder();
        private boolean spaceAfterComma;
        @Override public void write(char[] chars, int start, int count) throws IOException {
            boolean comma = spaceAfterComma && count == 1 && chars[start] == ',';
            if (count + (comma ? 1 : 0) > MAX_CHARS - text.length()) throw new IOException("Preview too large");
            text.append(chars, start, count);
            if (comma) text.append(' ');
        }
        @Override public void flush() { }
        @Override public void close() { }
    }
}
