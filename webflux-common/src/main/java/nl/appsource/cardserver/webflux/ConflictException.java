package nl.appsource.cardserver.webflux;

import org.springframework.http.HttpStatus;

public class ConflictException extends CardserverException {

    public ConflictException(final String detail) {
        super(HttpStatus.CONFLICT, "Conflict", detail);
    }
}
