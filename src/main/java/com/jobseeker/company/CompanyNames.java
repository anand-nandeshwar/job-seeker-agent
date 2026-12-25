package com.jobseeker.company;

import com.jobseeker.common.Texts;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class CompanyNames {
    private static final Set<String> SUFFIXES = Set.of("pvt", "pvt.", "private", "ltd", "ltd.", "limited", "inc", "inc.", "llc", "llp",
            "corp", "corp.", "corporation", "gmbh", "plc", "co", "co.", "company", "india");

    private CompanyNames() {}

    /** Key for de-duplication: "Acme Software India Pvt. Ltd." and "ACME Software" are the same employer. */
    public static String normalize(String name) {
        List<String> words = new ArrayList<>(Arrays.asList(
                Texts.normalize(name.replaceAll("\\([^)]*\\)", " ")).split(" ")));
        while (words.size() > 1 && SUFFIXES.contains(words.getLast())) words.removeLast();
        return String.join(" ", words);
    }

    /** Job-board addresses this employer might use. Always checked against the board before use. */
    public static Set<String> slugGuesses(String name) {
        String key = normalize(name).replaceAll("[^\\p{Alnum} ]", "");
        Set<String> out = new LinkedHashSet<>();
        out.add(key.replace(" ", ""));
        out.add(key.replace(" ", "-"));
        out.removeIf(s -> s.length() < 3);
        return out;
    }
}
