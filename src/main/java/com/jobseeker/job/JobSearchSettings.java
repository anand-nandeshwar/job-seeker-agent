package com.jobseeker.job;

import com.jobseeker.common.Json;
import com.jobseeker.common.Texts;
import com.jobseeker.common.UserFacingException;
import com.jobseeker.config.SettingStore;
import java.util.Optional;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/** The user's own Adzuna credentials. Environment variables come before saved ones, and the page never sees the key. */
@Component
public class JobSearchSettings {
    private static final String NAME = "adzuna";
    private static final String ID_VARIABLE = "ADZUNA_APP_ID";
    private static final String KEY_VARIABLE = "ADZUNA_APP_KEY";

    record Credentials(String id, String key) {
        /** Keeps the key out of logs. */
        @Override
        public String toString() {
            return "Credentials[" + id + "]";
        }
    }

    public record Overview(boolean on, boolean fromEnvironment, String id, String savedEnding) {}

    private final SettingStore store;
    private final Environment environment;

    public JobSearchSettings(SettingStore store, Environment environment) {
        this.store = store;
        this.environment = environment;
    }

    Optional<Credentials> credentials() {
        return fromEnvironment().or(this::saved);
    }

    public boolean on() {
        return credentials().isPresent();
    }

    public Overview overview() {
        Credentials saved = saved().orElse(null);
        return new Overview(on(), fromEnvironment().isPresent(), saved == null ? "" : saved.id(), saved == null ? null : saved.key().substring(saved.key().length() - 4));
    }

    /** A blank key keeps the saved one. */
    public synchronized void save(String id, String key, boolean remove) {
        if (remove) {
            store.remove(NAME);
            return;
        }
        String newId = id == null ? "" : id.strip();
        String newKey = Texts.blank(key) ? saved().map(Credentials::key).orElse("") : key.strip();
        if (!newId.matches("[A-Za-z0-9]{4,64}")) throw new UserFacingException("The Adzuna application ID does not look complete. Please copy it again. Nothing was saved.");
        if (!newKey.matches("[A-Za-z0-9]{16,128}")) throw new UserFacingException("The Adzuna application key does not look complete. Please copy it again. Nothing was saved.");
        store.put(NAME, Json.write(new Credentials(newId, newKey)));
    }

    private Optional<Credentials> saved() {
        return store.get(NAME).map(j -> Json.read(j, Credentials.class));
    }

    private Optional<Credentials> fromEnvironment() {
        String id = environment.getProperty(ID_VARIABLE);
        String key = environment.getProperty(KEY_VARIABLE);
        return Texts.blank(id) || Texts.blank(key) ? Optional.empty() : Optional.of(new Credentials(id.strip(), key.strip()));
    }
}
