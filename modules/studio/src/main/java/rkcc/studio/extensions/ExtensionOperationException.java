package rkcc.studio.extensions;

/**
 * Checked operation exception carrying explicit error categories (security violation, invalid
 * manifest, cancellation, lock conflict, or rollback state) for extension installation and
 * lifecycle operations.
 */
public final class ExtensionOperationException extends Exception {

    public enum Reason {
        SECURITY_VIOLATION,
        INVALID_PACKAGE,
        INVALID_MANIFEST,
        DEPENDENCY_ERROR,
        CANCELLED,
        CONCURRENT_OPERATION,
        TRANSACTION_FAILED,
        NOT_FOUND,
        IO_FAILURE
    }

    private final Reason reason;

    public ExtensionOperationException(Reason reason, String message) {
        super(message);
        this.reason = reason == null ? Reason.IO_FAILURE : reason;
    }

    public ExtensionOperationException(Reason reason, String message, Throwable cause) {
        super(message, cause);
        this.reason = reason == null ? Reason.IO_FAILURE : reason;
    }

    public Reason reason() {
        return reason;
    }
}
