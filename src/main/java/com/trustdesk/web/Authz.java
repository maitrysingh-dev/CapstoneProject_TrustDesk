package com.trustdesk.web;

import com.trustdesk.web.AuthFilter.AuthUser;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.util.Arrays;

@Component
public class Authz {

    public AuthUser user(HttpServletRequest req) {
        AuthUser u = (AuthUser) req.getAttribute(AuthFilter.ATTR);
        if (u == null) throw new ApiException(HttpStatus.UNAUTHORIZED, "UNAUTHENTICATED", "Not authenticated");
        return u;
    }

    public AuthUser require(HttpServletRequest req, String... roles) {
        AuthUser u = user(req);
        if (Arrays.stream(roles).noneMatch(r -> r.equals(u.role()))) {
            throw new ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN",
                    "Role '" + u.role() + "' may not do this. Requires one of: " + String.join(", ", roles));
        }
        return u;
    }
}
