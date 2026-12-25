package com.jobseeker.application;

import com.jobseeker.common.Texts;
import com.jobseeker.resume.SkillCatalog;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

/**
 * The last check before drafted text reaches an application. It rejects skills, numbers and names the resume does not
 * contain. It cannot judge tone or emphasis, which is one reason a person approves every package.
 */
@Component
public class ClaimGuard {
    private static final Pattern NUMBER = Pattern.compile("\\d+(?:[.,]\\d+)*");
    private static final Set<String> SENIORITY = Set.of("architect", "principal", "staff engineer", "manager", "director", "vp",
            "phd", "ph.d", "mba", "certified", "certification", "patent");

    private final SkillCatalog catalog;

    public ClaimGuard(SkillCatalog catalog) {
        this.catalog = catalog;
    }

    /**
     * Why the text may not be used, or empty when nothing unsupported was found.
     *
     * @param allowed text whose facts may also appear, such as the job title being applied for
     */
    public Optional<String> problem(String text, String resume, String allowed) {
        String source = resume + "\n" + allowed;
        Set<String> skills = new HashSet<>(catalog.find(text));
        skills.removeAll(catalog.withImplied(catalog.find(source)));
        if (!skills.isEmpty()) return Optional.of("names skills that are not in the resume: " + String.join(", ", skills));
        Set<String> numbers = numbers(text);
        numbers.removeAll(numbers(source));
        if (!numbers.isEmpty()) return Optional.of("contains figures that are not in the resume: " + String.join(", ", numbers));
        String t = " " + Texts.normalize(text) + " ";
        String s = Texts.normalize(source);
        for (String word : SENIORITY) {
            if (t.contains(" " + word + " ") && !s.contains(word)) return Optional.of("claims \"" + word + "\", which is not in the resume");
        }
        return Optional.empty();
    }

    private static Set<String> numbers(String text) {
        Set<String> out = new HashSet<>();
        Matcher m = NUMBER.matcher(text);
        while (m.find()) out.add(m.group().replace(",", ""));
        return out;
    }
}
