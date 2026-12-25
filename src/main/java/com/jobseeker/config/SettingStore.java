package com.jobseeker.config;

import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/** Named values the user saved in the app, kept in its own database. */
@Component
public class SettingStore {
    private final JdbcClient db;

    public SettingStore(JdbcClient db) {
        this.db = db;
    }

    public Optional<String> get(String name) {
        return db.sql("select setting_value from app_setting where name = ?").param(name).query(String.class).optional();
    }

    public synchronized void put(String name, String value) {
        if (db.sql("update app_setting set setting_value = ? where name = ?").params(value, name).update() == 0) {
            db.sql("insert into app_setting (name, setting_value) values (?, ?)").params(name, value).update();
        }
    }

    public void remove(String name) {
        db.sql("delete from app_setting where name = ?").param(name).update();
    }
}
