package com.jobseeker.config;

import com.jobseeker.common.Json;
import com.jobseeker.config.AgentProperties.Preferences;
import org.springframework.stereotype.Component;

/** Preferences saved on the Settings page. Until the first save, the ones in the configuration file count. */
@Component
public class PreferenceStore implements UserPreferences {
    private static final String NAME = "preferences";

    private final SettingStore store;
    private final Preferences fromFile;
    private volatile Preferences cached;

    public PreferenceStore(SettingStore store, AgentProperties properties) {
        this.store = store;
        this.fromFile = properties.preferences();
    }

    @Override
    public Preferences current() {
        Preferences p = cached;
        return p != null ? p : load();
    }

    private synchronized Preferences load() {
        if (cached == null) cached = store.get(NAME).map(json -> Json.read(json, Preferences.class)).orElse(fromFile);
        return cached;
    }

    public synchronized void save(Preferences p) {
        store.put(NAME, Json.write(p));
        cached = p;
    }
}
