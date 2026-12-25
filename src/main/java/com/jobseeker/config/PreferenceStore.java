package com.jobseeker.config;

import com.jobseeker.common.Json;
import com.jobseeker.config.AgentProperties.Preferences;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Preferences saved on the Settings page. Until the first save, the ones in the configuration file count. */
@Component
public class PreferenceStore implements UserPreferences {
    private static final String NAME = "preferences";

    private final JdbcClient db;
    private final Preferences fromFile;
    private volatile Preferences cached;

    public PreferenceStore(JdbcClient db, AgentProperties properties) {
        this.db = db;
        this.fromFile = properties.preferences();
    }

    @Override
    public Preferences current() {
        Preferences p = cached;
        return p != null ? p : load();
    }

    private synchronized Preferences load() {
        if (cached == null) {
            cached = db.sql("select setting_value from app_setting where name = ?").param(NAME).query(String.class).optional()
                    .map(json -> Json.read(json, Preferences.class)).orElse(fromFile);
        }
        return cached;
    }

    public synchronized void save(Preferences p) {
        String json = Json.write(p);
        if (db.sql("update app_setting set setting_value = ? where name = ?").params(json, NAME).update() == 0) {
            db.sql("insert into app_setting (name, setting_value) values (?, ?)").params(NAME, json).update();
        }
        cached = p;
    }
}
