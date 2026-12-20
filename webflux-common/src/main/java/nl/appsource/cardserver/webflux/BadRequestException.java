package nl.appsource.cardserver.webflux;

import org.springframework.http.HttpStatus;

public class BadRequestException extends CardserverException {

    public BadRequestException(final String detail) {
        super(HttpStatus.BAD_REQUEST, "Bad Request", detail);
    }
}
