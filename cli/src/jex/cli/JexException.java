package jex.cli;

/** A problem the user can fix. Main prints its message, without a stack trace. */
final class JexException extends RuntimeException {

    JexException(String message) {
        super(message);
    }
}
