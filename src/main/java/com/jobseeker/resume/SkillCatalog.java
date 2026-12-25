package com.jobseeker.resume;

import com.jobseeker.common.Texts;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.Yaml;

/** Known skills with their aliases. Deterministic, so it also serves as the check on what the model says. */
@Component
public class SkillCatalog {

    public record Skill(String name, SkillCategory category, List<Alias> aliases, List<String> implies) {}

    /** literal is a cheap first check before the pattern runs; null when the alias is itself a pattern. */
    private record Alias(String literal, Pattern pattern) {
        boolean in(String text, String lower) {
            return (literal == null || lower.contains(literal)) && pattern.matcher(text).find();
        }
    }

    private final Map<String, Skill> skills = new LinkedHashMap<>();
    private final Map<String, String> aliasToName = new LinkedHashMap<>();

    @SuppressWarnings("unchecked")
    public SkillCatalog() throws IOException {
        try (InputStream in = new ClassPathResource("catalog/skills.yml").getInputStream()) {
            for (Map<String, Object> row : (List<Map<String, Object>>) new Yaml().load(in)) {
                String name = (String) row.get("name");
                List<Alias> aliases = new ArrayList<>();
                aliasToName.put(Texts.normalize(name), name);
                for (Object alias : (List<Object>) row.get("aliases")) {
                    String a = alias.toString();
                    if (a.startsWith("re:")) {
                        aliases.add(new Alias(null, Pattern.compile(a.substring(3))));
                    } else {
                        aliasToName.putIfAbsent(Texts.normalize(a), name);
                        aliases.add(new Alias(a.toLowerCase(Locale.ROOT), Pattern.compile(
                                "(?<![\\p{L}\\p{N}])" + Pattern.quote(a) + "(?![\\p{L}\\p{N}+#])", Pattern.CASE_INSENSITIVE)));
                    }
                }
                skills.put(name, new Skill(name, SkillCategory.valueOf((String) row.get("category")), aliases,
                        (List<String>) row.getOrDefault("implies", List.of())));
            }
        }
    }

    /** Catalog skills named in the text, in catalog order. */
    public Set<String> find(String text) {
        Set<String> found = new LinkedHashSet<>();
        String lower = text.toLowerCase(Locale.ROOT);
        for (Skill s : skills.values()) {
            if (s.aliases().stream().anyMatch(a -> a.in(text, lower))) found.add(s.name());
        }
        return found;
    }

    /** The catalog's name for a skill, or the trimmed input when it is not in the catalog. */
    public String canonical(String raw) {
        String direct = aliasToName.get(Texts.normalize(raw));
        if (direct != null) return direct;
        Set<String> found = find(raw);
        return found.size() == 1 ? found.iterator().next() : raw.strip();
    }

    public SkillCategory categoryOf(String canonicalName, SkillCategory fallback) {
        Skill s = skills.get(canonicalName);
        return s == null ? fallback : s.category();
    }

    /** The given skills plus everything they imply (Spring Boot implies Spring Framework and Java). */
    public Set<String> withImplied(Collection<String> names) {
        Set<String> all = new LinkedHashSet<>();
        for (String n : names) addImplied(n, all);
        return all;
    }

    private void addImplied(String name, Set<String> into) {
        if (!into.add(name)) return;
        Skill s = skills.get(name);
        if (s != null) s.implies().forEach(i -> addImplied(i, into));
    }
}
