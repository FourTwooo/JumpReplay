package com.fourtwo.hookintent.library;

import android.content.Context;
import android.text.format.DateFormat;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;

import com.fourtwo.hookintent.R;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Keeps the collapsed picker compact while showing identifying details in the choices. */
final class LibrarySamplePickerAdapter extends ArrayAdapter<String> {
    private final LayoutInflater inflater;
    private final List<String> summaries;

    LibrarySamplePickerAdapter(Context context, List<IntentLibrary.Observation> samples, boolean includeDefault) {
        super(context, R.layout.row_library_replay_choice, labels(context, samples.size(), includeDefault));
        inflater = LayoutInflater.from(context);
        Locale locale = context.getResources().getConfiguration().getLocales().get(0);
        String skeleton = DateFormat.is24HourFormat(context) ? "yMdHm" : "yMdhm";
        SimpleDateFormat dateTime = new SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, skeleton), locale);
        List<String> clues = clues(samples);
        summaries = new ArrayList<>(getCount());
        for (int i = 0; i < samples.size(); i++) {
            IntentLibrary.Observation sample = samples.get(i);
            String when = sample.seenAt > 0 ? dateTime.format(new Date(sample.seenAt)) : "";
            String clue = clues.get(i);
            summaries.add(when.isEmpty() || clue.isEmpty() ? when + clue : when + " · " + clue);
        }
        if (includeDefault) summaries.add("");
    }

    @Override
    public View getDropDownView(int position, View convertView, ViewGroup parent) {
        View row = convertView == null ? inflater.inflate(R.layout.row_library_replay_sample, parent, false) : convertView;
        TextView title = row.findViewById(R.id.library_replay_sample_option_title);
        TextView summary = row.findViewById(R.id.library_replay_sample_option_summary);
        title.setText(getItem(position));
        String text = summaries.get(position);
        summary.setText(text);
        summary.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
        return row;
    }

    private static List<String> labels(Context context, int count, boolean includeDefault) {
        List<String> options = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            options.add(context.getString(R.string.library_replay_sample_label, i + 1, count));
        }
        if (includeDefault) options.add(context.getString(R.string.library_replay_default_sample));
        return options;
    }

    static List<String> clues(List<IntentLibrary.Observation> samples) {
        List<Map<String, String>> fieldsBySample = new ArrayList<>(samples.size());
        Map<String, Set<String>> valuesByField = new HashMap<>();
        Map<String, Integer> samplesByField = new HashMap<>();
        Set<String> actions = new HashSet<>();
        for (IntentLibrary.Observation sample : samples) {
            Map<String, String> fields = new LinkedHashMap<>();
            Set<String> present = new HashSet<>();
            for (IntentLibrary.Parameter field : sample.parameters) {
                if (present.add(field.name)) samplesByField.merge(field.name, 1, Integer::sum);
                if (!IntentParameterPane.isBasicType(field.type) || !fitsOnLine(field.name, 26)
                        || !fitsOnLine(field.example, 22)) continue;
                fields.put(field.name, field.example);
            }
            for (Map.Entry<String, String> field : fields.entrySet()) {
                valuesByField.computeIfAbsent(field.getKey(), ignored -> new HashSet<>()).add(field.getValue());
            }
            fieldsBySample.add(fields);
            actions.add(shortAction(sample.action));
        }

        List<String> result = new ArrayList<>(samples.size());
        for (int i = 0; i < samples.size(); i++) {
            String clue = actions.size() > 1 ? shortAction(samples.get(i).action) : "";
            boolean foundOptionalField = false;
            for (Map.Entry<String, String> field : fieldsBySample.get(i).entrySet()) {
                if (valuesByField.get(field.getKey()).size() > 1) {
                    clue = field.getKey() + "=" + field.getValue();
                    break;
                }
                if (!foundOptionalField && samplesByField.get(field.getKey()) < samples.size()) {
                    clue = field.getKey() + "=" + field.getValue();
                    foundOptionalField = true;
                }
            }
            result.add(clue);
        }
        return result;
    }

    private static String shortAction(String action) {
        String tail = action.substring(action.lastIndexOf('.') + 1);
        return fitsOnLine(tail, 28) ? tail : "";
    }

    private static boolean fitsOnLine(String text, int limit) {
        return !text.trim().isEmpty() && text.length() <= limit && text.codePoints().noneMatch(character ->
                Character.isISOControl(character) || Character.getType(character) == Character.LINE_SEPARATOR
                        || Character.getType(character) == Character.PARAGRAPH_SEPARATOR);
    }
}
