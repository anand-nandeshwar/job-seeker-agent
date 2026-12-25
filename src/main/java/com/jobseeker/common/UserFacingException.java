package com.jobseeker.common;

/** A problem the user can act on; its message is shown in the dashboard as written. */
public class UserFacingException extends RuntimeException {
    public UserFacingException(String message) {
        super(message);
    }

    public UserFacingException(String message, Throwable cause) {
        super(message, cause);
    }
}
