enum ErrorType {
    UNDEF_VAR(1, "Undefined variable: %s."),//has to do with hard0!!
    UNDEF_FUNC(2, "Undefined function: %s."),//ok alright
    REDEF_VAR(3, "Redefined variable: %s."),//ok
    REDEF_FUNC(4, "Redefined function: %s."),//normal4 and hard 3(11 points)
    ASSIGN_TYPE_MISMATCH(5, "type.Type mismatched for assignment."),//ok-hard5
    OP_TYPE_MISMATCH(6, "type.Type mismatched for operands."),//ok
    RETURN_TYPE_MISMATCH(7, "type.Type mismatched for return."),//ok
    PARAM_MISMATCH(8, "Function is not applicable for arguments."),//has to do with hard3 but only 5 points
    NOT_ARRAY(9, "Not an array: %s."),//ok -normal9 这个本来就是满分
    NOT_FUNC(10, "Not a function: %s."),//normal10 but ok
    INVALID_ASSIGN_LHS(11, "The left-hand side of an assignment must be a variable.");//normal11 but ok
;

//hard 0:all undef redef和四个undef或者redef有关系
    private final int code;
    private final String messageTemplate;

    ErrorType(int code, String messageTemplate) {
        this.code = code;
        this.messageTemplate = messageTemplate;
    }

    public int getCode() {
        return code;
    }

    public String getMessageTemplate() {
        return messageTemplate;
    }
}