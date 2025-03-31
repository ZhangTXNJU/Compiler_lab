class ErrorHandler {
    public static void reportError(ErrorType type, int line, String... details) {

        if(type == ErrorType.REDEF_VAR || type == ErrorType.REDEF_FUNC){
            //System.out.println("Error type " + type.getCode() + " at Line " + line + ": " + String.format(type.getMessageTemplate(), (Object[]) details));
            return;
        }
        String messageTemplate = type.getMessageTemplate();
        String message;
        if (details.length > 0) {
            message = String.format(messageTemplate, (Object[]) details);
        } else {
            message = messageTemplate;
        }
        String fullMessage = String.format("Error type %d at Line %d: %s", type.getCode(), line, message);
        System.err.println(fullMessage);
    }
}