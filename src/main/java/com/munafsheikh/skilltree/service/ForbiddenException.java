package com.munafsheikh.skilltree.service;

/** The caller can see the resource but may not do this to it. */
public class ForbiddenException extends RuntimeException {
    public ForbiddenException(String message) {
        super(message);
    }
}
