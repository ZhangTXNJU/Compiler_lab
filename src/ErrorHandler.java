public class ErrorHandler {
    public static void reportError(ErrorType type, int line, String... details) {
        String message = String.format("Error type %d at Line %d", type.ordinal(), line);
        if (details.length > 0) message += ": " + String.join(", ", details);
        System.err.println(message);
    }
}
