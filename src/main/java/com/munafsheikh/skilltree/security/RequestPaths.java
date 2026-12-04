package com.munafsheikh.skilltree.security;

import jakarta.servlet.http.HttpServletRequest;

/** Path within the application, independent of servlet mapping (servletPath is empty in some setups). */
final class RequestPaths {

    private RequestPaths() {
    }

    static String of(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String context = request.getContextPath();
        return context != null && !context.isEmpty() && uri.startsWith(context) ? uri.substring(context.length()) : uri;
    }
}
