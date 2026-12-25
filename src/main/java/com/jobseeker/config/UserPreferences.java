package com.jobseeker.config;

/** The user's cities, salary and other answers as they are now. Ask each time: they can change while the app runs. */
public interface UserPreferences {
    AgentProperties.Preferences current();
}
