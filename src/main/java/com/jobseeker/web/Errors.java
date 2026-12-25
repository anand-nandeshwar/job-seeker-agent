package com.jobseeker.web;

import com.jobseeker.common.UserFacingException;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/** Shows problems the user can fix on the page they came from. */
@ControllerAdvice
class Errors {
    @ExceptionHandler(UserFacingException.class)
    String known(UserFacingException e, HttpServletRequest request, RedirectAttributes flash) {
        flash.addFlashAttribute("error", e.getMessage());
        return "redirect:" + back(request);
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    String tooLarge(HttpServletRequest request, RedirectAttributes flash) {
        flash.addFlashAttribute("error", "This file is too large. The limit is 10 MB.");
        return "redirect:/";
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    String changed(HttpServletRequest request, RedirectAttributes flash) {
        flash.addFlashAttribute("error", "This application was changed in the meantime. Please check it and try again.");
        return "redirect:" + back(request);
    }

    /** The parent page of a failed action, taken from our own path and never from a request header. */
    private static String back(HttpServletRequest request) {
        String path = URI.create(request.getRequestURI()).getPath();
        if (path.matches("/(applications|jobs)/[0-9a-f-]{36}/\\w[\\w-]*")) return path.substring(0, path.lastIndexOf('/'));
        for (String page : new String[] {"/applications", "/jobs", "/companies", "/reports", "/settings"}) {
            if (path.startsWith(page + "/") || path.equals(page) && "POST".equals(request.getMethod())) return page;
        }
        return "/";
    }
}
