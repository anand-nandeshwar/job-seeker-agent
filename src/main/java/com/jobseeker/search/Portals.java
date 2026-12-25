package com.jobseeker.search;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Portals the agent does not read itself: they offer candidates no public feed, and reading them would mean scraping
 * behind sign-ins and bot checks. The agent gives the user a link instead, and takes pasted postings.
 */
final class Portals {
    private Portals() {}

    static Map<String, String> links(String role) {
        String q = URLEncoder.encode(role, StandardCharsets.UTF_8);
        Map<String, String> m = new LinkedHashMap<>();
        m.put("LinkedIn Jobs", "https://www.linkedin.com/jobs/search/?keywords=" + q + "&location=India&f_TPR=r604800");
        m.put("Indeed", "https://in.indeed.com/jobs?q=" + q + "&fromage=7");
        m.put("Naukri", "https://www.naukri.com/");
        m.put("Hirist", "https://www.hirist.tech/");
        m.put("Instahyre", "https://www.instahyre.com/");
        m.put("Foundit", "https://www.foundit.in/");
        m.put("Cutshort", "https://cutshort.io/");
        m.put("Wellfound", "https://wellfound.com/");
        m.put("iimjobs", "https://www.iimjobs.com/");
        m.put("Glassdoor", "https://www.glassdoor.co.in/");
        return m;
    }
}
