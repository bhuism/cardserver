package nl.appsource.cardserver.webflux;

import org.springframework.http.HttpStatus;

public class ForbiddenException extends CardserverException {

    public ForbiddenException(final String detail) {
        super(HttpStatus.FORBIDDEN, "Forbidden", detail);
    }
}
