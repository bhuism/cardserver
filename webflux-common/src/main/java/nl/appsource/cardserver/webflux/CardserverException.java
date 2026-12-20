package nl.appsource.cardserver.webflux;

import org.springframework.http.HttpStatusCode;

import java.net.URI;

public class CardserverException extends RuntimeException {

    private final HttpStatusCode status;
    private final String title;
    private final URI type;

    public CardserverException(final HttpStatusCode status, final String title, final String detail) {
        this(status, title, detail, URI.create("about:blank"));
    }

    public CardserverException(final HttpStatusCode status, final String title, final String detail, final URI type) {
        super(detail);
        this.status = status;
        this.title = title;
        this.type = type == null ? URI.create("about:blank") : type;
    }

    public HttpStatusCode getStatus() {
        return status;
    }

    public String getTitle() {
        return title;
    }

    public URI getType() {
        return type;
    }
}
