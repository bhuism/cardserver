package nl.appsource.cardserver.webflux;

import org.springframework.http.HttpStatus;

public class NotFoundException extends CardserverException {

    public NotFoundException(final String detail) {
        super(HttpStatus.NOT_FOUND, "Not Found", detail);
    }
}
