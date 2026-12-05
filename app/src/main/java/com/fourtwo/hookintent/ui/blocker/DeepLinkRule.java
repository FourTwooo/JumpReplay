package com.fourtwo.hookintent.ui.blocker;

import org.json.JSONException;
import org.json.JSONObject;

public class DeepLinkRule {

    private final String packageName;
    private final String appName;
    private final String scheme;
    private boolean selected;

    public DeepLinkRule(String packageName, String appName, String scheme) {
        this.packageName = packageName;
        this.appName = appName;
        this.scheme = scheme;
    }

    public String getScheme() {
        return scheme;
    }

    public boolean isSelected() {
        return selected;
    }

    public void setSelected(boolean selected) {
        this.selected = selected;
    }

    public JSONObject toJson() throws JSONException {
        JSONObject object = new JSONObject();
        object.put("packageName", packageName);
        object.put("appName", appName);
        object.put("scheme", scheme);
        return object;
    }
}
