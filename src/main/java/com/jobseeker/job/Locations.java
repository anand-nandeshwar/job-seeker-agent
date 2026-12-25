package com.jobseeker.job;

import com.jobseeker.config.AgentProperties.Preferences;
import com.jobseeker.config.UserPreferences;
import java.util.List;
import java.util.regex.Pattern;
import org.springframework.stereotype.Component;

@Component
public class Locations {
    private static final Pattern INDIA = Pattern.compile("\\b(india|ind|pune|bangalore|bengaluru|hyderabad|mumbai|navi mumbai|chennai|gurgaon|gurugram|noida|delhi|ncr|"
            + "kolkata|ahmedabad|coimbatore|kochi|cochin|trivandrum|thiruvananthapuram|jaipur|indore|nagpur|chandigarh|mohali|vadodara|mysore|mysuru|bhubaneswar)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern REMOTE = Pattern.compile("\\b(remote|work from home|wfh|anywhere)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern BARE_REMOTE = Pattern.compile("(?i)\\W*(?:(?:fully |100% )?remote|work from home|wfh|anywhere)\\W*");

    private final UserPreferences user;

    public Locations(UserPreferences user) {
        this.user = user;
    }

    public boolean remote(String location) {
        return location != null && REMOTE.matcher(location).find();
    }

    /** Whether the text contains a place in India or says remote. */
    public boolean names(String text) {
        return INDIA.matcher(text).find() || REMOTE.matcher(text).find();
    }

    /** In India, or remote without saying where; the latter still needs checking. */
    public boolean relevant(String location) {
        return location == null || location.isBlank() || INDIA.matcher(location).find() || BARE_REMOTE.matcher(location).matches();
    }

    /** 0 to 100, or null when the posting does not say enough. */
    public Double fit(String location) {
        if (location == null || location.isBlank()) return null;
        Preferences preferences = user.current();
        if (preferences.locations().isEmpty()) return null;
        String l = location.toLowerCase().replace("bengaluru", "bangalore");
        for (String p : preferences.locations()) {
            if (l.contains(p.toLowerCase().replace("bengaluru", "bangalore"))) return 100.0;
        }
        boolean india = INDIA.matcher(l).find();
        if (BARE_REMOTE.matcher(l).matches()) return null;
        if (remote(l) && india) return preferences.acceptRemoteIndia() ? 100.0 : 40.0;
        return india ? 40.0 : 0.0;
    }

    public List<String> preferred() {
        return user.current().locations();
    }
}
