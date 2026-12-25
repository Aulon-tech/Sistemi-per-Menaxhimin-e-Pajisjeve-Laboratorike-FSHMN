package fshmn.lab.common;

/**
 * Kodet e gabimeve që serveri ia kthen klientit në protokoll.
 */
public enum ErrorCode {
    BAD_REQUEST("Kërkesë e pavlefshme"),
    UNAUTHORIZED("Nuk jeni i identifikuar"),
    FORBIDDEN("Nuk keni të drejtë për këtë veprim"),
    NOT_FOUND("Nuk u gjet"),
    CONFLICT("Konflikt me gjendjen aktuale"),
    NOT_AVAILABLE("Pajisja nuk është e disponueshme"),
    TOO_MANY_ATTEMPTS("Shumë tentime të dështuara"),
    BUSY("Serveri/burimi është i zënë"),
    INTERNAL("Gabim i brendshëm i serverit");

    private final String description;

    ErrorCode(String description) {
        this.description = description;
    }

    public String description() {
        return description;
    }
}
