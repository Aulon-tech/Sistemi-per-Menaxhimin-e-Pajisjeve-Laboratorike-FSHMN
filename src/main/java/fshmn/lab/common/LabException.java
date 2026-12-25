package fshmn.lab.common;

/**
 * Përjashtim i domenit me kod gabimi; përkthehet direkt në përgjigje gabimi të protokollit.
 */
public class LabException extends RuntimeException {
    private static final long serialVersionUID = 1L;
    private final ErrorCode code;

    public LabException(ErrorCode code, String message) {
        super(message);
        this.code = code;
    }

    public LabException(ErrorCode code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public ErrorCode code() {
        return code;
    }

    public static LabException notFound(String what) {
        return new LabException(ErrorCode.NOT_FOUND, what + " nuk ekziston");
    }

    public static LabException badRequest(String message) {
        return new LabException(ErrorCode.BAD_REQUEST, message);
    }

    public static LabException conflict(String message) {
        return new LabException(ErrorCode.CONFLICT, message);
    }

    public static LabException forbidden(String message) {
        return new LabException(ErrorCode.FORBIDDEN, message);
    }

    @Override
    public String toString() {
        return code + ": " + getMessage();
    }
}
