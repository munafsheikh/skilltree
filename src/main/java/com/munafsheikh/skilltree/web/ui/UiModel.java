package com.munafsheikh.skilltree.web.ui;

import com.munafsheikh.skilltree.security.SkilltreeUser;
import com.munafsheikh.skilltree.service.ForbiddenException;
import com.munafsheikh.skilltree.service.NotFoundException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.ResponseStatus;

@ControllerAdvice(basePackages = "com.munafsheikh.skilltree.web.ui")
public class UiModel {

    @ModelAttribute("currentUser")
    SkilltreeUser currentUser(@AuthenticationPrincipal SkilltreeUser user) {
        return user;
    }

    @ExceptionHandler(ForbiddenException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    String forbidden() {
        return "not-found";
    }

    @ExceptionHandler(NotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    String notFound() {
        return "not-found";
    }
}
