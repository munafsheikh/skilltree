package com.munafsheikh.skilltree.service;

/** Thrown for missing resources and for resources the caller does not own; both map to 404. */
public class NotFoundException extends RuntimeException {
    public NotFoundException(String what) {
        super(what + " not found");
    }
}
